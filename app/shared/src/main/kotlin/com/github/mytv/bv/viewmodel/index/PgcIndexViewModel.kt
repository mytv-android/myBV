package com.github.mytv.bv.viewmodel.index

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.pgc.PgcItem
import dev.aaa1115910.biliapi.entity.pgc.PgcType
import dev.aaa1115910.biliapi.entity.pgc.index.Area
import dev.aaa1115910.biliapi.entity.pgc.index.Copyright
import dev.aaa1115910.biliapi.entity.pgc.index.IndexOrder
import dev.aaa1115910.biliapi.entity.pgc.index.IndexOrderType
import dev.aaa1115910.biliapi.entity.pgc.index.IsFinish
import dev.aaa1115910.biliapi.entity.pgc.index.PgcIndexData
import dev.aaa1115910.biliapi.entity.pgc.index.Producer
import dev.aaa1115910.biliapi.entity.pgc.index.ReleaseDate
import dev.aaa1115910.biliapi.entity.pgc.index.SeasonMonth
import dev.aaa1115910.biliapi.entity.pgc.index.SeasonStatus
import dev.aaa1115910.biliapi.entity.pgc.index.SeasonVersion
import dev.aaa1115910.biliapi.entity.pgc.index.SpokenLanguage
import dev.aaa1115910.biliapi.entity.pgc.index.Style
import dev.aaa1115910.biliapi.entity.pgc.index.Year
import dev.aaa1115910.biliapi.repositories.PgcRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.util.addAllWithMainContext
import com.github.mytv.bv.util.fError
import com.github.mytv.bv.util.getDisplayName
import com.github.mytv.bv.util.readableMessage
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

@KoinViewModel
class PgcIndexViewModel(
    private val pgcRepository: PgcRepository,
) : ViewModel() {
    companion object {
        private val logger = KotlinLogging.logger { }
    }

    val indexResultItems = mutableStateListOf<PgcItem>()

    /** 作品更新到哪了，海报角标用 */
    fun latestOf(seasonId: Int): String? = pgcRepository.latestOf(seasonId)

    private var updating = false
    private var nextPage = PgcIndexData.PgcIndexPage()
    val noMore get() = nextPage.hasNext.not()

    var pgcType by mutableStateOf(PgcType.Anime)

    var indexOrder by mutableStateOf(IndexOrder.FollowCount)
    var indexOrderType by mutableStateOf(IndexOrderType.Desc)
    var seasonVersion by mutableStateOf(SeasonVersion.All)
    var spokenLanguage by mutableStateOf(SpokenLanguage.All)
    var area by mutableStateOf(Area.All)
    var isFinish by mutableStateOf(IsFinish.All)
    var copyright by mutableStateOf(Copyright.All)
    var seasonStatus by mutableStateOf(SeasonStatus.All)
    var seasonMonth by mutableStateOf(SeasonMonth.All)
    var producer by mutableStateOf(Producer.All)
    var year by mutableStateOf(Year.All)
    var releaseDate by mutableStateOf(ReleaseDate.All)
    var style by mutableStateOf(Style.All)

    /**
     * 切换分类时把筛选项全部归位，只改排序方式。
     *
     * 各类型的可选项不一样（[SeasonVersion]、[SpokenLanguage]、[Area] 等的 getList 对非番剧类型
     * 返回空列表，界面上那一行根本不显示），但请求参数是按类型分支发的：
     * 不重置就会变成「界面显示全部、请求里带着上一个分类的旧值」，结果是静默的空列表。
     * 例如番剧下的「热血」风格 id 电影不认，番剧下的「付费」状态在电影下也照样发出去。
     */
    fun changePgcType(pgcType: PgcType) {
        this.pgcType = pgcType
        indexOrder = IndexOrder.getList(pgcType).first()
        indexOrderType = IndexOrderType.Desc
        seasonVersion = SeasonVersion.All
        spokenLanguage = SpokenLanguage.All
        area = Area.All
        isFinish = IsFinish.All
        copyright = Copyright.All
        seasonStatus = SeasonStatus.All
        seasonMonth = SeasonMonth.All
        producer = Producer.All
        year = Year.All
        releaseDate = ReleaseDate.All
        style = Style.All
    }

    suspend fun loadMore() {
        if (!updating) loadData()
    }

    private suspend fun loadData() {
        updating = true
        if (!nextPage.hasNext) {
            updating = false
            return
        }
        runCatching {
            val result = pgcRepository.getPgcIndex(
                pgcType = pgcType,
                indexOrder = indexOrder,
                indexOrderType = indexOrderType,
                seasonVersion = seasonVersion,
                spokenLanguage = spokenLanguage,
                area = area,
                isFinish = isFinish,
                copyright = copyright,
                seasonStatus = seasonStatus,
                seasonMonth = seasonMonth,
                producer = producer,
                year = year,
                releaseDate = releaseDate,
                style = style,
                page = nextPage
            )
            indexResultItems.addAllWithMainContext(result.list)
            nextPage = result.nextPage
            logger.info { "load more $pgcType list success, size: ${result.list.size}" }
        }.onFailure {
            logger.fError { "Load $pgcType index list failed: ${it.stackTraceToString()}" }
            withContext(Dispatchers.Main) {
                "加载${pgcType.getDisplayName(BVApp.context)}索引失败：${it.readableMessage()}".toast(BVApp.context)
            }
        }
        updating = false
    }

    fun clearData() {
        indexResultItems.clear()
        nextPage = PgcIndexData.PgcIndexPage()
        updating = false
    }
}