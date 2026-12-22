package com.github.mytv.bv.entity

import android.net.Uri

sealed class BvScheme(open val host: String) {
    companion object {
        private const val SCHEME = "bugvideo"
    }

    open fun buildUri(): String {
        return "bv://${host}"
    }

    /**
     * 把账号带到另一台设备的二维码。
     *
     * 现在生成的是 `bugvideo://qrtoken?d=…`，内容见 [AccountTransferCode]；
     * 旧版本生成的 `uid / username / avatar / auth` 四个参数仍然能读。
     *
     * @param expiresAt 失效的毫秒时间戳；旧格式没有，为 0
     */
    data class QrToken(
        val username: String,
        val auth: AuthData,
        val expiresAt: Long = 0L,
    ) : BvScheme(HOST) {
        /** 两台设备的时间可能差一点，过了失效时间再宽限两分钟 */
        fun isExpired(now: Long = System.currentTimeMillis()): Boolean =
            expiresAt > 0L && now > expiresAt + CLOCK_TOLERANCE_MS

        override fun buildUri(): String =
            "$SCHEME://$host?$PARAM_DATA=${AccountTransferCode.encode(username, auth, expiresAt)}"

        companion object {
            const val HOST = "qrtoken"
            private const val PARAM_DATA = "d"
            private const val CLOCK_TOLERANCE_MS = 2 * 60 * 1000L

            /** 不是账号二维码或内容不完整时返回 null */
            fun fromUri(uri: Uri): QrToken? = runCatching {
                if (uri.scheme != SCHEME || uri.host != HOST) return null
                uri.getQueryParameter(PARAM_DATA)?.let { return AccountTransferCode.decode(it) }
                val uid = uri.getQueryParameter("uid")?.toLongOrNull() ?: return null
                val username = uri.getQueryParameter("username") ?: return null
                val auth = AuthData.fromJson(uri.getQueryParameter("auth") ?: return null)
                if (auth.uid != uid) return null
                QrToken(username, auth)
            }.getOrNull()
        }
    }

    data class Video(val aid: Long) : BvScheme(HOST) {
        companion object {
            const val HOST = "video"
        }

        override fun buildUri(): String {
            return Uri.Builder()
                .scheme(SCHEME)
                .authority(host)
                .appendPath(aid.toString())
                .build()
                .toString()
        }
    }

    data object Recommend : BvScheme("recommend") {
        override fun buildUri(): String {
            return Uri.Builder().scheme(SCHEME).authority(host).build().toString()
        }
    }

    data object ToView : BvScheme("toview") {
        override fun buildUri(): String {
            return Uri.Builder().scheme(SCHEME).authority(host).build().toString()
        }
    }

    /** 桌面小组件用的深链入口，参数由 [Uri] 的 query 携带。 */
    data object Shorts : BvScheme("shorts")
    data object Dynamic : BvScheme("dynamic")
    data object Search : BvScheme("search")
    data object Login : BvScheme("login")
    data object Timeline : BvScheme("timeline")
    data object Player : BvScheme("player")
    data object Season : BvScheme("season")
}

