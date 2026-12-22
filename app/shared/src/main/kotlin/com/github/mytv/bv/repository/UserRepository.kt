package com.github.mytv.bv.repository

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dao.AppDatabase
import com.github.mytv.bv.dataStore
import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.security.CredentialCipher
import com.github.mytv.bv.util.AccountRolePrefs
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.PrefKeys
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.entity.user.MyInfoData
import dev.aaa1115910.biliapi.http.util.WebCookieManager
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.LoginRepository
import dev.aaa1115910.biliapi.repositories.RequestIdentity
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.annotation.Single
import java.util.Date

/** 保存的登录信息读不出来，要重新登录 */
class AccountUnreadableException : Exception("这个账号的登录信息已失效，请重新登录")

@Single
class UserRepository(
    private val authRepository: AuthRepository,
    private val loginRepository: LoginRepository,
    private val db: AppDatabase = BVApp.getAppDatabase()
) {
    companion object {
        private val logger = KotlinLogging.logger { }

        /** cookie 续期下发的账号级 cookie，只走 [applyWebCookieRefresh]，不写入 webExtraCookies */
        val AUTH_COOKIE_NAMES =
            setOf("SESSDATA", "bili_jct", "refresh_token", "DedeUserID__ckMd5", "sid")

        /** 由会话 csrf + cookie 签发的账号级 Web 票据，换号后必须作废 */
        private val SESSION_WEB_COOKIE_NAMES = setOf("bili_ticket", "bili_ticket_expires")

        /** 还没拿到头像时的占位图 */
        private const val DEFAULT_AVATAR =
            "https://i0.hdslb.com/bfs/article/b6b843d84b84a3ba5526b09ebf538cd4b4c8c3f3.jpg"

        /** [UserDB.vip] 的取值：过期的大会员算 0 */
        fun vipOf(info: MyInfoData): Int = if (info.vip.status == 1) info.vip.type else 0
    }

    /** 换号、续期、退出都会改当前凭证，不能交错 */
    private val authLock = Mutex()

    var isLogin by mutableStateOf(Prefs.isLogin)
    var uid by mutableLongStateOf(Prefs.uid)
    var uidCkMd5 by mutableStateOf(Prefs.uidCkMd5)
    var sid by mutableStateOf(Prefs.sid)
    var sessData by mutableStateOf(Prefs.sessData)
    var biliJct by mutableStateOf(Prefs.biliJct)
    var expiredDate by mutableStateOf(Prefs.tokenExpiredData)

    var accessToken by mutableStateOf(Prefs.accessToken)
    var refreshToken by mutableStateOf(Prefs.refreshToken)

    var username by mutableStateOf("")
    var avatar by mutableStateOf("")

    /** 本机保存的全部账号 */
    val accounts: Flow<List<UserDB>> = db.userDao().observeAll()

    /** 旧版数据迁移完成后重新读取登录态，避免用户重启应用。 */
    fun reloadAuthFromPrefs() = reloadFromPrefs()

    private fun reloadFromPrefs() {
        logger.info { "Reload auth data from prefs" }

        uid = Prefs.uid
        uidCkMd5 = Prefs.uidCkMd5
        sid = Prefs.sid
        sessData = Prefs.sessData
        biliJct = Prefs.biliJct
        isLogin = Prefs.isLogin
        expiredDate = Prefs.tokenExpiredData
        accessToken = Prefs.accessToken
        refreshToken = Prefs.refreshToken
    }

    private fun saveToPrefs() {
        logger.info { "Save auth data to prefs" }

        Prefs.uid = uid
        Prefs.uidCkMd5 = uidCkMd5
        Prefs.sid = sid
        Prefs.sessData = sessData
        Prefs.biliJct = biliJct
        Prefs.isLogin = isLogin
        Prefs.tokenExpiredData = expiredDate
        Prefs.accessToken = accessToken
        Prefs.refreshToken = refreshToken

        updateAuthRepository()
    }

    private fun currentAuth() = AuthData(
        uid = uid,
        uidCkMd5 = uidCkMd5,
        sid = sid,
        biliJct = biliJct,
        sessData = sessData,
        tokenExpiredData = expiredDate.time,
        accessToken = accessToken,
        refreshToken = refreshToken,
    )

    /** 文档 §6.4：access_key 临近过期时用 refresh_token 续期。 */
    suspend fun refreshAccessTokenIfNeeded() {
        val access = accessToken
        val refresh = refreshToken
        val owner = uid
        if (access.isBlank() || refresh.isBlank()) return
        // 提前一天续期，避免播放中途掉登录态
        if (expiredDate.time - System.currentTimeMillis() > 24 * 60 * 60 * 1000L) return
        val tokens = runCatching {
            loginRepository.refreshAccessToken(access, refresh)
        }.getOrNull() ?: return
        authLock.withLock {
            if (uid == owner) {
                accessToken = tokens.accessKey
                refreshToken = tokens.refreshToken
                tokens.expiresAt?.let { expiredDate = Date(it) }
                saveToPrefs()
                rememberAuth(owner, currentAuth())
            } else {
                // 等结果的时候换了账号，新令牌只记到原来那个账号上
                val saved = authOf(owner) ?: return
                rememberAuth(
                    owner,
                    saved.copy(
                        accessToken = tokens.accessKey,
                        refreshToken = tokens.refreshToken,
                        tokenExpiredData = tokens.expiresAt ?: saved.tokenExpiredData,
                    ),
                )
            }
        }
        logger.info { "Refresh access token success" }
    }

    /** 账号记录里也存一份最新的，否则换走再换回来用的是续期前的旧凭证 */
    private suspend fun rememberAuth(owner: Long, auth: AuthData) {
        if (owner > 0L) db.userDao().updateAuth(owner, auth.toJson())
    }

    private suspend fun authOf(uid: Long): AuthData? = db.userDao().findUserByUid(uid)
        ?.let { user -> runCatching { AuthData.fromJson(user.auth) }.getOrNull() }

    /**
     * 登录失效时由各页面调用：退回未登录状态。
     *
     * 账号记录、用户锁和缓存的视频都留着，重新登录同一个账号后接着用。
     */
    suspend fun logout() {
        val owner = uid
        if (owner > 0L) db.userDao().updateExpired(owner, true)
        authLock.withLock { if (uid == owner) clearAuth() }
    }

    /**
     * 退出并从本机移除账号。移除的是当前账号时，由调用方决定接下来换到哪个账号。
     *
     * @param signOut 同时让服务端的登录失效；失败会抛出，此时本机什么都没改
     */
    suspend fun removeAccount(user: UserDB, signOut: Boolean) {
        if (signOut) {
            val auth = if (user.uid == uid) currentAuth() else authOf(user.uid)
            // 已经失效或读不出来的登录不用再退
            if (auth != null && auth.sessData.isNotBlank() && !user.expired) {
                authRepository.withIdentity(RequestIdentity.Guest) {
                    loginRepository.signOut(auth.toCredentials())
                }
            }
        }
        db.userDao().deleteByUid(user.uid)
        AccountRolePrefs.replaceWithGuest(user.uid)
        authLock.withLock { if (uid == user.uid) clearAuth() }
        logger.info { "Account removed, server sign out: $signOut" }
    }

    private fun clearAuth() {
        logger.info { "Clear auth data in UserRepository" }
        uid = 0
        uidCkMd5 = ""
        sid = ""
        sessData = ""
        biliJct = ""
        isLogin = false
        expiredDate = Date(0)
        accessToken = ""
        refreshToken = ""
        username = ""
        avatar = ""
        saveToPrefs()
        invalidateSession()
    }

    private fun updateAuthRepository() {
        authRepository.sessionData = sessData
        authRepository.biliJct = biliJct
        authRepository.dedeUserIDCkMd5 = uidCkMd5
        authRepository.sid = sid
        authRepository.accessToken = accessToken
        authRepository.mid = uid
        authRepository.buvid3 = Prefs.buvid3
    }

    /**
     * 换到本机保存的另一个账号
     *
     * @throws AccountUnreadableException 登录信息读不出来，需要重新登录
     */
    suspend fun setUser(user: UserDB) {
        val auth = authOf(user.uid)
            ?: runCatching { AuthData.fromJson(user.auth) }.getOrNull()
            ?: throw AccountUnreadableException()
        makeCurrent(auth)
        updateAvatar()
    }

    /** 登录成功后保存账号并换过去；账号已经在本机时只更新登录状态，用户锁不变 */
    suspend fun addUser(authData: AuthData) {
        saveAccount(authData)
        if (uid != authData.uid) makeCurrent(authData)
        updateAvatar()
    }

    /** 只保存账号，不切换。备份恢复、给非当前账号补授权时用 */
    suspend fun saveAccount(authData: AuthData, username: String = "", avatar: String = "") {
        val dao = db.userDao()
        if (dao.findUserByUid(authData.uid) != null) {
            dao.updateAuth(authData.uid, authData.toJson())
            dao.updateExpired(authData.uid, false)
        } else {
            dao.insert(
                UserDB(
                    uid = authData.uid,
                    username = username.ifBlank { "User ${authData.uid}" },
                    avatar = avatar.ifBlank { DEFAULT_AVATAR },
                    auth = authData.toJson(),
                )
            )
        }
        // 当前账号的登录状态更新了，内存和偏好里的也要跟上
        if (authData.uid == uid) makeCurrent(authData)
    }

    /** 把当前账号换成 [auth]，不更新账号记录，也不等头像刷新 */
    suspend fun makeCurrent(auth: AuthData) {
        authLock.withLock {
            val switched = uid != auth.uid
            uid = auth.uid
            uidCkMd5 = auth.uidCkMd5
            sid = auth.sid
            sessData = auth.sessData
            biliJct = auth.biliJct
            isLogin = true
            expiredDate = Date(auth.tokenExpiredData)
            accessToken = auth.accessToken
            refreshToken = auth.refreshToken
            if (switched) {
                username = ""
                avatar = ""
            }
            saveToPrefs()
            invalidateSession()
        }
        reloadAvatar()
        BVApp.instance?.initRepository()
        BVApp.instance?.initProxy()
        AppScope.launch(Dispatchers.IO) {
            runCatching { WebCookieManager.ensureBiliTicket() }
                .onFailure { logger.warn { "Re-issue bili_ticket failed: ${it.javaClass.simpleName}" } }
        }
    }

    /**
     * 登录（换号）后作废上一个会话的安全凭据：风控验证下发的 gaia_vtoken，
     * 以及用旧会话 csrf + cookie 签出的 bili_ticket。二者都跟着账号走，
     * 换号后继续带上去只会被 B 站按风控拒绝。
     */
    private fun invalidateSession() {
        authRepository.gaiaVtoken = null
        Prefs.removeWebCookies(SESSION_WEB_COOKIE_NAMES)
        WebCookieManager.invalidateBiliTicket()
    }

    suspend fun updateAvatar() {
        val owner = uid
        if (db.userDao().findUserByUid(owner) == null) return
        runCatching {
            val info = BiliHttpApi.getUserSelfInfo(sessData = sessData).getResponseData()
            logger.fInfo { "Updating user name and avatar" }
            applyProfile(owner, info)
        }.onFailure {
            logger.info { "Update user name and avatar failed: ${it.javaClass.simpleName}" }
        }
    }

    /** 用服务端返回的资料更新账号记录；请求期间换了账号时只更新记录，不动界面上的名字 */
    suspend fun applyProfile(owner: Long, info: MyInfoData) {
        if (info.mid != owner) return
        db.userDao().updateProfile(owner, info.name, info.face, vipOf(info))
        db.userDao().updateExpired(owner, false)
        if (uid == owner) {
            username = info.name
            avatar = info.face
        }
    }

    suspend fun reloadAvatar() {
        val user = db.userDao().findUserByUid(uid)
        user?.let {
            username = it.username
            avatar = it.avatar
        }
    }

    suspend fun findUserByUid(uid: Long): UserDB? {
        return db.userDao().findUserByUid(uid)
    }

    suspend fun allUsers(): List<UserDB> = db.userDao().getAll()

    /** @param lock 已经处理成 [com.github.mytv.bv.security.LockHasher] 的格式，空串表示去掉用户锁 */
    suspend fun setLock(uid: Long, lock: String) = db.userDao().updateLock(uid, lock)

    /** 只有锁还是 [oldLock] 时才换成 [newLock] */
    suspend fun replaceLock(uid: Long, oldLock: String, newLock: String) =
        db.userDao().replaceLock(uid, oldLock, newLock)

    /**
     * 应用 Web Cookie 每日续期的结果（SESSDATA/bili_jct/refresh_token 等）。
     */
    suspend fun applyWebCookieRefresh(updated: Map<String, String>) {
        if (updated.keys.none { it in AUTH_COOKIE_NAMES }) return
        authLock.withLock {
            if (!isLogin) return
            // 续期是换号之前发起的：这些 cookie 属于上一个账号，不能记到现在这个头上
            val owner = updated["DedeUserID__ckMd5"].orEmpty()
            if (owner.isNotBlank() && uidCkMd5.isNotBlank() && owner != uidCkMd5) return
            updated["SESSDATA"]?.takeIf { it.isNotBlank() }?.let { sessData = it }
            updated["bili_jct"]?.takeIf { it.isNotBlank() }?.let { biliJct = it }
            updated["refresh_token"]?.takeIf { it.isNotBlank() }?.let { refreshToken = it }
            updated["DedeUserID__ckMd5"]?.takeIf { it.isNotBlank() }?.let { uidCkMd5 = it }
            updated["sid"]?.takeIf { it.isNotBlank() }?.let { sid = it }
            saveToPrefs()
            rememberAuth(uid, currentAuth())
        }
    }

    /**
     * 把已经存下的明文凭证换成密文。Keystore 还不可信时什么都不做。
     */
    suspend fun sealStoredCredentials() {
        if (!CredentialCipher.trusted) return
        val dao = db.userDao()
        dao.getAll().forEach { user ->
            if (user.auth.isBlank() || CredentialCipher.isSealed(user.auth)) return@forEach
            val sealed = CredentialCipher.seal(user.auth)
            // 期间可能刚好续期过，只替换还没变的那一份
            authLock.withLock {
                if (dao.findUserByUid(user.uid)?.auth == user.auth) dao.updateAuth(user.uid, sealed)
            }
        }
        // 偏好里的字段由 Prefs 在写入时加密，还是明文的话原样再写一遍就行
        authLock.withLock {
            val stored = BVApp.context.dataStore.data.first()[PrefKeys.prefSessDataKey].orEmpty()
            if (isLogin && stored.isNotBlank() && !CredentialCipher.isSealed(stored)) saveToPrefs()
        }
    }
}
