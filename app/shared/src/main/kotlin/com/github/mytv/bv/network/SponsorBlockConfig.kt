package com.github.mytv.bv.network

/**
 * 空降助手功能可用性。
 *
 * 上游 BilibiliSponsorBlock 已于 2026-12-04 停止服务，当前强制禁用，
 * 避免继续发起无效请求或让用户误以为跳过功能仍可用。
 */
object SponsorBlockConfig {
    val AVAILABLE: Boolean
        get() = false
}
