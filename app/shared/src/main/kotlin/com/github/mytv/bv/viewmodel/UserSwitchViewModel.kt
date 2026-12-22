package com.github.mytv.bv.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.repository.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

@KoinViewModel
class UserSwitchViewModel(
    private val userRepository: UserRepository
) : ViewModel() {
    var loading by mutableStateOf(true)
    var currentUser by mutableStateOf(NoUser)
    val userDbList = mutableStateListOf<UserDB>()

    fun updateData() {
        viewModelScope.launch {
            updateUserDbList()
            loading = false
        }
    }

    /** 当前账号排在最前，其余按添加顺序 */
    suspend fun updateUserDbList() {
        val users = withContext(Dispatchers.IO) { userRepository.allUsers() }
        withContext(Dispatchers.Main) {
            val uid = userRepository.uid
            userDbList.clear()
            userDbList.addAll(users.sortedBy { it.uid != uid })
            currentUser = userDbList.find { it.uid == uid } ?: NoUser
        }
    }

    suspend fun switchUser(user: UserDB) {
        withContext(Dispatchers.IO) { userRepository.setUser(user) }
        updateUserDbList()
    }

    /**
     * 移除账号。移除的是当前账号时换到下一个能直接用的账号：上了锁或登录已失效的不算，
     * 一个都没有就回到未登录。
     *
     * @param signOut 同时退出服务端登录；失败会抛出，此时账号还在本机
     */
    suspend fun removeUser(user: UserDB, signOut: Boolean) {
        withContext(Dispatchers.IO) {
            val wasCurrent = user.uid == userRepository.uid
            userRepository.removeAccount(user, signOut)
            if (wasCurrent) {
                val next = userRepository.allUsers()
                    .firstOrNull { it.lock.isBlank() && !it.expired }
                next?.let { runCatching { userRepository.setUser(it) } }
            }
        }
        updateUserDbList()
    }

    private companion object {
        val NoUser = UserDB(-1, -1, "", "", "")
    }
}
