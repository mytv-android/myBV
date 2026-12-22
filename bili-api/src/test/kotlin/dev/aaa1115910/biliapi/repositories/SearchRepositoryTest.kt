package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.http.BiliSessionApi
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Paths
import java.util.Properties
import java.util.UUID

class SearchRepositoryTest {
    companion object {
        private val localProperties = Properties().apply {
            val path = Paths.get("../local.properties").toAbsolutePath().toString()
            load(File(path).bufferedReader())
        }
        val SESSDATA: String =
            runCatching { localProperties.getProperty("test.sessdata") }.getOrNull() ?: ""
        val BILI_JCT: String =
            runCatching { localProperties.getProperty("test.bili_jct") }.getOrNull() ?: ""
        val UID: Long =
            runCatching { localProperties.getProperty("test.uid") }.getOrNull()?.toLongOrNull() ?: 2
        val ACCESS_TOKEN: String =
            runCatching { localProperties.getProperty("test.access_token") }.getOrNull() ?: ""
        val BUVID: String =
            runCatching { localProperties.getProperty("test.buvid") }.getOrNull() ?: ""
    }

    private val authRepository = AuthRepository()
    private val channelRepository = ChannelRepository()
    private val searchRepository = SearchRepository(authRepository, channelRepository, BiliSessionApi(authRepository))

    init {
        channelRepository.initDefaultChannel(
            FavoriteRepositoryTest.ACCESS_TOKEN,
            FavoriteRepositoryTest.BUVID
        )

        authRepository.sessionData = FavoriteRepositoryTest.SESSDATA
        authRepository.accessToken = FavoriteRepositoryTest.ACCESS_TOKEN
        authRepository.biliJct = FavoriteRepositoryTest.BILI_JCT
        authRepository.buvid3 = "${UUID.randomUUID()}${(0..9).random()}infoc"
    }

    @Test
    fun `get search hot words with web api`() = runBlocking {
        val result = searchRepository.getSearchHotwords(
            limit = 50,
            preferApiType = ApiType.Web
        )
        println(result)
    }

    @Test
    fun `get search hot words with app api`() = runBlocking {
        val result = searchRepository.getSearchHotwords(
            limit = 50,
            preferApiType = ApiType.App
        )
        println(result)
    }

    @Test
    fun `get search suggest with web api`() = runBlocking {
        val result = searchRepository.getSearchSuggest(
            keyword = "00",
            preferApiType = ApiType.Web
        )
        println(result)
    }

    @Test
    fun `get search suggest with app api`() = runBlocking {
        val result = searchRepository.getSearchSuggest(
            keyword = "00",
            preferApiType = ApiType.App
        )
        println(result)
    }

    @Test
    fun `search type test`() = runBlocking {
        val reply = searchRepository.search(
            SearchQuery("fate", SearchType.Video, videoSort = SearchVideoSort.MostComment),
            preferApiType = ApiType.App
        )
        println(reply)
    }

    @Test
    fun `search every type with web api`() = runBlocking {
        SearchType.entries.forEach { type ->
            val page = searchRepository.search(SearchQuery("fate", type))
            println("$type: ${page.total} ${page.items.firstOrNull()}")
        }
    }

    @Test
    fun `search overview`() = runBlocking {
        println(searchRepository.getOverview("fate").counts)
    }
}
