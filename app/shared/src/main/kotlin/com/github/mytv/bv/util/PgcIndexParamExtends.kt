package com.github.mytv.bv.util

import android.content.Context
import dev.aaa1115910.biliapi.entity.pgc.index.Area
import dev.aaa1115910.biliapi.entity.pgc.index.Copyright
import dev.aaa1115910.biliapi.entity.pgc.index.IndexOrder
import dev.aaa1115910.biliapi.entity.pgc.index.IndexOrderType
import dev.aaa1115910.biliapi.entity.pgc.index.IsFinish
import dev.aaa1115910.biliapi.entity.pgc.index.PgcIndexParam
import dev.aaa1115910.biliapi.entity.pgc.index.Producer
import dev.aaa1115910.biliapi.entity.pgc.index.ReleaseDate
import dev.aaa1115910.biliapi.entity.pgc.index.SeasonMonth
import dev.aaa1115910.biliapi.entity.pgc.index.SeasonStatus
import dev.aaa1115910.biliapi.entity.pgc.index.SeasonVersion
import dev.aaa1115910.biliapi.entity.pgc.index.SpokenLanguage
import dev.aaa1115910.biliapi.entity.pgc.index.Style
import dev.aaa1115910.biliapi.entity.pgc.index.Year
import com.github.mytv.bv.R

fun PgcIndexParam.getDisplayName(context: Context) = when (this) {
    is IndexOrder ->
        fromStringArray(context, R.array.pgc_index_filter_order_name, ordinal)

    is IndexOrderType ->
        fromStringArray(context, R.array.pgc_index_filter_order_type_name, ordinal)

    is SeasonVersion ->
        fromStringArray(context, R.array.pgc_index_filter_season_version_name, ordinal)

    is SpokenLanguage ->
        fromStringArray(context, R.array.pgc_index_filter_spoken_language_name, ordinal)

    is Area ->
        fromStringArray(context, R.array.pgc_index_filter_area_name, ordinal)

    is IsFinish ->
        fromStringArray(context, R.array.pgc_index_filter_is_finish_name, ordinal)

    is Copyright ->
        fromStringArray(context, R.array.pgc_index_filter_copyright_name, ordinal)

    is SeasonStatus ->
        fromStringArray(context, R.array.pgc_index_filter_season_status_name, ordinal)

    is SeasonMonth ->
        fromStringArray(context, R.array.pgc_index_filter_season_month_name, ordinal)

    is Producer ->
        fromStringArray(context, R.array.pgc_index_filter_producer_name, ordinal)

    is Year ->
        fromStringArray(context, R.array.pgc_index_filter_year_name, ordinal)

    is ReleaseDate ->
        fromStringArray(context, R.array.pgc_index_filter_release_date_name, ordinal)

    is Style ->
        fromStringArray(context, R.array.pgc_index_filter_style_name, ordinal)

    else -> ""
}

/**
 * 取枚举在 [arrayId] 指向的数组里对应的中文名。数组下标就是枚举 ordinal，所以数组必须和枚举等长：
 * 少一项会让后面的项全部错位（曾经 year / release_date 各少 2 项，缺 2026、2025），
 * 多一项则最后几项永远取不到。
 *
 * 这里不抛异常，越界时返回空字符串：那一项会渲染成一个看得见、点得动、没字的 chip，
 * 比其他行还是能用要强（直接崩的话整个筛选对话框都打不开）。
 */
private fun fromStringArray(
    context: Context,
    arrayId: Int,
    index: Int
): String = context.resources.getStringArray(arrayId).getOrElse(index) { "" }
