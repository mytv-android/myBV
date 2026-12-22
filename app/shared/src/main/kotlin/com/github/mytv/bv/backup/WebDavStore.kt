package com.github.mytv.bv.backup

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dataStore
import com.github.mytv.bv.security.CredentialCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** @param folder 备份放在哪个文件夹，可以有多级 */
data class WebDavConfig(
    val url: String,
    val user: String,
    val password: String,
    val folder: String = DEFAULT_FOLDER,
) {
    val isHttps: Boolean get() = baseUrl()?.isHttps == true

    fun folderSegments(): List<String> = folder.split('/', '\\')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "." && it != ".." }

    /** 地址里带的账号密码和参数都去掉；写错时为 null */
    fun baseUrl(): HttpUrl? = url.trim().toHttpUrlOrNull()?.newBuilder()
        ?.username("")
        ?.password("")
        ?.query(null)
        ?.fragment(null)
        ?.build()

    /** 备份文件夹的地址，末尾带斜杠。原地址末尾有没有斜杠都行：OkHttp 会接在空的那一段上 */
    fun folderUrl(): HttpUrl? {
        val builder = baseUrl()?.newBuilder() ?: return null
        folderSegments().forEach { builder.addPathSegment(it) }
        return builder.addPathSegment("").build()
    }

    /** 密码不进日志 */
    override fun toString(): String = "WebDavConfig"

    companion object {
        const val DEFAULT_FOLDER = "myBV"
    }
}

/** WebDAV 的地址和密码，密码加密保存 */
object WebDavStore {
    private val urlKey = stringPreferencesKey("webdav_url")
    private val userKey = stringPreferencesKey("webdav_user")
    private val passwordKey = stringPreferencesKey("webdav_password")
    private val folderKey = stringPreferencesKey("webdav_folder")

    private val store get() = BVApp.context.dataStore

    /** 没填过时为 null */
    val flow: Flow<WebDavConfig?> = store.data.map { prefs ->
        prefs[urlKey]?.takeIf { it.isNotBlank() }?.let { url ->
            WebDavConfig(
                url = url,
                user = prefs[userKey].orEmpty(),
                password = CredentialCipher.open(prefs[passwordKey].orEmpty()),
                folder = prefs[folderKey] ?: WebDavConfig.DEFAULT_FOLDER,
            )
        }
    }.flowOn(Dispatchers.Default)

    suspend fun config(): WebDavConfig? = flow.first()

    suspend fun save(config: WebDavConfig) {
        val password = CredentialCipher.seal(config.password)
        store.edit {
            it[urlKey] = config.url.trim()
            it[userKey] = config.user.trim()
            it[passwordKey] = password
            it[folderKey] = config.folderSegments().joinToString("/")
        }
    }

    suspend fun clear() {
        store.edit {
            it.remove(urlKey)
            it.remove(userKey)
            it.remove(passwordKey)
            it.remove(folderKey)
        }
    }

    /** Keystore 可信以后，把之前按明文存的密码换成密文 */
    suspend fun sealStored() {
        if (!CredentialCipher.trusted) return
        store.edit {
            val saved = it[passwordKey].orEmpty()
            if (saved.isNotEmpty() && !CredentialCipher.isSealed(saved)) {
                it[passwordKey] = CredentialCipher.seal(saved)
            }
        }
    }
}
