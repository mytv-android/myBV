package com.github.mytv.bv.util

import androidx.datastore.preferences.core.longPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import dev.aaa1115910.biliapi.repositories.AccountRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** 某个用途用谁的身份 */
sealed interface RoleTarget {
    /** 跟随当前账号 */
    data object Follow : RoleTarget

    data object Guest : RoleTarget

    data class Account(val uid: Long) : RoleTarget
}

/** 「分开用」：观看记录、推荐、播放各自指定的账号 */
object AccountRolePrefs {
    private const val FOLLOW = -1L
    private const val GUEST = 0L

    private val requests = AccountRole.entries.associateWith { role ->
        PreferenceRequest(
            longPreferencesKey(
                when (role) {
                    AccountRole.Record -> "account_role_record"
                    AccountRole.Recommend -> "account_role_recommend"
                    AccountRole.Play -> "account_role_play"
                }
            ),
            FOLLOW,
        )
    }

    private fun flowOf(role: AccountRole): Flow<RoleTarget> =
        BVApp.dataStoreManager.getPreferenceFlow(requests.getValue(role))
            .distinctUntilChanged()
            .map { value ->
                when {
                    value > GUEST -> RoleTarget.Account(value)
                    value == GUEST -> RoleTarget.Guest
                    else -> RoleTarget.Follow
                }
            }

    val flow: Flow<Map<AccountRole, RoleTarget>> =
        combine(AccountRole.entries.map { flowOf(it) }) { targets ->
            AccountRole.entries.zip(targets.toList()).toMap()
        }

    suspend fun target(role: AccountRole): RoleTarget = flowOf(role).first()

    suspend fun set(role: AccountRole, target: RoleTarget) {
        val value = when (target) {
            RoleTarget.Follow -> FOLLOW
            RoleTarget.Guest -> GUEST
            is RoleTarget.Account -> target.uid
        }
        BVApp.dataStoreManager.editPreference(requests.getValue(role).key, value)
    }

    /** 账号从本机移除后，指定给它的用途改成游客，不能悄悄换成别的账号 */
    suspend fun replaceWithGuest(uid: Long) {
        AccountRole.entries
            .filter { target(it) == RoleTarget.Account(uid) }
            .forEach { set(it, RoleTarget.Guest) }
    }
}
