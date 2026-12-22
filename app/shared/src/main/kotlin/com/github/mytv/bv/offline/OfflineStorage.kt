package com.github.mytv.bv.offline

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import com.github.mytv.bv.BVApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.io.File

/**
 * 一个可以存缓存的位置。
 *
 * @param name 系统给的名字；本机和没插上的存储为空，由界面补文案
 * @param root 这个存储上归本应用的目录；null = 没插上
 */
data class OfflineVolume(
    val id: String,
    val name: String,
    val root: File?,
    val freeBytes: Long,
    val totalBytes: Long,
) {
    val available: Boolean get() = root != null
    val internal: Boolean get() = id == INTERNAL

    companion object {
        const val INTERNAL = "internal"
    }
}

/**
 * 缓存文件放哪：本机放 noBackupFilesDir（不进系统备份，也不会被「清除缓存」清掉），
 * U 盘和存储卡放系统分给本应用的目录，不需要存储权限。
 */
@Single
class OfflineStorage {
    companion object {
        const val VIDEO = "video.m4s"
        const val AUDIO = "audio.m4s"
        const val PART = ".part"

        /** 开始下载前要求多留的空间，避免把系统盘写满 */
        const val RESERVE_BYTES = 200L shl 20

        private const val ROOT_DIR = "offline"
        private val VolumeIdRegex = Regex("^/storage/([^/]+)/")
    }

    private val context: Context get() = BVApp.context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _volumes = MutableStateFlow<List<OfflineVolume>>(emptyList())

    /** 第一个总是本机；用过但现在没插上的也在里面 */
    val volumes: StateFlow<List<OfflineVolume>> = _volumes.asStateFlow()

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        scope.launch { refresh() }
                    }
                },
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
        scope.launch { refresh() }
    }

    /** 重新读各个存储和剩余空间 */
    suspend fun refresh(): List<OfflineVolume> = withContext(Dispatchers.IO) {
        val mounted = readMounted()
        val known = runCatching { OfflineDatabase.get(context).offlineDao().usedVolumes() }.getOrDefault(emptyList())
        val missing = known.filter { id -> mounted.none { it.id == id } }
            .map { OfflineVolume(it, name = "", root = null, freeBytes = 0L, totalBytes = 0L) }
        (mounted + missing).also { _volumes.value = it }
    }

    private fun readMounted(): List<OfflineVolume> = buildList {
        add(volumeOf(OfflineVolume.INTERNAL, "", context.noBackupFilesDir))
        val manager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        // 第一个是主外部存储，绝大多数设备和本机是同一块空间，不重复列
        ContextCompat.getExternalFilesDirs(context, null).drop(1).forEach { dir ->
            if (dir == null || Environment.getExternalStorageState(dir) != Environment.MEDIA_MOUNTED) return@forEach
            val id = VolumeIdRegex.find(dir.absolutePath)?.groupValues?.get(1) ?: return@forEach
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching { manager?.getStorageVolume(dir)?.getDescription(context) }.getOrNull().orEmpty()
            } else ""
            add(volumeOf(id, name.ifBlank { id }, dir))
        }
    }

    private fun volumeOf(id: String, name: String, root: File): OfflineVolume {
        val stat = runCatching {
            root.mkdirs()
            StatFs(root.absolutePath)
        }.getOrNull()
        return OfflineVolume(id, name, root, stat?.availableBytes ?: 0L, stat?.totalBytes ?: 0L)
    }

    fun volume(id: String): OfflineVolume? = _volumes.value.firstOrNull { it.id == id }

    /** 条目的目录；存储没插上时返回 null。目录名用 cid：同一账号下唯一，拔插 U 盘后仍然对得上。 */
    fun dirOf(item: OfflineItem, volumeId: String = item.volumeId): File? {
        val root = if (volumeId == OfflineVolume.INTERNAL) context.noBackupFilesDir else volume(volumeId)?.root
        return root?.let { File(it, "$ROOT_DIR/${item.ownerMid}/${item.cid}") }
    }

    /** 作品封面，放本机，U 盘拔掉时列表照样有图 */
    fun groupCover(groupId: String): File =
        File(context.noBackupFilesDir, "$ROOT_DIR/covers/${groupId.replace(':', '_')}.jpg")

    fun freeBytes(dir: File): Long {
        dir.mkdirs()
        return runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)
    }

    /** 本机上没有对应记录的目录（删除时进程被杀留下的），启动时清掉。U 盘可能来自别的设备，不动。 */
    suspend fun cleanOrphans() = withContext(Dispatchers.IO) {
        val dao = OfflineDatabase.get(context).offlineDao()
        val root = File(context.noBackupFilesDir, ROOT_DIR)
        root.listFiles()?.forEach { owner ->
            val mid = owner.name.toLongOrNull() ?: return@forEach
            val alive = dao.cidsOf(mid).toSet()
            owner.listFiles()?.forEach { dir ->
                val cid = dir.name.toLongOrNull()
                if (cid != null && cid !in alive) dir.deleteRecursively()
            }
        }
    }
}

/** 目录里已经下载的音视频字节数，没下完的分段也算 */
internal fun File.downloadedBytes(): Long =
    listOf(OfflineStorage.VIDEO, OfflineStorage.AUDIO).sumOf { name ->
        File(this, name).length().takeIf { it > 0L } ?: File(this, name + OfflineStorage.PART).length()
    }
