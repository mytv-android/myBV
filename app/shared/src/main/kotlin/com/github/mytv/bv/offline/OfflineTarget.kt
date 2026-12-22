package com.github.mytv.bv.offline

import com.github.mytv.bv.entity.proxy.ProxyArea

/**
 * 从哪个视频打开的选集弹层。
 *
 * @param cid 正在看的那一 P / 那一集，默认勾上；0 = 不知道，取第一个
 * @param epid 剧集才有；普通视频传 0
 * @param seasonId 剧集的 season_id。普通视频的合集不用传，会自己查
 */
data class OfflineTarget(
    val aid: Long,
    val cid: Long,
    val epid: Int = 0,
    val seasonId: Int = 0,
    val title: String = "",
    val cover: String = "",
    val author: String = "",
    val proxyArea: ProxyArea = ProxyArea.MainLand,
) {
    val isPgc: Boolean get() = epid != 0 || seasonId != 0
}
