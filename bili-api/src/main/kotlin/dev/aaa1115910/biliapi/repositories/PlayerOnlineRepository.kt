package dev.aaa1115910.biliapi.repositories

import bilibili.app.playeronline.v1.PlayerOnlineGrpcKt
import bilibili.app.playeronline.v1.playerOnlineReq
import dev.aaa1115910.biliapi.entity.video.PlayerOnlineInfo
import org.koin.core.annotation.Single

@Single
class PlayerOnlineRepository(
    private val channelRepository: ChannelRepository
) {
    private val stub
        get() = runCatching {
            PlayerOnlineGrpcKt.PlayerOnlineCoroutineStub(channelRepository.defaultChannel!!)
        }.getOrNull()

    /** 拉一次「N人正在看」；接口不可用时返回 null。 */
    suspend fun getPlayerOnline(
        aid: Long,
        cid: Long,
        playOpen: Boolean = true
    ): PlayerOnlineInfo? = runCatching {
        val reply = stub?.playerOnline(
            playerOnlineReq {
                this.aid = aid
                this.cid = cid
                this.playOpen = playOpen
            }
        ) ?: throw IllegalStateException("Player online stub is not initialized")
        PlayerOnlineInfo(
            text = reply.totalText.ifBlank { reply.totalNumberText },
            secNext = reply.secNext.toInt(),
            bottomShow = reply.bottomShow,
        )
    }.onFailure {
        println("Get player online failed: $it")
    }.getOrNull()
}
