package com.github.mytv.bv.ui.feature.settings

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.migration.LegacyMigrationContract
import com.github.mytv.bv.network.GithubApi
import com.github.mytv.bv.network.entity.Release
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.util.CacheManager
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.content.ProgressListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.UUID

private val updateLogger = KotlinLogging.logger("BvUpdateManager")

/** 授权页跳转次数上限：授权页打得开但固件不认这个开关时，防止「回前台 → 重试 → 再跳授权页」死循环。 */
internal const val MAX_SETTINGS_ATTEMPTS = 2

/** 手动安装时导出 APK 的目录名（Android 10+ 是公共下载目录下的子目录，更老的系统退到外部应用目录）。 */
private const val MANUAL_INSTALL_DIR = "update"

/** 检查更新、下载、安装的状态机。 */
internal enum class UpdateStatus {
    Idle, Checking, Ready, Downloading, Installing,
    NoAvailableUpdate, CheckError, DownloadError, InstallError,
}

/**
 * 更新下载与安装的全部状态。放在 [UpdateManager] 里而不是 Composable 里，
 * 是因为下载要在用户离开提示弹窗之后继续跑——弹窗和 pill 只是这份状态的两个视图。
 *
 * @param downloadProgress 0..1 的下载进度，未知时为 null（首字节还没到）。
 * @param awaitingPermission 已跳去「安装未知应用」授权页，等用户从设置页回来再重试。
 * @param awaitingConfirmation 系统要求用户确认，保留通知和应用内按钮两个入口。
 * @param silentInstallExpected 当前安装源是否允许 Android 12+ 尝试静默更新，仅用于文案。
 */
internal data class UpdateUiState(
    val status: UpdateStatus = UpdateStatus.Idle,
    val release: Release? = null,
    val downloadProgress: Float? = null,
    val errorDetail: String? = null,
    val awaitingPermission: Boolean = false,
    val awaitingConfirmation: Boolean = false,
    val silentInstallExpected: Boolean = false,
    val settingsAttempts: Int = 0,
    /** 启动时的静默检查：检查中不弹卡片，只有发现新版本才把状态推成 Ready。 */
    val silent: Boolean = false,
) {
    val busy: Boolean get() = status == UpdateStatus.Downloading || status == UpdateStatus.Installing
    val showPill: Boolean get() = status == UpdateStatus.Downloading

    /**
     * 提示卡是否应该出现。下载中永远不出现——这时由 pill 接替；其余需要用户看见结果 / 回答的状态
     * （检查中、有更新、各种错误、安装中 / 安装权限）都出现。
     */
    val cardUp: Boolean get() = when (status) {
        UpdateStatus.Idle, UpdateStatus.Downloading -> false
        UpdateStatus.Checking -> !silent
        else -> true
    }
}

/**
 * 进程级更新管理器：AndroidManifest 里的 UpdateInstallReceiver 用它查询安装结果，
 * Compose 侧通过 [state] 订阅。
 *
 * 生命周期跟进程走：用户点了「立即更新」之后可以离开设置页、继续看视频，
 * 下载和随后的安装器拉起都不依赖某个 Composable 还活着。
 */
internal object UpdateManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /** 正在下载的协程；取消后由下载器清理未完成的临时文件。 */
    private var downloadJob: Job? = null

    /** 已经交给系统安装器、等它返回的 APK；失败时保留，供「再试一次」复用。 */
    private var installingApk: File? = null

    /** 后台无法直接拉起系统确认页时保存 Intent，供页面入口或通知再次拉起。 */
    private var pendingConfirmation: Intent? = null

    /** 当前会话 ID；旧会话被清理时的 ABORTED 回调不能覆盖新安装。 */
    @Volatile
    private var activeSessionId: Int? = null

    /**
     * 检查更新；[silent] 为 true 时只有存在更高版本才会把状态推到 Ready
     * （启动时静默检查用，避免把「没有更新」也当成一次要展示的结果）。
     *
     * 下载 / 安装中直接忽略：这时状态归下载流程所有，覆盖成 Checking 会让 pill 消失、
     * 还会在下载没结束的时候弹出一张结果卡。
     */
    fun check(context: Context, silent: Boolean = false) {
        if (_state.value.busy) return
        _state.update { it.copy(status = UpdateStatus.Checking, errorDetail = null, silent = silent) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    PreferenceWrites.awaitPending()
                    val latest = GithubApi.getLatestBuild()
                    val revision = latest.revision
                        ?: throw IllegalStateException("无法从发布信息中解析版本号")
                    latest to updateAvailable(context, revision)
                }
            }
            result
                .onSuccess { (latest, hasUpdate) ->
                    updateLogger.info { "Find latest version ${latest.name}" }
                    val silentExpected = hasUpdate && silentInstallExpected(context)
                    _state.update {
                        it.copy(
                            release = latest,
                            silent = false,
                            silentInstallExpected = silentExpected,
                            status = if (hasUpdate) {
                                UpdateStatus.Ready
                            } else if (silent) {
                                UpdateStatus.Idle
                            } else {
                                UpdateStatus.NoAvailableUpdate
                            },
                        )
                    }
                }
                .onFailure {
                    updateLogger.warn(it) { "Failed to get latest version" }
                    if (silent) {
                        _state.update { it.copy(status = UpdateStatus.Idle, silent = false) }
                    } else {
                        _state.update { s ->
                            s.copy(
                                status = UpdateStatus.CheckError,
                                errorDetail = it.message ?: it::class.simpleName,
                                silent = false,
                            )
                        }
                    }
                }
        }
    }

    /** 用户接受更新：开始后台下载。已经在下载或安装时忽略，避免点两下起两个任务。 */
    fun download(context: Context, release: Release? = _state.value.release) {
        val latest = release ?: return
        if (_state.value.busy) return
        downloadJob?.cancel()
        installingApk = null
        pendingConfirmation = null
        activeSessionId = null
        cancelUpdateNotifications(context)
        _state.update {
            it.copy(
                release = latest,
                status = UpdateStatus.Downloading,
                errorDetail = null,
                downloadProgress = null,
                awaitingPermission = false,
                awaitingConfirmation = false,
                silentInstallExpected = silentInstallExpected(context),
                settingsAttempts = 0,
                silent = false,
            )
        }
        downloadJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // 更新包属于安装输入，不放可被系统随时清掉的 cacheDir。
                    val dir = File(context.filesDir, "updates")
                    if (!dir.exists()) dir.mkdirs()
                    dir.listFiles()
                        ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                        ?.forEach { it.delete() }
                    val file = File(dir, "${UUID.randomUUID()}.apk")
                    GithubApi.downloadUpdate(latest, file, progressListener())
                    file
                }
            }
            result.onSuccess { file ->
                // 下载完成后校验包名/版本/minSdk/签名，再交给安装链。
                val blocker = withContext(Dispatchers.IO) {
                    apkTargetBlocker(context, file)
                        ?: if (signatureMatches(context, file)) {
                            null
                        } else {
                            "更新包签名与当前应用不一致，无法覆盖安装"
                        }
                }
                if (blocker != null) {
                    file.delete()
                    _state.update {
                        it.copy(status = UpdateStatus.InstallError, errorDetail = blocker, downloadProgress = null)
                    }
                    return@onSuccess
                }
                withContext(Dispatchers.IO) {
                    runCatching { CacheManager(context).checkCache() }
                }
                installingApk = file
                retryInstall(context, file)
            }.onFailure {
                // 用户主动取消（离开 App / 取消下载）不算失败
                if (it is CancellationException) return@onFailure
                updateLogger.warn(it) { "Failed to download update" }
                _state.update { s ->
                    s.copy(
                        status = UpdateStatus.DownloadError,
                        errorDetail = it.message ?: it::class.simpleName,
                    )
                }
            }
        }
    }

    /** 下载中的真实进度：Ktor 的网络分块可能非常频繁，UI 最多 10Hz 更新一次。 */
    private fun progressListener() = object : ProgressListener {
        private var lastUiUpdate = 0L

        override suspend fun onProgress(bytesSentTotal: Long, contentLength: Long?) {
            val now = SystemClock.elapsedRealtime()
            val finished = contentLength != null && bytesSentTotal >= contentLength
            if (!finished && now - lastUiUpdate < 100L) return
            lastUiUpdate = now
            withContext(Dispatchers.Main) {
                _state.update {
                    it.copy(
                        downloadProgress = if (contentLength != null && contentLength > 0) {
                            (bytesSentTotal.toFloat() / contentLength).coerceIn(0f, 1f)
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    /** 用户关掉提示卡：回到 Idle，本进程不再自动弹出；下载中的话状态不受影响。 */
    fun dismissPrompt() {
        pendingConfirmation = null
        _state.update {
            it.copy(
                status = UpdateStatus.Idle,
                silent = false,
                awaitingPermission = false,
                awaitingConfirmation = false,
            )
        }
    }

    /**
     * 从系统设置或安装确认页返回时只处理需要跨页面衔接的状态。
     * 安装成功 / 失败由 PackageInstaller 广播为准，这里不再用轮询把「仍在安装」误判成取消。
     */
    fun onResume(context: Context) {
        if (!_state.value.awaitingPermission) return
        val apk = installingApk
        _state.update { it.copy(awaitingPermission = false) }
        if (apk == null) {
            _state.update { it.copy(status = UpdateStatus.Idle) }
            return
        }
        scope.launch {
            if (canInstallPackages(context)) {
                retryInstall(context, apk)
            } else {
                onInstallPermissionRequired(context, apk)
            }
        }
    }

    /** 错误卡片的「再试一次」：安装失败复用已校验 APK，下载失败重新下载，其余重新检查。 */
    fun retry(context: Context) {
        when (_state.value.status) {
            UpdateStatus.InstallError -> {
                val apk = installingApk
                if (apk != null && apk.exists()) {
                    scope.launch { retryInstall(context, apk) }
                } else {
                    check(context)
                }
            }

            UpdateStatus.DownloadError -> download(context)
            else -> check(context)
        }
    }

    private suspend fun retryInstall(context: Context, apk: File) {
        if (!apk.exists()) {
            onInstallFailure(PackageInstaller.STATUS_FAILURE_INVALID, "安装包不存在，请重新下载")
            return
        }
        _state.update {
            it.copy(
                status = UpdateStatus.Installing,
                errorDetail = null,
                downloadProgress = null,
                awaitingPermission = false,
                awaitingConfirmation = false,
                silentInstallExpected = silentInstallExpected(context),
            )
        }
        pendingConfirmation = null
        activeSessionId = null
        val result = try {
            installViaSession(context, apk) { sessionId -> activeSessionId = sessionId }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is SecurityException) {
                SessionInstallResult.PermissionRequired
            } else {
                SessionInstallResult.Failed(t)
            }
        }
        when (result) {
            is SessionInstallResult.Committed -> {
                updateLogger.info { "PackageInstaller session ${result.sessionId} committed" }
            }

            SessionInstallResult.PermissionRequired -> {
                activeSessionId = null
                onInstallPermissionRequired(context, apk)
            }

            is SessionInstallResult.Failed -> {
                activeSessionId = null
                onInstallFailure(
                    PackageInstaller.STATUS_FAILURE,
                    result.error.message ?: result.error::class.simpleName.orEmpty(),
                )
            }
        }
    }

    /**
     * 权限预检未通过时引导用户去设置；设置页打不开或已达尝试上限时导出 APK，
     * 至少给用户一个可操作的手动安装入口。
     */
    private suspend fun onInstallPermissionRequired(context: Context, apk: File) {
        val attempts = _state.value.settingsAttempts
        if (attempts < MAX_SETTINGS_ATTEMPTS && openInstallPermissionSettings(context)) {
            _state.update {
                it.copy(
                    settingsAttempts = attempts + 1,
                    awaitingPermission = true,
                    awaitingConfirmation = false,
                    status = UpdateStatus.Installing,
                )
            }
            return
        }
        val exported = withContext(Dispatchers.IO) { exportApkForManualInstall(context, apk) }
        val detail = if (exported != null) {
            context.getString(com.github.mytv.bv.appui.R.string.settings_update_install_manual, exported)
        } else {
            context.getString(com.github.mytv.bv.appui.R.string.settings_update_install_export_failed)
        }
        _state.update {
            it.copy(
                status = UpdateStatus.InstallError,
                awaitingPermission = false,
                awaitingConfirmation = false,
                errorDetail = detail,
            )
        }
    }

    /** 安装成功时清空状态和已提交的 APK；进程随后会被系统替换。 */
    private fun finishInstalled() {
        downloadJob?.cancel()
        downloadJob = null
        installingApk?.delete()
        installingApk = null
        pendingConfirmation = null
        activeSessionId = null
        _state.value = UpdateUiState()
    }

    /** 忽略旧会话被清理时迟到的状态广播；进程重启后没有 active ID 时仍接受系统结果。 */
    fun shouldHandleInstallStatus(sessionId: Int, status: Int): Boolean {
        val active = activeSessionId
        if (active != null) return sessionId == active
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) return false
        return _state.value.status !in setOf(
            UpdateStatus.Checking,
            UpdateStatus.Downloading,
            UpdateStatus.Installing,
        )
    }

    /** PackageInstaller 要求用户确认：这是正常分支，不是失败。 */
    fun onInstallPendingUserAction() {
        _state.update {
            it.copy(
                status = UpdateStatus.Installing,
                awaitingPermission = false,
                awaitingConfirmation = true,
                errorDetail = null,
            )
        }
    }

    /** 系统要求确认：保存确认 Intent，通知和页面按钮都可作为再次拉起的入口。 */
    fun onInstallConfirmationRequired(confirm: Intent) {
        pendingConfirmation = confirm
        _state.update { it.copy(awaitingConfirmation = true) }
    }

    /** 页面上的「打开安装确认」入口；失败时保留 Intent，并重新给出通知入口。 */
    fun launchPendingConfirmation(context: Context): Boolean {
        val confirm = pendingConfirmation ?: return false
        val launched = runCatching {
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!launched) {
            _state.update {
                it.copy(
                    errorDetail = context.getString(
                        com.github.mytv.bv.appui.R.string.settings_update_install_confirm_launch_failed
                    )
                )
            }
            showConfirmationNotification(context, confirm)
        } else {
            _state.update { it.copy(errorDetail = null) }
        }
        return launched
    }

    fun onInstallSuccess() {
        finishInstalled()
    }

    fun onInstallFailure(status: Int, detail: String) {
        updateLogger.warn { "Install failed status=$status detail=$detail" }
        pendingConfirmation = null
        _state.update {
            it.copy(
                status = UpdateStatus.InstallError,
                awaitingPermission = false,
                awaitingConfirmation = false,
                errorDetail = detail,
            )
        }
    }
}

/**
 * 授权页全打不开：把已下载并校验过的 APK 复制到用户够得着的地方，让文件管理器 / U 盘能装上。
 * 返回给界面看的路径，null 表示导出失败。
 */
private fun exportApkForManualInstall(context: Context, apk: File): String? = runCatching {
    exportToDownloads(context, apk)?.let { return@runCatching it }
    val dir = File(context.getExternalFilesDir(null), MANUAL_INSTALL_DIR)
    if (!dir.exists()) dir.mkdirs()
    val target = File(dir, apk.name)
    apk.copyTo(target, overwrite = true)
    target.absolutePath
}.getOrNull()

/**
 * Android 10+：写进公共「下载」目录（MediaStore），不需要存储权限，文件管理器直接能看到。
 * 返回形如 Download/update/xxx.apk 的展示路径；更低版本或写失败返回 null。
 */
private fun exportToDownloads(context: Context, apk: File): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return runCatching {
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$MANUAL_INSTALL_DIR"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, apk.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        resolver.openOutputStream(uri)?.use { output ->
            apk.inputStream().use { input -> input.copyTo(output) }
        } ?: return@runCatching null
        // IS_PENDING 归零之后文件才对其他应用可见
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        "$relativePath/${apk.name}"
    }.getOrNull()
}


private val signatureFlags: Int
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        @Suppress("DEPRECATION")
        PackageManager.GET_SIGNATURES
    }

/** 签名证书公钥的 SHA-256；多个签名者用逗号分隔，读不到返回 null。 */
private fun PackageInfo.signerDigest(): String? = runCatching {
    val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        signingInfo?.apkContentsSigners
    } else {
        @Suppress("DEPRECATION")
        signatures
    }
    signatures?.joinToString(",") { signature ->
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(signature.toByteArray().inputStream()) as X509Certificate
        MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}.getOrNull()

/**
 * 更新包与本机签名不一致时，系统安装器只会给一句「应用未安装」。
 * 提前判断并说明原因（本地 debug 包装 CI 包就是这种情况）；读不到签名时放行，交给系统兜底。
 */
private fun signatureMatches(context: Context, apk: File): Boolean {
    val pm = context.packageManager
    val flags = signatureFlags
    val installedInfo = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        }
    }.getOrNull()
    val archiveInfo = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, flags)
        }
    }.getOrNull()
    val installed = installedInfo?.signerDigest()
    val archive = archiveInfo?.signerDigest()

    // 桥接版更新到 myBV 是“新装另一个应用”，允许签名换新；优先用构建时固定的证书指纹。
    if (context.packageName == LegacyMigrationContract.LEGACY_APP_ID &&
        archiveInfo?.packageName == LegacyMigrationContract.NEW_APP_ID
    ) {
        val pinned = BuildConfig.MYBV_CERT_SHA256.trim()
        if (pinned.isNotEmpty()) {
            return archive.equals(pinned, ignoreCase = true)
        }
    }

    if (installed.isNullOrEmpty() || archive.isNullOrEmpty()) return true
    return installed.equals(archive, ignoreCase = true)
}

/**
 * 装错包 / 降级 / 系统版本保护：包名必须与预期一致，versionCode 必须严格高于已安装版本，
 * minSdk 不能高于当前设备。桥接版首次安装 myBV 时目标包尚未安装，没有版本可比。
 */
private fun apkTargetBlocker(context: Context, apk: File): String? = runCatching {
    val pm = context.packageManager
    val archive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageArchiveInfo(apk.absolutePath, 0)
    } ?: return@runCatching "无法解析安装包，文件可能已损坏"
    val expected = if (context.packageName == LegacyMigrationContract.LEGACY_APP_ID) {
        LegacyMigrationContract.NEW_APP_ID
    } else {
        context.packageName
    }
    if (archive.packageName != expected) return@runCatching "安装包与当前应用不匹配（${archive.packageName}）"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        val minSdk = archive.applicationInfo?.minSdkVersion
        if (minSdk != null && minSdk > Build.VERSION.SDK_INT) {
            return@runCatching "安装包要求 Android API $minSdk，当前设备为 API ${Build.VERSION.SDK_INT}"
        }
    }
    val installed = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(archive.packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(archive.packageName, 0)
        }
    }.getOrNull() ?: return@runCatching null
    val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        archive.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        archive.versionCode.toLong()
    }
    val installedVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        installed.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        installed.versionCode.toLong()
    }
    if (archiveVersion <= installedVersion) {
        "安装包版本 $archiveVersion 不高于已安装的 $installedVersion"
    } else {
        null
    }
}.getOrElse { "无法校验安装包：${it.message ?: it::class.simpleName}" }

/**
 * 是否有可装的更新。桥接版装的是另一个应用（myBV），拿自己的 versionCode 和 myBV 的
 * revision 比没有意义：只要 myBV 还没装就提示安装；新版 myBV 则比较自己的 versionCode。
 */
internal fun updateAvailable(context: Context, revision: Int): Boolean =
    if (context.packageName == LegacyMigrationContract.LEGACY_APP_ID) {
        runCatching {
            context.packageManager.getPackageInfo(LegacyMigrationContract.NEW_APP_ID, 0)
        }.isFailure
    } else {
        revision > BuildConfig.VERSION_CODE
    }
