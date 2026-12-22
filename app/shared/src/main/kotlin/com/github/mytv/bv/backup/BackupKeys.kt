package com.github.mytv.bv.backup

/**
 * 哪些偏好算「设置」，能放进备份。
 *
 * 用排除法：以后新加的设置会自动进备份。凭证类的键除了逐个列出，还按名字里的字眼再挡一遍，
 * 免得以后加了新的却忘了登记。
 */
object BackupKeys {
    /** 登录状态和贡献身份 */
    private val account = setOf(
        "il", "uid", "sid", "sd", "bj", "ucm", "ted", "access_token", "refresh_token",
        "web_extra_cookies", "sponsor_block_user_id",
    )

    /** 这台设备请求时用的身份，搬到别的设备上会撞号 */
    private val requestIdentity = setOf(
        "random_buvid", "random_buvid3", "fp_local", "fp_remote", "guest_id", "display_id",
        "device_id", "first_launch_time", "blacklist_user", "last_version_code",
    )

    /** 纯净模式跟着守护账号和密码走，单独恢复会绕过它，也可能把人锁在外面 */
    private val pureMode = setOf(
        "pure_mode", "pure_mode_guard_uid", "pure_mode_guard_lock",
        "pure_followed_mids", "pure_followed_mids_uid",
    )

    /** 缓存、草稿、只提示一次的标记 */
    private val transient = setOf(
        "tv_channels_state", "bv_content_seed", "showed_rcpd", "shorts_tv_hint_shown",
        "shorts_swipe_hint_shown", "dynamic_drafts", "backup_last_at", "backup_last_place",
    )

    /** 只对这一台设备有意义：解码器补丁、存储位置、更新通道 */
    private val thisDevice = setOf(
        "surface_recreate_compat", "offline_volume", "player_subtitle_folder", "alpha",
    )

    /** 电视和手机的取值不通用，只在同类设备之间恢复 */
    private val sameKind = setOf("density", "bv_layout_mode")

    private val secretWords = listOf("token", "password", "secret", "cookie", "auth", "credential")

    private const val WEB_DAV_PREFIX = "webdav_"
    private const val ROLE_PREFIX = "account_role_"
    private const val HARNESS_PREFIX = "myharness_"

    /** 每行一条，合并时按行去重 */
    private const val LINE = '\n'
    private const val COMMA = ','

    /** 屏蔽规则里存成一串文本的，合并时要按条目来；值是分隔符 */
    private val ruleLists = mapOf(
        "comment_filter_words" to LINE,
        "comment_filter_users" to COMMA,
        "dynamic_mute_words" to LINE,
        "dynamic_mute_users" to LINE,
    )
    private val ruleSwitches = setOf("comment_filter_goods", "dynamic_mute_goods")

    /** 弹幕规则有自己的格式，走 DanmakuRuleStore 导入导出 */
    private const val DANMAKU_RULES = "danmaku_rules"

    fun isRule(name: String): Boolean = name in ruleLists || name in ruleSwitches

    /** 这条屏蔽偏好该是什么类型，对不上的不能写进去 */
    fun ruleType(name: String): String? = when (name) {
        in ruleLists -> BackupValue.STRING
        in ruleSwitches -> BackupValue.BOOLEAN
        else -> null
    }

    fun isSetting(name: String): Boolean = name !in account &&
        name !in requestIdentity &&
        name !in pureMode &&
        name !in transient &&
        name !in thisDevice &&
        name != DANMAKU_RULES &&
        !isRule(name) &&
        !name.startsWith(WEB_DAV_PREFIX) &&
        !name.startsWith(ROLE_PREFIX) &&
        !name.startsWith(HARNESS_PREFIX) &&
        secretWords.none { name.contains(it, ignoreCase = true) }

    /** 「重置设置」清掉的键：比能备份的多出只属于这台设备的那几项 */
    fun isResettable(name: String): Boolean = isSetting(name) || name in thisDevice

    /** 「清空本机数据」留下的键：请求身份换掉会被当成新设备 */
    fun survivesClear(name: String): Boolean = name in requestIdentity

    fun fitsDevice(name: String, sameKindOfDevice: Boolean): Boolean =
        sameKindOfDevice || name !in sameKind

    /** 把备份里的屏蔽规则并进现在的，返回合并后的值；开关只要有一边开着就算开 */
    fun mergeRule(name: String, current: String?, backup: String): String {
        val separator = ruleLists[name]
            ?: return (current == "true" || backup == "true").toString()
        return entries(current.orEmpty(), separator)
            .plus(entries(backup, separator))
            .distinctBy { idOf(name, it) }
            .joinToString(separator.toString())
    }

    /** 合并后会多出几条 */
    fun addedRules(name: String, current: String?, backup: String): Int {
        val separator = ruleLists[name]
            ?: return if (current != "true" && backup == "true") 1 else 0
        val known = entries(current.orEmpty(), separator).mapTo(HashSet()) { idOf(name, it) }
        return entries(backup, separator).count { known.add(idOf(name, it)) }
    }

    private fun entries(text: String, separator: Char): List<String> =
        text.split(separator).map { it.trim() }.filter { it.isNotEmpty() }

    /** 动态屏蔽的人是「编号 名字」，名字会变，只比编号 */
    private fun idOf(name: String, entry: String): String =
        if (name == "dynamic_mute_users") entry.substringBefore(' ') else entry
}
