package dev.aaa1115910.bilisubtitle.entity

data class SubtitleItem(
    val from: Timestamp,
    val to: Timestamp,
    val content: String,
    /** 文件自带的样式，目前只有 ASS 有；null 表示按播放器里的字幕样式显示 */
    val style: SubtitleItemStyle? = null,
) {
    fun isShowing(time: Long) = from.totalMills <= time && to.totalMills >= time
}

/**
 * ASS 的样式。尺寸和位置都换算成相对画布（PlayResX / PlayResY）的比例，和实际画面大小无关。
 *
 * @param alignment 1..9，按小键盘的位置：1 左下、2 中下、5 正中、8 中上
 * @param posX `\pos` 指定的锚点，0..1；没有指定时为 null，按 [alignment] 和边距摆放
 */
data class SubtitleItemStyle(
    val fontSize: Float? = null,
    /** ARGB */
    val color: Int? = null,
    val outlineColor: Int? = null,
    val outlineWidth: Float = 0f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val alignment: Int = 2,
    val marginLeft: Float = 0f,
    val marginRight: Float = 0f,
    val marginVertical: Float = 0f,
    val posX: Float? = null,
    val posY: Float? = null,
)
