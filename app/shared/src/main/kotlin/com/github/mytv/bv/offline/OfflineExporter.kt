package com.github.mytv.bv.offline

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.util.fException
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

enum class OfflineExportError { Missing, NoSpace, Unsupported, Storage }

/** 把一条缓存的画面和声音合并成一个 MP4，存进系统相册的「Movies/myBV」。只换封装，不重新编码。 */
@Single
class OfflineExporter(
    private val storage: OfflineStorage,
    private val manager: OfflineManager,
) {
    companion object {
        /** 相册里的子目录 */
        const val ALBUM = "myBV"
        private const val MIME = "video/mp4"
        private const val MIN_BUFFER_BYTES = 2 shl 20

        /** 文件名按码点限长：60 个汉字 180 字节，离各种文件系统的上限都还远 */
        private const val MAX_NAME_LENGTH = 60
        private val InvalidNameChars = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")
        private val logger = KotlinLogging.logger { }
    }

    private val context: Context get() = BVApp.context

    /** 成功返回 null。Android 9 及以下要先拿到存储权限。 */
    suspend fun export(item: OfflineItem, groupTitle: String): OfflineExportError? = withContext(Dispatchers.IO) {
        val dir = storage.dirOf(item) ?: return@withContext OfflineExportError.Missing
        val video = File(dir, OfflineStorage.VIDEO).takeIf { it.exists() }
            ?: return@withContext OfflineExportError.Missing
        val audio = File(dir, OfflineStorage.AUDIO).takeIf { it.exists() }
        val total = video.length() + (audio?.length() ?: 0L)
        val name = fileName(item, groupTitle)
        manager.reportExport(item.id, 0L, total)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) exportToMediaStore(item.id, video, audio, total, name)
            else exportToPublicDir(item.id, video, audio, total, name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: OfflineFailure) {
            if (e.error == OfflineError.NoSpace) OfflineExportError.NoSpace else OfflineExportError.Storage
        } catch (e: IOException) {
            logger.fException(e) { "Export failed" }
            if (diskFailure(e).error == OfflineError.NoSpace) OfflineExportError.NoSpace else OfflineExportError.Storage
        } catch (e: IllegalStateException) {
            // MediaMuxer 不认这种编码（杜比、Hi-Res、旧系统上的 HEVC / AV1）时抛的就是这两种
            logger.fException(e) { "Export unsupported" }
            OfflineExportError.Unsupported
        } catch (e: IllegalArgumentException) {
            logger.fException(e) { "Export unsupported" }
            OfflineExportError.Unsupported
        } catch (e: Exception) {
            logger.fException(e) { "Export failed" }
            OfflineExportError.Storage
        } finally {
            manager.finishExport(item.id)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun exportToMediaStore(
        id: Long, video: File, audio: File?, total: Long, name: String,
    ): OfflineExportError? {
        if (storage.freeBytes(context.getExternalFilesDir(null) ?: context.filesDir) < total) {
            return OfflineExportError.NoSpace
        }
        val resolver = context.contentResolver
        val uri: Uri = resolver.insert(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, MIME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: return OfflineExportError.Storage
        var done = false
        try {
            resolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                merge(
                    MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4),
                    video, audio, id, total,
                )
            } ?: return OfflineExportError.Storage
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            done = true
        } finally {
            if (!done) resolver.delete(uri, null, null)
        }
        return null
    }

    @Suppress("DEPRECATION")
    private suspend fun exportToPublicDir(
        id: Long, video: File, audio: File?, total: Long, name: String,
    ): OfflineExportError? {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), ALBUM)
        if (!dir.exists() && !dir.mkdirs()) return OfflineExportError.Storage
        if (storage.freeBytes(dir) < total) return OfflineExportError.NoSpace
        val file = generateSequence(0) { it + 1 }
            .map { File(dir, if (it == 0) "$name.mp4" else "$name ($it).mp4") }
            .first { !it.exists() }
        var done = false
        try {
            merge(
                MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4),
                video, audio, id, total,
            )
            done = true
        } finally {
            if (!done) file.delete()
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(MIME), null)
        return null
    }

    /** 两路按时间先后交替写，封装器才不会攒着一路等另一路 */
    private suspend fun merge(muxer: MediaMuxer, video: File, audio: File?, id: Long, total: Long) {
        val caller = currentCoroutineContext()
        val tracks = mutableListOf<Track>()
        try {
            tracks += Track(video, "video/")
            if (audio != null) tracks += Track(audio, "audio/")
            tracks.forEach { it.index = muxer.addTrack(it.format) }
            val buffer = ByteBuffer.allocate(tracks.maxOf { it.bufferSize })
            val info = MediaCodec.BufferInfo()
            var written = 0L
            var reported = 0L
            muxer.start()
            while (true) {
                caller.ensureActive()
                val track = tracks.filter { it.extractor.sampleTime >= 0L }.minByOrNull { it.extractor.sampleTime } ?: break
                buffer.clear()
                val size = track.extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val key = track.extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, track.extractor.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track.index, buffer, info)
                track.extractor.advance()
                written += size
                if (written - reported > 4L shl 20) {
                    reported = written
                    manager.reportExport(id, written, total)
                }
            }
            muxer.stop()
        } finally {
            tracks.forEach { it.extractor.release() }
            runCatching { muxer.release() }
        }
    }

    private class Track(file: File, mimePrefix: String) {
        val extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
        val format: MediaFormat
        var index = 0

        init {
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith(mimePrefix)
            } ?: throw IllegalStateException("no $mimePrefix track")
            extractor.selectTrack(track)
            format = extractor.getTrackFormat(track)
        }

        val bufferSize: Int
            get() = maxOf(
                MIN_BUFFER_BYTES,
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0,
            )
    }

    private fun fileName(item: OfflineItem, groupTitle: String): String {
        val raw = listOf(groupTitle, item.label, item.title)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
        val cleaned = InvalidNameChars.replace(raw, "_").trim()
        val limit = cleaned.offsetByCodePoints(0, minOf(MAX_NAME_LENGTH, cleaned.codePointCount(0, cleaned.length)))
        // 标题全是非法字符时用 av 号，至少认得出来
        return cleaned.substring(0, limit).trimEnd().ifEmpty { "av${item.aid}-${item.cid}" }
    }
}
