package com.github.mytv.bv.entity

/** 刷刷「播完后」：循环本条（原来的行为）或自动下一条 */
enum class ShortsAfterEnd { Loop, Next }

/**
 * 刷刷弹幕显示区域（只管刷刷，主播放器的区域设置不受影响）。
 * 未在刷刷内单独设置时，优先继承全局弹幕显示区域；全局也未设置时再按设备兜底。
 */
enum class ShortsDanmakuArea(
    /** 占弹幕可用区域高度的比例 */
    val fraction: Float,
) {
    /** 少：约 5 行，只在画面上沿 */
    Few(0.25f),

    /** 半屏 */
    Half(0.5f),

    /** 全屏 */
    Full(1f);

    companion object {
        /** 把全局弹幕显示区域（0..1）映射到最接近的刷刷档位；未显式设置全局区域时沿用设备默认。 */
        fun fromGlobalArea(globalArea: Float?, fallback: ShortsDanmakuArea): ShortsDanmakuArea {
            val area = globalArea?.takeIf { it.isFinite() && it >= 0f } ?: return fallback
            return when {
                area <= 0.375f -> Few
                area <= 0.75f -> Half
                else -> Full
            }
        }
    }
}
