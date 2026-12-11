package dev.aaa1115910.biliapi.entity.video

/**
 * 播放器在线观看人数（`bilibili.app.playeronline.v1.PlayerOnline`）。
 *
 * @param text 「N人正在看」的现成文案，接口没给时为空
 * @param secNext 服务端要求的下一次轮询间隔（秒），0 表示没给
 * @param bottomShow 是否应在播放器底部展示
 */
data class PlayerOnlineInfo(
    val text: String,
    val secNext: Int,
    val bottomShow: Boolean,
)
