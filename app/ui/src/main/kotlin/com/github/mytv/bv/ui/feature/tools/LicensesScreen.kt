package com.github.mytv.bv.ui.feature.tools

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LicensesRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 源代码地址，AGPL-3.0 第 13 条要求向使用者提供。 */
const val SOURCE_CODE_URL = "https://github.com/mytv-android/myBV"

internal enum class LicenseGroup(@param:StringRes val title: Int) {
    Self(R.string.licenses_group_self),
    Reference(R.string.licenses_group_reference),
    Component(R.string.licenses_group_component),
}

/** 一条声明。[text] 是随 App 打包的许可证全文，没网也能看。 */
internal data class LicenseEntry(
    val name: String,
    val license: String,
    val copyright: String,
    val url: String,
    @param:RawRes val text: Int?,
    val group: LicenseGroup,
)

private fun component(name: String, license: String, copyright: String, url: String, text: Int?) =
    LicenseEntry(name, license, copyright, url, text, LicenseGroup.Component)

private const val APACHE = "Apache-2.0"
private const val MIT = "MIT"

internal val LicenseEntries: List<LicenseEntry> = listOf(
    LicenseEntry("myBV", "AGPL-3.0", "Copyright (c) 2026 myBV 贡献者", SOURCE_CODE_URL, R.raw.license_agpl3, LicenseGroup.Self),

    LicenseEntry("aaa1115910/bv", MIT, "Copyright (c) 2022 aaa1115910", "https://github.com/aaa1115910/bv", R.raw.license_bv, LicenseGroup.Reference),
    LicenseEntry("Frost819/newBV", MIT, "Copyright (c) 2022 aaa1115910\nCopyright (c) 2026 Frost819", "https://github.com/Frost819/newBV", R.raw.license_newbv, LicenseGroup.Reference),
    LicenseEntry("fantasytyx/bv", MIT, "Copyright (c) 2022 aaa1115910", "https://github.com/fantasytyx/bv", R.raw.license_bv, LicenseGroup.Reference),
    LicenseEntry("liuliuya2333/LiLite", "PolyForm Noncommercial 1.0.0", "Copyright (c) 2026 liuliuya", "https://github.com/liuliuya2333/LiLite", R.raw.license_lilite, LicenseGroup.Reference),

    component("AndroidX、Jetpack Compose、Media3", APACHE, "The Android Open Source Project", "https://github.com/androidx/androidx", R.raw.license_apache2),
    component("Accompanist", APACHE, "Google LLC", "https://github.com/google/accompanist", R.raw.license_apache2),
    component("AndroidSVG", APACHE, "Paul LeBeau, Cave Rock Software Ltd.", "https://github.com/BigBadaboom/androidsvg", R.raw.license_apache2),
    component("Brotli dec", MIT, "The Brotli Authors", "https://github.com/google/brotli", R.raw.license_mit),
    component("Coil", APACHE, "Coil Contributors", "https://github.com/coil-kt/coil", R.raw.license_apache2),
    component("compose-remember-preference", APACHE, "burnoo", "https://github.com/burnoo/compose-remember-preference", R.raw.license_apache2),
    component("FFmpeg（只含音频解码器）", "LGPL-2.1-or-later", "FFmpeg developers", "https://ffmpeg.org", R.raw.license_lgpl21),
    component("Firebase Crashlytics", APACHE, "Google LLC", "https://github.com/firebase/firebase-android-sdk", R.raw.license_apache2),
    component("gRPC、gRPC Kotlin", APACHE, "The gRPC Authors", "https://github.com/grpc/grpc-java", R.raw.license_apache2),
    component("jsoup", MIT, "Copyright (c) 2009 - 2025 Jonathan Hedley", "https://jsoup.org", R.raw.license_mit),
    component("Koin", APACHE, "Kotzilla / InsertKoin", "https://github.com/InsertKoinIO/koin", R.raw.license_apache2),
    component("Kotlin、Coroutines、Serialization", APACHE, "JetBrains s.r.o.", "https://github.com/JetBrains/kotlin", R.raw.license_apache2),
    component("kotlin-logging", APACHE, "Ohad Shai", "https://github.com/oshai/kotlin-logging", R.raw.license_apache2),
    component("Ktor", APACHE, "JetBrains s.r.o.", "https://github.com/ktorio/ktor", R.raw.license_apache2),
    component("ktor-jsoup", MIT, "Thomas Fowler", "https://github.com/T-Fowl/ktor-jsoup", R.raw.license_mit),
    component("Lottie", APACHE, "Airbnb, Inc.", "https://github.com/airbnb/lottie-android", R.raw.license_apache2),
    component("Material Components、Material Symbols", APACHE, "Google LLC", "https://github.com/material-components/material-components-android", R.raw.license_apache2),
    component("MaterialKolor", MIT, "Jordon de Hoog", "https://github.com/jordond/MaterialKolor", R.raw.license_mit),
    component("OkHttp", APACHE, "Square, Inc.", "https://github.com/square/okhttp", R.raw.license_apache2),
    component("Protocol Buffers", "BSD-3-Clause", "Copyright 2008 Google Inc.", "https://github.com/protocolbuffers/protobuf", R.raw.license_protobuf),
    component("qrcode-kotlin", MIT, "Rafael Lins", "https://github.com/g0dkar/qrcode-kotlin", R.raw.license_mit),
    component("scale（图片查看器）", APACHE, "jvziyaoyao", "https://github.com/jvziyaoyao/scale", R.raw.license_apache2),
    component("SLF4J、slf4j-handroid", MIT, "QOS.ch、Martin Vysny", "https://www.slf4j.org", R.raw.license_mit),
    component("ZXing", APACHE, "ZXing authors", "https://github.com/zxing/zxing", R.raw.license_apache2),
    component("极验 SenseBot", "专有许可", "武汉极意网络科技有限公司", "https://www.geetest.com", null),
)

/**
 * 开源声明：myBV 自己的许可证和源代码入口 → 参考的项目 → 用到的组件；许可证全文离线可读。
 * 手机点一条打开全文；折叠屏、双面屏、平板左边列表右边全文；电视焦点移到哪条，右边就换成哪条。
 */
@Composable
fun LicensesScreen(nav: NavController, route: LicensesRoute) {
    var selected by rememberSaveable { mutableStateOf(route.project) }
    val back: () -> Unit = { nav.popBackStack() }
    val title = stringResource(R.string.licenses_title)
    if (LocalDeviceProfile.current.isTv) {
        TvLicenses(title, selected.ifEmpty { LicenseEntries.first().name }, onSelect = { selected = it }, onBack = back)
        return
    }
    when (val layout = rememberBvPaneLayout(tabletFirst = 420.dp)) {
        BvPaneLayout.Single -> {
            ToolPage(title = title, onBack = back) { insets ->
                LicenseList(insets.padding, selected = null, onSelect = { selected = it })
            }
            LicenseEntries.firstOrNull { it.name == selected }?.let { entry ->
                BvOverlay(onDismiss = { selected = "" }) {
                    LicenseDetail(entry, Modifier.weight(1f, fill = false))
                }
            }
        }

        is BvPaneLayout.Split -> {
            val current = LicenseEntries.firstOrNull { it.name == selected } ?: LicenseEntries.first()
            BvTwoPane(
                layout,
                Modifier.background(MaterialTheme.colorScheme.surface),
                first = {
                    ToolPage(title = title, onBack = back) { insets ->
                        LicenseList(insets.padding, selected = current.name, onSelect = { selected = it })
                    }
                },
                second = {
                    LicenseDetail(
                        current,
                        Modifier
                            .fillMaxSize()
                            .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
                            .navigationBarsPadding()
                            .padding(16.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun LicenseList(
    padding: PaddingValues,
    selected: String?,
    onSelect: (String) -> Unit,
    selectOnFocus: Boolean = false,
    firstRequester: FocusRequester? = null,
) {
    TvColumnPivot {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LicenseGroup.entries.forEach { group ->
                item(key = group.name) {
                    Text(
                        stringResource(group.title),
                        style = BvType.Section,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                items(LicenseEntries.filter { it.group == group }, key = { it.name }) { entry ->
                    BvListItem(
                        title = entry.name,
                        subtitle = "${entry.license} · ${entry.copyright.lineSequence().first()}",
                        selected = entry.name == selected,
                        onClick = { onSelect(entry.name) },
                        onFocused = { if (it && selectOnFocus) onSelect(entry.name) },
                        focusScale = 1.03f,
                        modifier = if (firstRequester != null && group == LicenseGroup.Self) {
                            Modifier.focusRequester(firstRequester)
                        } else Modifier,
                        trailing = {
                            Icon(painterResource(R.drawable.ic_chevron_right_24), contentDescription = null)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberLicenseText(@RawRes res: Int?): String {
    val context = LocalContext.current
    val text by produceState("", res) {
        value = if (res == null) "" else withContext(Dispatchers.IO) {
            context.resources.openRawResource(res).bufferedReader().useLines { unwrapLicense(it) }
        }
    }
    return text
}

/**
 * 许可证原文按 70 多列硬换行，窄屏上会一长一短地断开：把同一段的行接起来，由界面自己折行。
 * 短行、缩进更深的行和版权行保持原样。
 */
private fun unwrapLicense(lines: Sequence<String>): String = buildString {
    var previous = ""
    lines.forEachIndexed { index, line ->
        val text = line.trim()
        val continues = previous.trim().length >= 45 && text.isNotEmpty() &&
            line.indentWidth() <= previous.indentWidth() &&
            !text.startsWith("Copyright") && !previous.trim().startsWith("Copyright")
        if (index > 0) append(if (continues) ' ' else '\n')
        append(if (continues) text else line.trimEnd())
        previous = line
    }
}

private fun String.indentWidth(): Int = length - trimStart().length

@Composable
private fun LicenseDetail(
    entry: LicenseEntry,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    content: @Composable (String) -> Unit = { text ->
        Text(text, style = BvType.Meta.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
    },
) {
    val uri = LocalUriHandler.current
    val text = rememberLicenseText(entry.text)
    Column(modifier) {
        BvOverlayHeader(entry.name, subtitle = "${entry.license}\n${entry.copyright}")
        if (scrollable) {
            BvButton(
                text = stringResource(
                    if (entry.group == LicenseGroup.Self) R.string.licenses_source else R.string.licenses_homepage
                ),
                icon = painterResource(R.drawable.ic_open_in_new_24),
                style = BvButtonStyle.Tonal,
                onClick = { runCatching { uri.openUri(entry.url) } },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Column(
            if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
        ) {
            content(if (entry.text == null) stringResource(R.string.licenses_proprietary) else text)
        }
    }
}

@Composable
private fun TvLicenses(title: String, selected: String, onSelect: (String) -> Unit, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    var showQr by remember { mutableStateOf(false) }
    val entry = LicenseEntries.firstOrNull { it.name == selected } ?: LicenseEntries.first()
    LaunchedEffect(Unit) {
        withFrameNanos { }
        first.tryToolFocus()
    }
    ToolPage(
        title = title,
        onBack = onBack,
        actions = {
            BvButton(
                text = stringResource(R.string.licenses_scan),
                icon = painterResource(R.drawable.ic_qr_code_24),
                style = BvButtonStyle.Tonal,
                onClick = { showQr = true },
            )
        },
    ) { insets ->
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.width(400.dp).fillMaxHeight()) {
                LicenseList(
                    PaddingValues(start = 48.dp, end = 8.dp, top = 8.dp, bottom = 27.dp),
                    selected = entry.name,
                    onSelect = onSelect,
                    selectOnFocus = true,
                    firstRequester = first,
                )
            }
            TvLicenseText(entry, Modifier.weight(1f).padding(end = 48.dp, top = 21.dp, bottom = 27.dp))
        }
    }
    if (showQr) BvQrLinkDialog(title = entry.name, link = entry.url, onDismiss = { showQr = false })
}

/** 右侧全文：右键进来，上下键滚动。 */
@Composable
private fun TvLicenseText(entry: LicenseEntry, modifier: Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(entry.name) { scroll.scrollTo(0) }
    Box(
        modifier
            .fillMaxSize()
            .focusRing(showFocus(focused), 24.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .onBvKey { key ->
                when (key) {
                    BvKey.Down -> if (scroll.canScrollForward) {
                        scope.launch { scroll.scrollTo(scroll.value + 240) }
                        true
                    } else false

                    BvKey.Up -> if (scroll.canScrollBackward) {
                        scope.launch { scroll.scrollTo(scroll.value - 240) }
                        true
                    } else false

                    else -> false
                }
            }
            .focusable(interactionSource = interaction)
            .verticalScroll(scroll, enabled = false)
            .padding(24.dp),
    ) {
        LicenseDetail(entry, Modifier.fillMaxWidth(), scrollable = false)
    }
}
