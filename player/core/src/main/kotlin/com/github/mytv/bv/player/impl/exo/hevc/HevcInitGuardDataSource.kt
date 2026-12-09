package com.github.mytv.bv.player.impl.exo.hevc

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * 在媒体字节进入 `ProgressiveMediaSource` 之前，就地净化 HEVC init segment 的
 * `hvcC`，规避 Media3 `HevcConfig` 对空 `layerInfos` 取下标导致的
 * `ExoPlaybackException: Source error`（见 [HevcHvcCSanitizer]）。
 *
 * 只在 `position == 0` 时探查，且探查范围由 [HevcInitProbe] 按 MP4 box 结构收窄：
 * 非 MP4/非目标只读极少的头部字节就透传；只有 `moov` 位于文件头且含 HEVC
 * `hvcC` 时才继续读有界 `moov`。净化是等长改写，已消费的前缀原样返回，其余字节
 * 仍然直接走底层 [DataSource]，总偏移与长度都不变。
 *
 * 调用方应只把本工厂接到视频轨的 `ProgressiveMediaSource` 上；音频轨没有
 * `hvcC`，包起来只会多一次无意义的探查。
 *
 * 与 `SponsorLandingCache` 之类的外层包装互不影响：本类只需包在真正读网络的
 * `DataSource.Factory` 外面。
 */
@OptIn(UnstableApi::class)
internal class HevcInitGuardDataSource(
    private val upstream: DataSource,
) : DataSource {

    private var prefix: ByteArray? = null
    private var prefixPosition = 0

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val openedLength = upstream.open(dataSpec)
        prefix = null
        prefixPosition = 0
        if (dataSpec.position == 0L) {
            val probed = HevcInitProbe.probe { buffer, offset, length ->
                upstream.read(buffer, offset, length)
            }
            if (probed.isNotEmpty()) prefix = probed
        }
        return openedLength
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val buffered = prefix ?: return upstream.read(buffer, offset, length)
        if (prefixPosition < buffered.size) {
            val count = minOf(length, buffered.size - prefixPosition)
            System.arraycopy(buffered, prefixPosition, buffer, offset, count)
            prefixPosition += count
            return count
        }
        prefix = null
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        prefix = null
        upstream.close()
    }

    /** 把净化包装到任意 [DataSource.Factory] 外面。 */
    class Factory(
        private val upstream: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            HevcInitGuardDataSource(upstream.createDataSource())
    }
}
