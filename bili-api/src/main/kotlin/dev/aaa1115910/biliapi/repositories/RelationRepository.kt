package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.koin.core.annotation.Single

/** 我和某个人的关系。 */
data class UserRelation(
    /** 已关注，包括悄悄关注 */
    val followed: Boolean = false,
    /** 悄悄关注：对方和别人都看不到 */
    val whisper: Boolean = false,
    /** 互相关注 */
    val mutual: Boolean = false,
    /** 特别关注 */
    val special: Boolean = false,
    /** 已拉黑 */
    val blocked: Boolean = false,
    /** 所在的分组；不含「特别关注」和「默认分组」 */
    val groupIds: Set<Long> = emptySet(),
)

/** 关注分组。 */
data class FollowGroup(val id: Long, val name: String, val count: Int = 0) {
    /** 「特别关注」：服务器自带，不能改名和删除，用 [RelationRepository.setSpecial] 加人 */
    val isSpecial: Boolean get() = id == SPECIAL_ID

    /** 「默认分组」：没进任何分组的人 */
    val isDefault: Boolean get() = id == DEFAULT_ID

    val isEditable: Boolean get() = !isSpecial && !isDefault

    companion object {
        const val SPECIAL_ID = -10L
        const val DEFAULT_ID = 0L

        /** 分组名最多几个字 */
        const val MAX_NAME_LENGTH = 16
    }
}

/** 关注列表、黑名单、共同关注里的一个人。 */
data class RelationUser(
    val mid: Long,
    val name: String,
    val avatar: String,
    val sign: String,
    /** 认证说明，没认证时为空 */
    val verified: String,
    /** 建立关系的时间（秒），接口没给时为 0 */
    val time: Long,
)

data class RelationUserPage(val users: List<RelationUser>, val total: Int, val hasMore: Boolean)

/**
 * 我和别人的关系：关注、取关、分组、特别关注、悄悄关注、拉黑。
 *
 * 全部要登录。写操作的 [WriteAccount] 是用户按下按钮时的账号，中途换号会取消；
 * 失败抛 `BiliApiException`，不自动重发。改完关注状态后，界面层要调
 * `FollowedUpRepository.onFollowChanged`，纯净模式的名单才会跟着变。
 */
@Single
class RelationRepository(private val session: BiliSessionApi) {

    val isLoggedIn: Boolean get() = session.isLoggedIn

    /** 自己的 mid，没登录时为 0。 */
    val selfMid: Long get() = session.mid

    private val _changes = MutableSharedFlow<Long>(extraBufferCapacity = 64)

    /** 刚改过关系的人（mid）。别的页面显示着同一个人时，据此重新读一次。 */
    val changes: SharedFlow<Long> = _changes.asSharedFlow()

    // ---------- 关系 ----------

    suspend fun getRelation(mid: Long): UserRelation {
        val dto = session.fetch<RelationDto>("/x/relation", mapOf("fid" to mid), login = true)
        return UserRelation(
            followed = dto.attribute in FOLLOWED,
            whisper = dto.attribute == ATTR_WHISPER,
            mutual = dto.attribute == ATTR_MUTUAL,
            special = dto.special == 1,
            blocked = dto.attribute == ATTR_BLOCKED,
            groupIds = dto.tag.orEmpty().filterTo(LinkedHashSet()) {
                it != FollowGroup.SPECIAL_ID && it != FollowGroup.DEFAULT_ID
            },
        )
    }

    suspend fun follow(account: WriteAccount, mid: Long) = modify(account, mid, ACT_FOLLOW)

    suspend fun unfollow(account: WriteAccount, mid: Long) = modify(account, mid, ACT_UNFOLLOW)

    /** 悄悄关注。上游可能不再支持，成功后用 [getRelation] 核对一次再告诉用户结果。 */
    suspend fun setWhisper(account: WriteAccount, mid: Long, whisper: Boolean) =
        modify(account, mid, if (whisper) ACT_WHISPER else ACT_UNWHISPER)

    /** 拉黑会同时取消关注。 */
    suspend fun setBlocked(account: WriteAccount, mid: Long, blocked: Boolean) =
        modify(account, mid, if (blocked) ACT_BLOCK else ACT_UNBLOCK)

    /** 把对方从我的粉丝里移除。 */
    suspend fun removeFan(account: WriteAccount, mid: Long) = modify(account, mid, ACT_REMOVE_FAN)

    /** 特别关注。没关注的人要先 [follow]。 */
    suspend fun setSpecial(account: WriteAccount, mid: Long, special: Boolean) {
        session.postForm(
            if (special) "/x/relation/tag/special/add" else "/x/relation/tag/special/del",
            mapOf("fid" to mid),
            account = account,
            referer = SPACE_REFERER,
        )
        _changes.tryEmit(mid)
    }

    private suspend fun modify(account: WriteAccount, mid: Long, act: Int) {
        session.postForm(
            "/x/relation/modify",
            mapOf(
                "fid" to mid,
                "act" to act,
                "re_src" to 11,
                "gaia_source" to "web_main",
                "spmid" to "333.1387",
            ),
            account = account,
            referer = SPACE_REFERER,
        )
        _changes.tryEmit(mid)
    }

    // ---------- 分组 ----------

    /** 我的全部分组，「特别关注」在最前，「默认分组」在最后。 */
    suspend fun getGroups(): List<FollowGroup> {
        val list = session.fetch<List<GroupDto>>("/x/relation/tags", login = true)
            .map { FollowGroup(it.id, it.name, it.count) }
        return list.sortedBy {
            when {
                it.isSpecial -> 0
                it.isDefault -> 2
                else -> 1
            }
        }
    }

    /**
     * 设置 [mids] 所在的分组，会替换原来的；空集合 = 放回默认分组。
     * 只管自己建的分组，特别关注用 [setSpecial]。
     */
    suspend fun setGroups(account: WriteAccount, mids: Collection<Long>, groupIds: Collection<Long>) {
        val ids = groupIds.filter { it != FollowGroup.SPECIAL_ID && it != FollowGroup.DEFAULT_ID }
        session.postForm(
            "/x/relation/tags/addUsers",
            mapOf(
                "fids" to mids.joinToString(","),
                "tagids" to ids.ifEmpty { listOf(FollowGroup.DEFAULT_ID) }.joinToString(","),
            ),
            account = account,
            referer = SPACE_REFERER,
        )
        mids.forEach(_changes::tryEmit)
    }

    /** 返回新分组的 id。 */
    suspend fun createGroup(account: WriteAccount, name: String): Long {
        val data = session.postForm("/x/relation/tag/create", mapOf("tag" to name), account = account)
        return BiliSessionApi.json.decodeFromJsonElement<CreatedGroupDto>(data).id
    }

    suspend fun renameGroup(account: WriteAccount, groupId: Long, name: String) {
        session.postForm("/x/relation/tag/update", mapOf("tagid" to groupId, "name" to name), account = account)
    }

    /** 删掉分组，里面的人回到默认分组，关注不变。 */
    suspend fun deleteGroup(account: WriteAccount, groupId: Long) {
        session.postForm("/x/relation/tag/del", mapOf("tagid" to groupId), account = account)
    }

    /** 自己建的分组按 [groupIds] 的顺序排。 */
    suspend fun sortGroups(account: WriteAccount, groupIds: List<Long>) {
        session.postForm(
            "/x/relation/tags/update_sort",
            mapOf("tagids" to groupIds.joinToString(",")),
            account = account,
        )
    }

    /** 某个分组里的人。[page] 从 1 开始。 */
    suspend fun getGroupMembers(groupId: Long, page: Int, pageSize: Int = 50): RelationUserPage {
        val data = session.get(
            "/x/relation/tag",
            mapOf("mid" to selfMid, "tagid" to groupId, "pn" to page, "ps" to pageSize),
            login = true,
        )
        // 空分组返回的是 {}
        val users = (data as? JsonArray).orEmpty().mapNotNull { item ->
            runCatching { BiliSessionApi.json.decodeFromJsonElement<UserDto>(item) }.getOrNull()?.toUser()
        }
        return RelationUserPage(users, total = 0, hasMore = users.size >= pageSize)
    }

    // ---------- 名单 ----------

    /** 黑名单。[page] 从 1 开始。 */
    suspend fun getBlacklist(page: Int, pageSize: Int = 50): RelationUserPage =
        userPage("/x/relation/blacks", mapOf("pn" to page, "ps" to pageSize), page, pageSize)

    /** 我和 [mid] 都关注了的人。[page] 从 1 开始。 */
    suspend fun getCommonFollowings(mid: Long, page: Int, pageSize: Int = 50): RelationUserPage =
        userPage("/x/relation/same/followings", mapOf("vmid" to mid, "pn" to page, "ps" to pageSize), page, pageSize)

    /** 在我的关注里按名字找。[page] 从 1 开始。 */
    suspend fun searchFollowings(keyword: String, page: Int, pageSize: Int = 50): RelationUserPage =
        userPage(
            "/x/relation/followings/search",
            mapOf("vmid" to selfMid, "name" to keyword, "pn" to page, "ps" to pageSize),
            page,
            pageSize,
        )

    private suspend fun userPage(path: String, params: Map<String, Any?>, page: Int, pageSize: Int): RelationUserPage {
        val data = session.get(path, params, login = true)
        val dto = if (data is JsonObject) BiliSessionApi.json.decodeFromJsonElement<UserPageDto>(data) else UserPageDto()
        val users = dto.list.orEmpty().map { it.toUser() }
        return RelationUserPage(users, dto.total, hasMore = users.isNotEmpty() && page * pageSize < dto.total)
    }

    private fun UserDto.toUser() = RelationUser(
        mid = mid,
        name = name,
        avatar = face.replaceFirst("http://", "https://"),
        sign = sign.trim(),
        verified = official?.desc.orEmpty(),
        time = time,
    )

    private companion object {
        const val SPACE_REFERER = "https://space.bilibili.com/"

        const val ACT_FOLLOW = 1
        const val ACT_UNFOLLOW = 2
        const val ACT_WHISPER = 3
        const val ACT_UNWHISPER = 4
        const val ACT_BLOCK = 5
        const val ACT_UNBLOCK = 6
        const val ACT_REMOVE_FAN = 7

        const val ATTR_WHISPER = 1
        const val ATTR_FOLLOWED = 2
        const val ATTR_MUTUAL = 6
        const val ATTR_BLOCKED = 128
        val FOLLOWED = setOf(ATTR_WHISPER, ATTR_FOLLOWED, ATTR_MUTUAL)
    }

    @Serializable
    private class RelationDto(
        val attribute: Int = 0,
        val special: Int = 0,
        val tag: List<Long>? = null,
    )

    @Serializable
    private class GroupDto(
        @SerialName("tagid") val id: Long,
        val name: String = "",
        val count: Int = 0,
    )

    @Serializable
    private class CreatedGroupDto(@SerialName("tagid") val id: Long = 0L)

    @Serializable
    private class UserPageDto(val list: List<UserDto>? = null, val total: Int = 0)

    @Serializable
    private class UserDto(
        val mid: Long,
        @SerialName("uname") val name: String = "",
        val face: String = "",
        val sign: String = "",
        @SerialName("mtime") val time: Long = 0L,
        @SerialName("official_verify") val official: OfficialDto? = null,
    )

    @Serializable
    private class OfficialDto(val desc: String = "")
}
