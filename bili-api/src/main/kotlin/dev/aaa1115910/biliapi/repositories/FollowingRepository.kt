package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import org.koin.core.annotation.Single

/** 关注列表怎么排。 */
enum class FollowingOrder(val value: String) {
    /** 最近关注的在前 */
    Recent(""),

    /** 最常看的在前 */
    Frequent("attention"),
}

/** 我关注的所有人、我的粉丝。按分组看、搜索、改关系都在 [RelationRepository]。 */
@Single
class FollowingRepository(private val session: BiliSessionApi) {

    /** [page] 从 1 开始。 */
    suspend fun getFollowings(order: FollowingOrder, page: Int, pageSize: Int = 50): RelationUserPage = users(
        "/x/relation/followings",
        mapOf(
            "vmid" to session.mid,
            "order" to "desc",
            "order_type" to order.value,
            "pn" to page,
            "ps" to pageSize,
        ),
        page,
        pageSize,
    )

    /** 我的粉丝，最近关注我的在前。[page] 从 1 开始。 */
    suspend fun getFans(page: Int, pageSize: Int = 50): RelationUserPage = users(
        "/x/relation/fans",
        mapOf("vmid" to session.mid, "order" to "desc", "pn" to page, "ps" to pageSize),
        page,
        pageSize,
    )

    private suspend fun users(path: String, params: Map<String, Any?>, page: Int, pageSize: Int): RelationUserPage {
        val data = session.get(path, params, login = true, referer = "https://space.bilibili.com/").asObject()
            ?: throw BiliApiException(0, "服务器没有返回内容，请重试", BiliErrorKind.Server)
        val total = data.int("total")
        val users = data.items("list").map { user ->
            RelationUser(
                mid = user.long("mid"),
                name = user.text("uname"),
                avatar = imageUrl(user.text("face")),
                sign = user.text("sign").trim(),
                verified = user.child("official_verify")?.text("desc").orEmpty(),
                time = user.long("mtime"),
            )
        }
        return RelationUserPage(users, total, hasMore = users.isNotEmpty() && page * pageSize < total)
    }
}
