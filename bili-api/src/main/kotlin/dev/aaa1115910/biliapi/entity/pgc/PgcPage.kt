package dev.aaa1115910.biliapi.entity.pgc

import dev.aaa1115910.biliapi.entity.CarouselData

/**
 * 一次拉掉的分类页数据：轮播图 + 页面板块。
 *
 * 两者都在 `https://www.bilibili.com/<分类>` 的 ssr html 里，一起返回少一次请求。
 */
data class PgcPage(
    val carousel: CarouselData,
    val modules: List<PgcPageModule>,
)
