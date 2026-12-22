package com.github.mytv.bv.viewmodel.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.util.AccountRolePrefs
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.IncognitoMode
import com.github.mytv.bv.util.RoleTarget
import dev.aaa1115910.biliapi.repositories.AccountRole
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel

/** @param incognito 无痕模式开着，推荐一定用游客 */
data class AccountRolesState(
    val targets: Map<AccountRole, RoleTarget> = emptyMap(),
    val accounts: List<UserDB> = emptyList(),
    val incognito: Boolean = false,
)

/** 「分开用」：观看记录、首页推荐、播放视频各用哪个账号 */
@KoinViewModel
class AccountRolesViewModel(userRepository: UserRepository) : ViewModel() {
    /** null 表示还没读出来 */
    val state: StateFlow<AccountRolesState?> = combine(
        AccountRolePrefs.flow,
        userRepository.accounts,
        Incognito.flow,
    ) { targets, accounts, incognito ->
        AccountRolesState(targets, accounts, incognito != IncognitoMode.Off)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun assign(role: AccountRole, target: RoleTarget) {
        AppScope.launch { AccountRolePrefs.set(role, target) }
    }
}
