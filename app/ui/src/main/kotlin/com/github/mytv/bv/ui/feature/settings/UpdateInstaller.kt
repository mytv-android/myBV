package com.github.mytv.bv.ui.feature.settings

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StrictMode
import android.provider.Settings
import androidx.core.content.FileProvider
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.migration.LegacyMigrationContract
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val installerLogger = KotlinLogging.logger("BvUpdateInstaller")

internal const val EXTRA_UPDATE_SESSION_ID = "com.github.mytv.bv.extra.UPDATE_SESSION_ID"

/** 与 manifest 中 ${applicationId}.action.UPDATE_INSTALL_STATUS 保持一致。 */
internal fun installStatusAction(context: Context): String =
    "${context.packageName}.action.UPDATE_INSTALL_STATUS"

/**
 * Android 12 以下 PackageInstaller 会话必然要求用户确认，而部分电视 ROM 的安装包管理器
 * 不处理系统给出的确认 Intent（如 CONFIRM_INSTALL）；先交给 ROM 自带安装器更稳妥。
 */
internal fun preferSystemInstallerBeforeSession(sdkInt: Int): Boolean =
    sdkInt < Build.VERSION_CODES.S

/** Android 8 起，发起安装前必须获得本应用专属的「安装未知应用」授权。 */
internal fun canInstallPackages(context: Context): Boolean =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        true
    } else {
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

/**
 * 打开「安装未知应用」授权页。部分电视 ROM 不认专页，逐级回退到全局页和应用详情页。
 *
 * @return 是否成功拉起至少一个设置页面。
 */
internal fun openInstallPermissionSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
    val packageUri = Uri.parse("package:${context.packageName}")
    val intents = listOf(
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri),
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
        Intent(Settings.ACTION_SECURITY_SETTINGS),
    )
    return intents.any { intent ->
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { installerLogger.warn(it) { "No activity handled settings intent: ${intent.action}" } }
            .isSuccess
    }
}

/**
 * 从 Manifest 合并结果里找本应用声明的 FileProvider authority，找不到才退回约定值。
 * 不自己另造 authority：Manifest 里改了名字而这里没跟上，系统安装器会直接读不到包。
 */
internal fun updateFileProviderAuthority(context: Context): String {
    val flags = PackageManager.GET_PROVIDERS
    val info = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, flags)
        }
    }.getOrNull()
    return info?.providers
        ?.firstOrNull { it.name == FileProvider::class.java.name }
        ?.authority
        ?.takeIf { it.isNotBlank() }
        ?: "${context.packageName}.provider"
}

/**
 * 授权设置页全部拉不起来时的兜底：把已下载并校验过的 APK 交给 ROM 自带的安装器。
 * 安装以 ROM 安装器自己的身份发起，不受本应用 appop 限制——电视应用市场走的都是这条路。
 *
 * 先试 FileProvider 的 content://，再退到老 ROM 只认的 file://。两种 URI 都依次尝试
 * ACTION_VIEW 与 ACTION_INSTALL_PACKAGE，避免个别固件只注册其中一个 action。
 *
 * @return 是否真的拉起了某个安装器。
 */
@Suppress("DEPRECATION") // ACTION_INSTALL_PACKAGE 是老 ROM 唯一的安装入口，不能换掉
internal fun launchSystemInstaller(context: Context, apk: File): Boolean {
    if (!apk.exists()) return false
    val contentUri = runCatching {
        FileProvider.getUriForFile(context, updateFileProviderAuthority(context), apk)
    }.onFailure {
        installerLogger.warn(it) { "Failed to expose update APK via FileProvider" }
    }.getOrNull()
    if (contentUri != null && launchSystemInstallerIntents(context, contentUri, grantRead = true)) {
        return true
    }

    // 少数电视 ROM 的安装器只认 file://；Android 7+ 默认会拦截跨应用 file URI。
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        runCatching {
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
        }.onFailure {
            installerLogger.warn(it) { "Failed to allow file URI exposure for system installer" }
        }
    }
    return launchSystemInstallerIntents(context, Uri.fromFile(apk), grantRead = false)
}

@Suppress("DEPRECATION")
private fun launchSystemInstallerIntents(context: Context, uri: Uri, grantRead: Boolean): Boolean {
    val intents = listOf(
        Intent(Intent.ACTION_VIEW),
        Intent(Intent.ACTION_INSTALL_PACKAGE),
    )
    return intents.any { action ->
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            (if (grantRead) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0)
        val intent = Intent(action)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(flags)
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            installerLogger.warn(it) { "No system installer handled $action for ${uri.scheme} URI" }
        }.isSuccess
    }
}

/**
 * 只有 Android 12+ 且本应用已经是目标包的 installer of record 时，系统才有可能采纳
 * USER_ACTION_NOT_REQUIRED。OEM ROM 仍可能强制确认，因此这里只用于提示文案。
 */
internal fun silentInstallExpected(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    // 桥接版安装 myBV 属于新装另一个应用，不是更新，系统一定要求确认。
    if (context.packageName == LegacyMigrationContract.LEGACY_APP_ID) return false
    val installer = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        }
    }.getOrNull()
    return installer == context.packageName
}

internal sealed interface SessionInstallResult {
    data class Committed(val sessionId: Int) : SessionInstallResult
    data object PermissionRequired : SessionInstallResult
    data class Failed(val error: Throwable) : SessionInstallResult
}

/**
 * PackageInstaller 会话安装的主路径。APK 字节直接写入 session，不经过 FileProvider。
 *
 * commit 成功后 session 归系统所有，这里不再 abandon；创建或写入失败时清理刚创建的 session。
 */
internal suspend fun installViaSession(
    context: Context,
    file: File,
    onSessionCreated: (Int) -> Unit = {},
): SessionInstallResult {
    if (!canInstallPackages(context)) return SessionInstallResult.PermissionRequired
    return withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller

        val targetPackage = if (context.packageName == LegacyMigrationContract.LEGACY_APP_ID) {
            LegacyMigrationContract.NEW_APP_ID
        } else {
            context.packageName
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(targetPackage)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setInstallReason(PackageManager.INSTALL_REASON_USER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // 只是请求：非 installer of record、非更新或 OEM 策略都会退回用户确认。
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
            }
        }

        val sessionId = try {
            installer.createSession(params)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            installerLogger.warn(t) { "Failed to create PackageInstaller session" }
            runCatching { installer.mySessions }.getOrNull()?.forEach { info ->
                runCatching { installer.abandonSession(info.sessionId) }
            }
            return@withContext if (t is SecurityException) {
                SessionInstallResult.PermissionRequired
            } else {
                SessionInstallResult.Failed(t)
            }
        }
        onSessionCreated(sessionId)
        // 新会话已登记后再清理旧会话，避免旧会话的 ABORTED 回调覆盖本次安装状态。
        runCatching { installer.mySessions }
            .getOrNull()
            ?.filter { it.sessionId != sessionId }
            ?.forEach { info ->
                runCatching { installer.abandonSession(info.sessionId) }
                    .onFailure { installerLogger.warn(it) { "Failed to abandon stale session ${info.sessionId}" } }
            }
        var committed = false
        try {
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        output.flush()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            session.fsync(output)
                        }
                    }
                }
                val resultIntent = Intent(context, UpdateInstallReceiver::class.java)
                    .setAction(installStatusAction(context))
                    .putExtra(EXTRA_UPDATE_SESSION_ID, sessionId)
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    resultIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(pendingIntent.intentSender)
                committed = true
            }
            SessionInstallResult.Committed(sessionId)
        } catch (t: Throwable) {
            if (!committed) runCatching { installer.abandonSession(sessionId) }
            if (t is CancellationException) throw t
            if (committed) {
                // close() 在 commit 后抛错时不能把已交给系统的会话当成失败再清理。
                SessionInstallResult.Committed(sessionId)
            } else {
                installerLogger.warn(t) { "PackageInstaller session install failed" }
                if (t is SecurityException) {
                    SessionInstallResult.PermissionRequired
                } else {
                    SessionInstallResult.Failed(t)
                }
            }
        }
    }
}

/**
 * 这些失败不是安装包或设备本身的问题（会话被中止、被策略拦截、笼统失败），
 * 换 ROM 自带安装器还有机会成功。INVALID / CONFLICT / STORAGE / INCOMPATIBLE
 * 换安装器也没用，保留原始原因让用户知道该换包还是清空间。
 */
internal fun shouldFallbackToSystemInstaller(status: Int): Boolean = when (status) {
    PackageInstaller.STATUS_FAILURE_ABORTED,
    PackageInstaller.STATUS_FAILURE,
    PackageInstaller.STATUS_FAILURE_BLOCKED,
    -> true

    else -> false
}

/** PackageInstaller 状态码转成用户可读原因。 */
internal fun describeInstallStatus(context: Context, status: Int, message: String?): String {
    val detail = message?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
    return when (status) {
        PackageInstaller.STATUS_FAILURE_BLOCKED ->
            context.getString(R.string.settings_update_install_failure_blocked) + detail
        PackageInstaller.STATUS_FAILURE_ABORTED ->
            context.getString(R.string.settings_update_install_cancelled)
        PackageInstaller.STATUS_FAILURE_INVALID ->
            context.getString(R.string.settings_update_install_failure_invalid) + detail
        PackageInstaller.STATUS_FAILURE_CONFLICT ->
            context.getString(R.string.settings_update_install_failure_conflict) + detail
        PackageInstaller.STATUS_FAILURE_STORAGE ->
            context.getString(R.string.settings_update_install_failure_storage) + detail
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
            context.getString(R.string.settings_update_install_failure_incompatible) + detail
        else -> context.getString(
            R.string.settings_update_install_failure_generic,
            message?.takeIf { it.isNotBlank() } ?: "未知错误",
        )
    }
}

/** Android 13+ 使用带类型版本，避免读取系统确认 Intent 时的弃用警告。 */
internal fun confirmIntent(intent: Intent): Intent? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
    }
