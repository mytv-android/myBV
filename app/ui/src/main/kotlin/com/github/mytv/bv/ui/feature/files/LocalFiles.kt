package com.github.mytv.bv.ui.feature.files

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.theme.BvType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

/** 读进来的一个本地文件。[folder] 只有从自带的目录浏览里选时才有。 */
internal class LocalFile(val name: String, val bytes: ByteArray, val folder: String? = null)

/**
 * 选一个本地文件并读进来。触屏用系统的文件选择器；电视上大多没有，用自带的目录浏览。
 * 放进组合就开始选，选完、取消或失败都会调 [onDismiss]。
 *
 * @param extensions 自带浏览里显示哪些文件（小写，不带点）
 * @param startFolder 自带浏览从哪个目录开始，空的从存储列表开始
 */
@Composable
internal fun OpenLocalFile(
    title: String,
    extensions: Set<String>,
    maxBytes: Int,
    onOpen: (LocalFile) -> Unit,
    onFail: (String) -> Unit,
    onDismiss: () -> Unit,
    startFolder: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalDeviceProfile.current.isTv
    var browsing by remember { mutableStateOf(isTv) }
    val failed = stringResource(R.string.files_read_failed)
    val tooLarge = stringResource(R.string.files_too_large, maxBytes / 1024 / 1024)

    fun read(folder: String?, open: () -> Pair<String, InputStream>) {
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val (name, stream) = open()
                    stream.use { it.readAtMost(maxBytes) }?.let { LocalFile(name, it, folder) }
                }
                if (file == null) onFail(tooLarge) else onOpen(file)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFail(failed)
            }
            onDismiss()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            // 从自带浏览里点进来的，取消后回到浏览
            if (!browsing) onDismiss()
        } else {
            read(folder = null) {
                val stream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
                context.displayName(uri) to stream
            }
        }
    }
    val openPicker: () -> Boolean = {
        try {
            picker.launch(arrayOf("*/*"))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
    val noPicker = stringResource(R.string.files_no_picker)
    LaunchedEffect(Unit) {
        if (!browsing && !openPicker()) browsing = true
    }
    if (browsing) {
        FolderBrowser(
            title = title,
            extensions = extensions,
            startFolder = startFolder,
            onPick = { file -> read(file.parent) { file.name to file.inputStream() } },
            onSystemPicker = { if (!openPicker()) onFail(noPicker) },
            onDismiss = onDismiss,
        )
    }
}

/**
 * 把文字存成文件。触屏让用户选位置；电视或没有文件选择器时存进「下载」目录。
 * 放进组合就开始存，[onResult] 是给用户看的结果。
 */
@Composable
internal fun SaveLocalFile(
    fileName: String,
    content: () -> String,
    onResult: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalDeviceProfile.current.isTv
    val saved = stringResource(R.string.files_saved)
    val failed = stringResource(R.string.files_save_failed)

    fun save(write: (ByteArray) -> String) {
        scope.launch {
            try {
                onResult(withContext(Dispatchers.IO) { write(content().toByteArray()) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onResult(failed)
            }
            onDismiss()
        }
    }

    val saveToDownloads: () -> Unit = {
        save { bytes -> context.getString(R.string.files_saved_to, context.writeToDownloads(fileName, bytes)) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BINARY)) { uri ->
        if (uri == null) {
            onDismiss()
        } else {
            save { bytes ->
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                    ?: throw FileNotFoundException()
                saved
            }
        }
    }
    LaunchedEffect(Unit) {
        if (isTv) {
            saveToDownloads()
        } else {
            try {
                picker.launch(fileName)
            } catch (_: ActivityNotFoundException) {
                saveToDownloads()
            }
        }
    }
}

/** 去掉文件名里不能用的字符。 */
internal fun safeFileName(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(80).ifEmpty { "myBV" }

private class StorageRoot(val name: String, val dir: File)

@Composable
private fun FolderBrowser(
    title: String,
    extensions: Set<String>,
    startFolder: String,
    onPick: (File) -> Unit,
    onSystemPicker: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var roots by remember { mutableStateOf(emptyList<StorageRoot>()) }
    // null 表示还在选存储
    var folder by remember { mutableStateOf<File?>(null) }
    var entries by remember { mutableStateOf<List<File>?>(null) }
    val firstItem = remember { FocusRequester() }

    // Android 13 起没有「读所有文件」的权限，只能看到 App 自己的目录
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { attempt++ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    LaunchedEffect(attempt) {
        val found = withContext(Dispatchers.IO) { context.storageRoots() }
        val start = withContext(Dispatchers.IO) {
            File(startFolder).takeIf { file ->
                startFolder.isNotEmpty() && file.isDirectory && file.canRead() && found.any { file.isInside(it.dir) }
            }
        }
        roots = found
        if (folder == null) folder = start
    }
    LaunchedEffect(folder, attempt) {
        entries = null
        val current = folder ?: return@LaunchedEffect
        entries = withContext(Dispatchers.IO) {
            current.listFiles().orEmpty()
                .filter { !it.isHidden && (it.isDirectory || it.extension.lowercase() in extensions) }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        }
    }
    LaunchedEffect(folder, entries, roots) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { firstItem.requestFocus() }
    }

    val up: () -> Unit = {
        val current = folder
        folder = if (current == null || roots.any { it.dir == current }) null else current.parentFile
    }
    BvOverlay(
        onDismiss = { if (folder != null) up() else onDismiss() },
        tvWidth = 480.dp,
        dismissOnOutside = false,
    ) {
        BvOverlayHeader(title, subtitle = folder?.path ?: stringResource(R.string.files_pick_storage))
        val current = folder
        LazyColumn(
            Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (current == null) {
                itemsIndexed(roots, key = { _, root -> root.dir.path }) { index, root ->
                    BvListItem(
                        title = root.name,
                        subtitle = root.dir.path,
                        icon = painterResource(if (index == 0) R.drawable.ic_storage_24 else R.drawable.ic_usb_24),
                        onClick = { folder = root.dir },
                        focusScale = 1.03f,
                        modifier = if (index == 0) Modifier.focusRequester(firstItem) else Modifier,
                    )
                }
                item(key = "system") {
                    BvListItem(
                        title = stringResource(R.string.files_system_picker),
                        icon = painterResource(R.drawable.ic_folder_open_24),
                        onClick = onSystemPicker,
                        focusScale = 1.03f,
                    )
                }
            } else {
                val files = entries
                item(key = "..") {
                    BvListItem(
                        title = stringResource(R.string.files_up),
                        icon = painterResource(R.drawable.ic_arrow_back_24),
                        onClick = up,
                        focusScale = 1.03f,
                        modifier = if (files.isNullOrEmpty()) Modifier.focusRequester(firstItem) else Modifier,
                    )
                }
                itemsIndexed(files.orEmpty(), key = { _, file -> file.name }) { index, file ->
                    BvListItem(
                        title = file.name,
                        icon = painterResource(
                            if (file.isDirectory) R.drawable.ic_folder_24 else R.drawable.ic_description_24
                        ),
                        onClick = { if (file.isDirectory) folder = file else onPick(file) },
                        focusScale = 1.03f,
                        modifier = if (index == 0) Modifier.focusRequester(firstItem) else Modifier,
                    )
                }
                if (files != null && files.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.files_empty, extensions.joinToString("、") { it.uppercase() }),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            style = BvType.Label,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private const val BINARY = "application/octet-stream"
private const val SAVE_FOLDER = "myBV"

/** 本机和插着的 U 盘。系统不让看整块存储时，退到 App 在那块存储上的目录。 */
private fun Context.storageRoots(): List<StorageRoot> {
    val manager = getSystemService(StorageManager::class.java)
    return ContextCompat.getExternalFilesDirs(this, null).mapIndexedNotNull { index, dir ->
        if (dir == null) return@mapIndexedNotNull null
        val state = Environment.getExternalStorageState(dir)
        if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) {
            return@mapIndexedNotNull null
        }
        val root = File(dir.path.substringBefore("/Android/"))
        val name = when {
            index == 0 -> getString(R.string.files_internal)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.N ->
                runCatching { manager?.getStorageVolume(dir)?.getDescription(this) }.getOrNull()

            else -> null
        }
        StorageRoot(name?.takeIf { it.isNotBlank() } ?: root.name, if (root.listFiles() != null) root else dir)
    }
}

private fun File.isInside(root: File): Boolean = path == root.path || path.startsWith(root.path + "/")

/** 超过 [limit] 时返回 null。 */
private fun InputStream.readAtMost(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > limit) return null
        out.write(buffer, 0, count)
    }
}

private fun Context.displayName(uri: Uri): String {
    val name = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return name ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
}

/** 返回给用户看的位置。Android 9 及以下写公共目录要权限，存在 App 自己的下载目录。 */
private fun Context.writeToDownloads(fileName: String, bytes: ByteArray): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, BINARY)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SAVE_FOLDER")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw FileNotFoundException()
        contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw FileNotFoundException()
        return "${Environment.DIRECTORY_DOWNLOADS}/$SAVE_FOLDER/$fileName"
    }
    val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
    dir.mkdirs()
    return File(dir, fileName).also { it.writeBytes(bytes) }.path
}
