package dev.aaa1115910.bilisubtitle

import dev.aaa1115910.bilisubtitle.entity.BiliSubtitle
import dev.aaa1115910.bilisubtitle.entity.BiliSubtitleItem
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object SubtitleEncoder {
    fun encodeToBcc(subtitles: List<SubtitleItem>): String {
        val bccSubtitles = mutableListOf<BiliSubtitleItem>()
        subtitles.forEach {
            bccSubtitles.add(
                BiliSubtitleItem(
                    from = it.from.getBccTime(),
                    to = it.to.getBccTime(),
                    location = 2,
                    content = it.content
                )
            )
        }
        val bccSubtitle = BiliSubtitle(
            fontSize = 0.4f,
            fontColor = "#FFFFFF",
            backgroundAlpha = 0.5f,
            backgroundColor = "#9C27B0",
            stroke = "none",
            body = bccSubtitles
        )
        return Json.encodeToString(bccSubtitle)
    }

    fun encodeToSrt(subtitles: List<SubtitleItem>): String = buildString {
        subtitles.forEachIndexed { index, item ->
            append(index + 1).append('\n')
            append(item.from.getSrtTime()).append(" --> ").append(item.to.getSrtTime()).append('\n')
            // 空行是 SRT 的分段符，内容里的空行要去掉
            item.content.lines().filter { it.isNotBlank() }.forEach { append(it).append('\n') }
            append('\n')
        }
    }
}
