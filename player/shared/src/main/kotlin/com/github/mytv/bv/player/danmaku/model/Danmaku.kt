package com.github.mytv.bv.player.danmaku.model

data class Danmaku(
    val dmid: Long,
    val positionMs: Int,
    val text: String,
    val type: Int,
    var convertedType: Int = 0,
    val textSize: Int,
    val color: Int,
    val level: Int = 0,
    /** 发送者 mid 的 CRC32 十六进制（小写） */
    val midHash: String = "",
    /** 自己发的：不过滤、不合并，画一个框 */
    val isSelf: Boolean = false,
) : Comparable<Danmaku> {
    override fun compareTo(other: Danmaku): Int = positionMs.compareTo(other.positionMs)

    val mode: Int
        get() = if (this.convertedType != 0) this.convertedType else this.type

    companion object {
        const val MODE_SCROLL = 1
        const val MODE_BOTTOM = 4
        const val MODE_TOP = 5

        /** 高级（定位）弹幕 */
        const val MODE_ADVANCED = 7
    }
}
