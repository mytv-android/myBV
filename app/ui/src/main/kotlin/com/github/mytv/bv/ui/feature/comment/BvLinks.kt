package com.github.mytv.bv.ui.feature.comment

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.MainActivity
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.component.LocalVideoCardActions
import com.github.mytv.bv.ui.designsystem.component.VideoCardActions
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.SearchRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.VideoRoute
import dev.aaa1115910.biliapi.util.toAv

/**
 * 评论、消息里点链接时用的导航。拿得到 NavController 的页面提供一下；
 * 没提供时走应用内深链，效果一样，只是当前页已经是视频详情时会原地换视频、返回不到上一个。
 */
val LocalLinkNavigator = staticCompositionLocalOf<NavController?> { null }

/** 打开 B 站链接：能在 App 里看的就在 App 里打开，其余的触屏交给浏览器，电视显示二维码。 */
class BvLinkOpener internal constructor(
    private val context: Context,
    private val nav: NavController?,
    private val cards: VideoCardActions?,
    private val isTv: Boolean,
) {
    internal var qrLink by mutableStateOf<String?>(null)

    fun openUser(mid: Long) {
        if (mid > 0L) cards?.openUp(mid)
    }

    fun openVideo(aid: Long) {
        if (nav != null) nav.navigate(VideoRoute(aid)) else deepLink("video/$aid")
    }

    fun search(word: String) {
        if (nav != null) nav.navigate(SearchRoute(word)) else deepLink("search?q=${Uri.encode(word)}")
    }

    fun open(link: String) {
        val url = if (link.startsWith("//")) "https:$link" else link
        if (openInApp(url)) return
        if (isTv) {
            qrLink = url
            return
        }
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, url, Toast.LENGTH_LONG).show() }
    }

    private fun openInApp(url: String): Boolean {
        fun long(regex: Regex) = regex.find(url)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0L }

        bvRegex.find(url)?.let { match ->
            val aid = runCatching { match.groupValues[1].toAv() }.getOrNull()
            if (aid != null && aid > 0L) {
                openVideo(aid)
                return true
            }
        }
        long(avRegex)?.let {
            openVideo(it)
            return true
        }
        val epId = long(epRegex)?.toInt()
        val seasonId = long(seasonRegex)?.toInt()
        if (epId != null || seasonId != null) {
            if (nav != null) nav.navigate(SeasonRoute(seasonId = seasonId, epId = epId))
            else deepLink("season?seasonId=${seasonId ?: 0}&epId=${epId ?: 0}")
            return true
        }
        long(spaceRegex)?.let {
            openUser(it)
            return cards != null
        }
        // 下面几种没有对应的深链，拿不到导航就交给浏览器
        if (nav == null) return false
        dynamicRegex.find(url)?.let {
            nav.navigate(DynamicDetailRoute(it.groupValues[1]))
            return true
        }
        long(liveRegex)?.let {
            nav.navigate(LivePlayerRoute(it.toInt()))
            return true
        }
        return false
    }

    private fun deepLink(path: String) {
        val uri = Uri.parse("bugvideo://$path").buildUpon()
            // data 保持唯一，连续点同一条也会再处理一次
            .apply { if ('?' in path) appendQueryParameter("_c", System.nanoTime().toString()) }
            .build()
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<MainActivity>()
            .firstOrNull()
        val intent = Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { (activity ?: context).startActivity(intent) }
            .onFailure { Toast.makeText(context, uri.toString(), Toast.LENGTH_LONG).show() }
    }

    private companion object {
        val bvRegex = Regex("""(BV1[0-9A-Za-z]{9})""")
        val avRegex = Regex("""(?:/video/|/av|\bav|bilibili://(?:video|story)/)(?:av)?(\d+)""", RegexOption.IGNORE_CASE)
        val epRegex = Regex("""(?:/ep|epid=|ep_id=|/episode/)(\d+)""")
        val seasonRegex = Regex("""(?:/ss|season_id=|bangumi/season/)(\d+)""")
        val spaceRegex = Regex("""(?:space\.bilibili\.com/|bilibili://space/|bilibili://author/)(\d+)""")
        val dynamicRegex =
            Regex("""(?:t\.bilibili\.com/|/opus/|bilibili://opus/detail/|bilibili://following/detail/)(\d+)""")
        val liveRegex = Regex("""(?:live\.bilibili\.com/|bilibili://live/)(?:h5/)?(\d+)""")
    }
}

@Composable
fun rememberBvLinkOpener(): BvLinkOpener {
    val context = LocalContext.current
    val nav = LocalLinkNavigator.current
    val cards = LocalVideoCardActions.current
    val isTv = LocalDeviceProfile.current.isTv
    val opener = remember(context, nav, cards, isTv) { BvLinkOpener(context, nav, cards, isTv) }
    opener.qrLink?.let { link ->
        BvQrLinkDialog(
            title = stringResource(R.string.comment_link_qr),
            link = link,
            onDismiss = { opener.qrLink = null },
        )
    }
    return opener
}
