package com.github.mytv.bv.network

/**
 * 空降助手功能可用性。
 *
 * 「小电视空降助手」（bsb.prts.cc 及其镜像）负责读取与提交；原
 * BilibiliSponsorBlock 仅保留为只读兜底，避免新主站不可用时连历史数据也读不到。
 */
object SponsorBlockConfig {
    val AVAILABLE: Boolean = true
    val SUBMISSION_AVAILABLE: Boolean = true
}
