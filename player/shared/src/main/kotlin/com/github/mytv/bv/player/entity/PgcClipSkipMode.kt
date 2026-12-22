package com.github.mytv.bv.player.entity

/** 播到番剧、影视的片头片尾时怎么办 */
enum class PgcClipSkipMode {
    /** 每段只跳一次，自己拖回去就照常播 */
    Once,

    /** 每次播到都跳 */
    Always,

    /** 给一个跳过按钮，按了才跳 */
    Manual,

    /** 只提示正在播片头片尾 */
    Notice,

    Off,
}

/** 正在播片头或片尾。[canSkip] 时按一下就跳过去 */
data class PgcClipTip(val isIntro: Boolean, val canSkip: Boolean)
