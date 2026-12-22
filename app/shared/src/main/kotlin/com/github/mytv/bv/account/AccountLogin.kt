package com.github.mytv.bv.account

import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.util.BlacklistUtil
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.entity.login.LoginCredentials
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.RequestIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * @param needsAppAuth 没有 App 授权：能看能互动，但用不了依赖 App 通道的功能，可以补一次扫码
 */
data class LoginDone(val uid: Long, val needsAppAuth: Boolean)

/** 各种登录方式共用的部分：以游客身份发登录请求，成功后保存账号 */
@Single
class AccountLogin(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
) {
    private val lock = Mutex()

    /** 添加第二个账号时，登录请求里不能带着当前账号的凭证 */
    suspend fun <T> asGuest(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        authRepository.withIdentity(RequestIdentity.Guest, block)
    }

    /**
     * 保存登录结果。一旦开始就会做完，离开页面也不会只存一半。
     *
     * @param expectedUid 不为 0 时只接受这个账号（补授权），并且不切换当前账号
     */
    suspend fun finish(credentials: LoginCredentials, expectedUid: Long = 0L): LoginDone =
        withContext(NonCancellable + Dispatchers.IO) {
            lock.withLock {
                if (expectedUid > 0L && credentials.uid != expectedUid) {
                    throw IllegalStateException("登录的是另一个账号，没有保存。请用原来的账号再扫一次")
                }
                BlacklistUtil.checkUid(Prefs.uid)
                val auth = keepAppAuth(AuthData.of(credentials))
                if (expectedUid > 0L) userRepository.saveAccount(auth) else userRepository.addUser(auth)
                LoginDone(uid = auth.uid, needsAppAuth = auth.accessToken.isBlank())
            }
        }

    /** 用网页方式重新登录同一个账号时，本机原有的 App 授权还能用，不要冲掉 */
    private suspend fun keepAppAuth(auth: AuthData): AuthData {
        if (auth.accessToken.isNotBlank()) return auth
        val user = userRepository.findUserByUid(auth.uid)?.takeUnless { it.expired } ?: return auth
        val saved = runCatching { AuthData.fromJson(user.auth) }.getOrNull() ?: return auth
        if (saved.accessToken.isBlank()) return auth
        return auth.copy(
            accessToken = saved.accessToken,
            refreshToken = saved.refreshToken,
            tokenExpiredData = saved.tokenExpiredData,
        )
    }
}
