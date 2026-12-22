package com.github.mytv.bv.repository

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.repositories.VideoPlayRepository
import java.util.zip.CRC32

/**
 * 按 cid 拉弹幕并转换成弹幕引擎的模型，按时间排好序。播放器和刷刷共用一份（做法同 [PlayUrlResolver]）。
 *
 * App 模式走 gRPC 分段弹幕（6 分钟一段），Web 模式走 XML；回退由仓库内部处理。
 */
suspend fun VideoPlayRepository.loadEngineDanmakus(aid: Long, cid: Long): List<Danmaku> {
    val myHash = Prefs.uid.takeIf { it > 0L }?.let(::danmakuUserHash)
    return getDanmakuData(aid = aid, cid = cid, preferApiType = Prefs.apiType).mapNotNull {
        val hash = it.midHash.lowercase().trimStart('0')
        Danmaku(
            dmid = it.dmid,
            positionMs = (it.time * 1000).toInt(),
            text = it.text,
            // 4 = 底部固定，5 = 顶部固定，7 = 高级定位；8 和 9 是代码弹幕，不执行也不显示
            type = when (it.type) {
                4 -> Danmaku.MODE_BOTTOM
                5 -> Danmaku.MODE_TOP
                7 -> Danmaku.MODE_ADVANCED
                8, 9 -> return@mapNotNull null
                else -> Danmaku.MODE_SCROLL
            },
            textSize = it.size,
            color = Color(it.color).toArgb(),
            level = it.level,
            midHash = hash,
            isSelf = hash.isNotEmpty() && hash == myHash,
        )
    }.sorted()
}

/** 弹幕数据里不给发送者的 UID，只有它的 CRC32（小写十六进制，不补零）。 */
fun danmakuUserHash(mid: Long): String {
    val crc = CRC32()
    crc.update(mid.toString().toByteArray())
    return crc.value.toString(16)
}
