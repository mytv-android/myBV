package com.github.mytv.bv

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.webkit.WebViewCompat
import androidx.work.Configuration
import coil.Coil
import coil.ImageLoader
import de.schnettler.datastore.manager.DataStoreManager
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.BiliHttpProxyApi
import dev.aaa1115910.biliapi.http.util.AppRequestContext
import dev.aaa1115910.biliapi.http.util.BiliAppConf
import dev.aaa1115910.biliapi.http.util.BiliDns
import dev.aaa1115910.biliapi.http.util.BiliWebConf
import dev.aaa1115910.biliapi.http.util.WebCookieManager
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.BiliApiModule
import dev.aaa1115910.biliapi.repositories.ChannelRepository
import dev.aaa1115910.biliapi.repositories.FingerprintRepository
import com.github.mytv.bv.dao.AppDatabase
import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.migration.LegacyDataMigrator
import com.github.mytv.bv.network.HttpServer
import com.github.mytv.bv.player.PlayerHttpClient
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.util.BiliDeviceInfo
import com.github.mytv.bv.util.BitmapSizeLimitInterceptor
import com.github.mytv.bv.util.BlacklistUtil
import com.github.mytv.bv.util.FirebaseUtil
import com.github.mytv.bv.util.LogCatcherUtil
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.KoinApplication
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Module
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import org.koin.ksp.generated.module
import org.slf4j.impl.HandroidLoggerAdapter
import java.io.File

class BVApp : Application(), Configuration.Provider {
    companion object {
        private const val TAG = "BVApp"

        @SuppressLint("StaticFieldLeak")
        lateinit var context: Context
        lateinit var dataStoreManager: DataStoreManager
        lateinit var koinApplication: KoinApplication
        var instance: BVApp? = null

        fun getAppDatabase(context: Context = this.context) = AppDatabase.getDatabase(context)
    }

    /**
     * WorkManager 的自动初始化已在清单里关掉，改由这里按需提供配置；
     * 首次 `WorkManager.getInstance()` 时用默认配置初始化。
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // 启动阶段一旦出问题，日志里至少要能看到进程走到过这里
        Log.i(TAG, "onCreate")
        // 这里曾经直接结束进程来躲开 WorkManager 在 DE 上下文初始化时的崩溃，但那个自动
        // 初始化早已从清单移除，守卫只剩副作用：进程一死系统立刻重新拉起，用户看到的是
        // 永远停在启动页，日志里连一条异常都没有。现在只记录，不再结束进程。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isDeviceProtectedStorage) {
            Log.w(TAG, "running in device-protected storage context")
        }
        context = this.applicationContext
        // 迁移 Provider 跑在独立进程，只需要读写本应用数据文件，不能执行整套启动流程
        if (isMigrationProcess()) return
        // 必须在 Koin/UserRepository 打开 Room 之前把旧数据库就位
        LegacyDataMigrator.prepareDatabase(this)
        HandroidLoggerAdapter.DEBUG = BuildConfig.DEBUG
        dataStoreManager = DataStoreManager(applicationContext.dataStore)
        // 仅 IPv4 开关要在构建 gRPC 通道 / 预热 HTTP client 之前就位
        BiliAppConf.ipv4Only = Prefs.ipv4Only
        PlayerHttpClient.ipv4Only = Prefs.ipv4Only
        initImageLoader()
        if (Prefs.blacklistUser) {
            R.string.blacklist_user_toast.toast(context)
            return
        }
        koinApplication = startKoin {
            androidLogger(if (BuildConfig.DEBUG) Level.ERROR else Level.NONE)
            androidContext(this@BVApp)
            modules(AppModule().module)
        }
        initFirebase()
        LogCatcherUtil.installLogCatcher()
        initApiConfig()
        initRepository()
        initProxy()
        warmUpApi()
        instance = this
        updateMigration()
        HttpServer.startServer()
        updateBlacklist()
    }

    /** 迁移 Provider 使用 :migration 进程，启动时跳过所有网络/服务初始化。 */
    private fun isMigrationProcess(): Boolean = runCatching {
        File("/proc/self/cmdline").readText().substringBefore('\u0000').endsWith(":migration")
    }.getOrDefault(false)

    /**
     * 全局 Coil ImageLoader：封面等图片到达时 150ms 淡入（内存缓存命中不会重复淡入），
     * 避免图片突兀跳出造成「应用反应慢」的观感。内存 / 磁盘缓存都用 Coil 默认策略。
     * OkHttpClient 走 [BiliDns]，仅 IPv4 开关对图片加载同样生效。
     */
    private fun initImageLoader() {
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .okHttpClient {
                    OkHttpClient.Builder()
                        .dns(BiliDns)
                        .build()
                }
                // 超长图（评论/动态配图）按原图解码会超过部分盒子的显示列表上限，
                // 绘制时抛 "Canvas: trying to draw too large bitmap" 直接崩，统一压到上限内
                .components {
                    add(BitmapSizeLimitInterceptor())
                }
                .crossfade(150)
                .build()
        )
    }

    private fun initFirebase() {
        FirebaseUtil.init(applicationContext)
        when (BuildConfig.BUILD_TYPE) {
            "debug" -> {}
            else -> FirebaseUtil.setCrashlyticsCollectionEnabled(Prefs.enableFirebaseCollection)
        }
    }

    private fun initApiConfig() {
        BiliAppConf.osVersion = Build.VERSION.RELEASE
        BiliAppConf.model = Build.MODEL
        BiliAppConf.brand = Build.BRAND
        BiliAppConf.currentNetwork = runCatching { detectNetworkType() }.getOrDefault(0)
        BiliWebConf.webViewVersion = runCatching {
            WebViewCompat.getCurrentLoadedWebViewPackage()!!.versionName!!
                .substringBefore(".").toInt()
        }.getOrDefault(144)
        initWebCookieManager()
    }

    private fun detectNetworkType(): Int {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return 0
        val network = manager.activeNetwork ?: return 0
        val capabilities = manager.getNetworkCapabilities(network) ?: return 0
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 2
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 1
            else -> 0
        }
    }

    /** 把设置页的推荐/青少年开关同步给请求层。 */
    fun refreshCustomParams() {
        AppRequestContext.teenagersMode = Prefs.teenagersMode
        AppRequestContext.disableRcmd = Prefs.disableRcmd
        AppRequestContext.customParams = buildMap {
            put("disable_rcmd", if (Prefs.disableRcmd) "1" else "0")
            if (Prefs.teenagersMode) {
                put("teenagers_mode", "1")
                put("teenagers_age", Prefs.teenagersAge.toString())
            }
        }
    }

    private fun initWebCookieManager() {
        WebCookieManager.refreshTokenProvider = { Prefs.refreshToken }
        WebCookieManager.midProvider = { Prefs.uid }
        WebCookieManager.cookieGetter = { name ->
            // buvid3 在引入 Web Cookie 之前就由 Prefs 生成并用于请求头，
            // 首次运行时用它兜底，保证与 finger/spi 返回的 buvid4 能配对
            Prefs.getWebCookie(name) ?: if (name == "buvid3") Prefs.buvid3 else null
        }
        WebCookieManager.onCookiesUpdated = { updated ->
            // 账号级 cookie 交给 UserRepository 落盘，写进 webExtraCookies 会在登出后继续被注入
            Prefs.setWebCookies(updated.filterKeys { it !in UserRepository.AUTH_COOKIE_NAMES })
            // 请求头里用的 buvid3 必须与 buvid4 同源
            updated["buvid3"]?.takeIf { it.isNotBlank() }?.let { buvid3 ->
                Prefs.buvid3 = buvid3
                runCatching { koinApplication.koin.get<AuthRepository>().buvid3 = buvid3 }
            }
            val authUpdated = updated.filterKeys { it in UserRepository.AUTH_COOKIE_NAMES }
            if (authUpdated.isNotEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        koinApplication.koin.get<UserRepository>()
                            .applyWebCookieRefresh(authUpdated)
                    }
                }
            }
        }
    }

    fun initRepository() {
        val channelRepository by koinApplication.koin.inject<ChannelRepository>()
        channelRepository.initDefaultChannel(
            Prefs.accessToken,
            Prefs.buvid,
            Prefs.uid.takeIf { it != 0L }
        )

        val authRepository by koinApplication.koin.inject<AuthRepository>()
        authRepository.sessionData = Prefs.sessData.takeIf { it.isNotEmpty() }
        authRepository.biliJct = Prefs.biliJct.takeIf { it.isNotEmpty() }
        authRepository.dedeUserIDCkMd5 = Prefs.uidCkMd5.takeIf { it.isNotEmpty() }
        authRepository.sid = Prefs.sid.takeIf { it.isNotEmpty() }
        authRepository.accessToken = Prefs.accessToken.takeIf { it.isNotEmpty() }
        authRepository.mid = Prefs.uid.takeIf { it != 0L }
        authRepository.buvid3 = Prefs.buvid3
        authRepository.buvid = Prefs.buvid
        authRepository.bindWebCookieManager()

        AppRequestContext.displayId = Prefs.displayId
        AppRequestContext.deviceId = Prefs.deviceId
        AppRequestContext.fpLocal = Prefs.fpLocal
        AppRequestContext.fpRemote = Prefs.fpRemote
        AppRequestContext.guestId = Prefs.guestId
        AppRequestContext.firstLaunchTime = Prefs.firstLaunchTime
        AppRequestContext.onFpRemoteChanged = { Prefs.fpRemote = it }
        AppRequestContext.onGuestIdChanged = { Prefs.guestId = it }
        AppRequestContext.deviceInfoProvider = { BiliDeviceInfo.snapshot() }
        refreshCustomParams()
        // 纯净模式：启动、登录、换号后重新拉当前账号的关注名单（未开启时是空操作）
        koinApplication.koin.get<FollowedUpRepository>().ensureLoaded()
    }

    fun initProxy() {
        if (Prefs.enableProxy) {
            BiliHttpProxyApi.createClient(Prefs.proxyHttpServer)

            val channelRepository by koinApplication.koin.inject<ChannelRepository>()
            runCatching {
                channelRepository.initProxyChannel(
                    Prefs.accessToken,
                    Prefs.buvid,
                    Prefs.proxyGRPCServer,
                    Prefs.uid.takeIf { it != 0L }
                )
            }
        }
    }

    private fun warmUpApi() {
        CoroutineScope(Dispatchers.IO).launch {
            // 各预热互不阻塞，不要排在前面串行等：client 预热里那一次真实请求（暖连接池/DNS/TLS）
            // 可能耗到整个请求超时，若先等它，分区首载就会在 buvid/cookie 还没就绪时打出去。
            // 无网络或接口报错时保持静默，不能影响启动。
            launch { runCatching { BiliHttpApi.warmUpClient() } }
            // cookie 维护涉及多次网络请求，单独并发，避免拖慢后面的预热
            launch { runCatching { WebCookieManager.initialize() } }
            launch {
                runCatching {
                    koinApplication.koin.get<FingerprintRepository>().ensureFingerprint()
                }
            }
            launch {
                runCatching {
                    koinApplication.koin.get<FingerprintRepository>().ensureGuestId()
                }
            }
            launch {
                runCatching {
                    koinApplication.koin.get<UserRepository>().refreshAccessTokenIfNeeded()
                }
            }
            launch {
                // 文档 §7：启动时校验/刷新账号态；未登录也会返回 code=0
                runCatching {
                    BiliHttpApi.getAccountMine(Prefs.accessToken.takeIf { it.isNotBlank() })
                }
            }
            PlayerHttpClient.preheat(this@BVApp)
        }
    }

    private fun updateMigration() {
        val lastVersionCode = Prefs.lastVersionCode
        if (lastVersionCode >= BuildConfig.VERSION_CODE) return
        Log.i("BVApp", "updateMigration from $lastVersionCode")
        if (lastVersionCode < 576) {
            // 从 Prefs 中读取登录数据写入 UserDB
            if (Prefs.isLogin) {
                runBlocking {
                    val existedUser = getAppDatabase().userDao().findUserByUid(Prefs.uid)
                    if (existedUser == null) {
                        val user = UserDB(
                            uid = Prefs.uid,
                            username = "Unknown",
                            avatar = "",
                            auth = AuthData.fromPrefs().toJson()
                        )
                        getAppDatabase().userDao().insert(user)
                    }
                }
            }
        }
        Prefs.lastVersionCode = BuildConfig.VERSION_CODE
    }

    private fun updateBlacklist() {
        CoroutineScope(Dispatchers.IO).launch {
            BlacklistUtil.updateBlacklist(context)
            BlacklistUtil.checkUid(Prefs.uid)
        }
    }
}

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "Settings")

@Module(includes = [BiliApiModule::class])
@ComponentScan
class AppModule
