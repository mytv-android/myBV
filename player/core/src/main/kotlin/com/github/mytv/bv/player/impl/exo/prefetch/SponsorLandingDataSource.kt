package com.github.mytv.bv.player.impl.exo.prefetch

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * 把 [PrefetchStream] 接到 media3 的 `DataSource` 上的薄适配层。
 *
 * 这里刻意不做任何业务判断：命中与否、长度怎么写、何时接回上游，全部由纯 Kotlin 的
 * [PrefetchStream] 决定；本类只负责把 `DataSpec` 拆成 `(position, length)` 并转发读写，
 * 这样 Android 类型不会渗进可测试的核心逻辑。
 */
@UnstableApi
@OptIn(UnstableApi::class)
internal class SponsorLandingDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val cache: LandingRangeCache,
) : DataSource.Factory {

    override fun createDataSource(): DataSource =
        SponsorLandingDataSource(upstreamFactory.createDataSource(), cache)
}

@UnstableApi
@OptIn(UnstableApi::class)
internal class SponsorLandingDataSource(
    private val upstream: DataSource,
    private val cache: LandingRangeCache,
) : DataSource {

    private var openSpec: DataSpec? = null
    private var stream: PrefetchStream? = null
    private var passthrough = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        openSpec = dataSpec

        val eligible = dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET &&
            dataSpec.httpBody == null &&
            dataSpec.position >= 0L
        if (!eligible) {
            passthrough = true
            return upstream.open(dataSpec)
        }

        val stream = PrefetchStream(
            cache = cache,
            key = SponsorLandingCache.cacheKey(dataSpec.uri.toString()),
            upstream = object : PrefetchStream.Upstream {
                override fun open(position: Long, length: Long): Long =
                    upstream.open(
                        dataSpec.buildUpon()
                            .setPosition(position)
                            .setLength(length)
                            .build(),
                    )

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    upstream.read(buffer, offset, length)

                override fun close() = upstream.close()
            },
        )
        this.stream = stream
        return stream.open(dataSpec.position, dataSpec.length)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        stream?.let { return it.read(buffer, offset, length) }
        return if (passthrough) upstream.read(buffer, offset, length) else C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = openSpec?.uri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        stream?.close()
        stream = null
        if (passthrough) {
            passthrough = false
            upstream.close()
        }
        openSpec = null
    }
}
