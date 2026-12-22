package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.grpc.utils.GrpcCredentials
import dev.aaa1115910.biliapi.grpc.utils.generateChannel
import dev.aaa1115910.biliapi.http.util.AppRequestContext
import io.grpc.ManagedChannel
import org.koin.core.annotation.Single

@Single
class ChannelRepository {
    // grpc.biliapi.net
    var defaultChannel: ManagedChannel? = null

    // custom proxy server
    var proxyChannel: ManagedChannel? = null

    fun initDefaultChannel(accessKey: String, buvid: String, mid: Long? = null) {
        defaultChannel?.shutdownNow()
        defaultChannel = generateChannel(
            accessKey = accessKey,
            buvid = buvid,
            mid = mid,
            credentialsProvider = dynamicCredentials(accessKey, buvid, mid),
        )
    }

    fun initProxyChannel(accessKey: String, buvid: String, proxyServer: String, mid: Long? = null) {
        proxyChannel?.shutdownNow()
        val proxyServerSpilt = proxyServer.split(":")
        val endPoint = proxyServerSpilt.first()
        val port = proxyServerSpilt.getOrNull(1)?.toInt()
        proxyChannel = if (port != null) {
            generateChannel(
                accessKey = accessKey,
                buvid = buvid,
                mid = mid,
                endPoint = endPoint,
                port = port,
                enableTransportSecurity = port == 443,
                credentialsProvider = dynamicCredentials(accessKey, buvid, mid),
            )
        } else {
            generateChannel(
                accessKey = accessKey,
                buvid = buvid,
                mid = mid,
                endPoint = endPoint,
                credentialsProvider = dynamicCredentials(accessKey, buvid, mid),
            )
        }
        //proxyChannel = generateChannel(accessKey, buvid, "192.168.2.125", 8080, false)
    }

    /** AppRequestContext 已绑定时以其中的实时值为准，null 表示尚未绑定、回落到建连时的入参。 */
    private fun dynamicCredentials(
        initialAccessKey: String,
        initialBuvid: String,
        initialMid: Long?,
    ): () -> GrpcCredentials = {
        val providedAccessKey = AppRequestContext.accessKeyProvider()
        val providedBuvid = AppRequestContext.buvidProvider()
        val providedMid = AppRequestContext.midProvider()
        GrpcCredentials(
            accessKey = if (providedAccessKey == null) initialAccessKey else providedAccessKey,
            buvid = if (providedBuvid == null) initialBuvid else providedBuvid,
            mid = if (providedMid == null) initialMid else providedMid,
        )
    }
}
