package com.github.mytv.bv.account

import com.github.mytv.bv.BVApp
import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.util.AccountRolePrefs
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.IncognitoMode
import com.github.mytv.bv.util.RoleTarget
import dev.aaa1115910.biliapi.repositories.AccountRole
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.RequestIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * 把「分开用」的设置接到请求层：心跳、推荐、取播放地址在发请求前都会问这里用谁的身份。
 */
@Single(createdAtStart = true)
class AccountRoles(private val authRepository: AuthRepository) {
    private val userDao get() = BVApp.getAppDatabase().userDao()

    init {
        authRepository.roleIdentity = ::identityFor
    }

    /** @return 指定的身份；null 表示跟随当前账号 */
    private suspend fun identityFor(role: AccountRole): RequestIdentity? {
        // 无痕时推荐一律用游客身份，看不出是谁在看
        if (role == AccountRole.Recommend && Incognito.flow.first() != IncognitoMode.Off) {
            return RequestIdentity.Guest
        }
        return when (val target = AccountRolePrefs.target(role)) {
            RoleTarget.Follow -> null
            RoleTarget.Guest -> RequestIdentity.Guest
            is RoleTarget.Account ->
                if (target.uid == authRepository.mid) null
                // 账号已经不能用了也不能退回当前账号：记录会记到不该记的人头上
                else identityOf(target.uid) ?: RequestIdentity.Guest
        }
    }

    private suspend fun identityOf(uid: Long): RequestIdentity? = withContext(Dispatchers.IO) {
        val user = userDao.findUserByUid(uid)?.takeUnless { it.expired } ?: return@withContext null
        runCatching { AuthData.fromJson(user.auth).toIdentity() }.getOrNull()
    }
}
