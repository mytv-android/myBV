package com.github.mytv.bv.ui.feature.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.navigation.SettingsRoute

/** 分类图标容器的颜色角色（第 9.9 节表格：primary / tertiary / secondary 轮换）。 */
internal enum class CategoryRole { Primary, Secondary, Tertiary }

/** 第 9.9 节的 8 个分类：顺序、图标、图标容器颜色固定。id 与 [SettingsRoute.category] 对应。 */
internal enum class SettingsCategory(
    val id: String,
    @param:StringRes val title: Int,
    @param:StringRes val subtitle: Int,
    val icon: @Composable () -> Painter,
    val role: CategoryRole,
) {
    Appearance("appearance", R.string.settings_cat_appearance, R.string.settings_cat_appearance_desc, { painterResource(R.drawable.ic_palette_24) }, CategoryRole.Primary),
    Play("play", R.string.settings_cat_play, R.string.settings_cat_play_desc, { painterResource(R.drawable.ic_play_arrow_24) }, CategoryRole.Tertiary),
    Danmaku("danmaku", R.string.settings_cat_danmaku, R.string.settings_cat_danmaku_desc, { painterResource(R.drawable.ic_chat_bubble_24) }, CategoryRole.Secondary),
    Subtitle("subtitle", R.string.settings_cat_subtitle, R.string.settings_cat_subtitle_desc, { painterResource(R.drawable.ic_subtitles_24) }, CategoryRole.Primary),
    Network("network", R.string.settings_cat_network, R.string.settings_cat_network_desc, { painterResource(R.drawable.ic_wifi_24) }, CategoryRole.Tertiary),
    Account("account", R.string.settings_cat_account, R.string.settings_cat_account_desc, { painterResource(R.drawable.ic_shield_24) }, CategoryRole.Secondary),
    Storage("storage", R.string.settings_cat_storage, R.string.settings_cat_storage_desc, { painterResource(R.drawable.ic_storage_24) }, CategoryRole.Primary),
    About("about", R.string.settings_cat_about, R.string.settings_cat_about_desc, { painterResource(R.drawable.ic_info_24) }, CategoryRole.Tertiary);

    companion object {
        fun of(id: String): SettingsCategory? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 设置（第 9.9 节，原型 setPhone / setTablet / setTv）。
 * - 手机：category 为空 → 分类列表；否则 → 该分类的详情页（LargeFlexibleTopAppBar）。
 * - 平板 / 电视：列表-详情两栏，默认选中 category（为空时「外观与主题」）。
 */
@Composable
fun SettingsScreen(nav: NavController, route: SettingsRoute) {
    val category = SettingsCategory.of(route.category)
    // 折叠边 / 铰链把窗口分开时：左（上）侧分类，右（下）侧详情
    val panes = rememberBvPaneLayout()
    if (panes is BvPaneLayout.Split) {
        SettingsFold(nav, category ?: SettingsCategory.Appearance, panes)
        return
    }
    when (LocalDeviceProfile.current.layout) {
        DeviceLayout.Phone ->
            if (category == null) SettingsPhoneList(nav) else SettingsPhoneDetail(nav, category)

        DeviceLayout.Tablet -> SettingsTablet(nav, category ?: SettingsCategory.Appearance)
        DeviceLayout.Tv -> SettingsTv(nav, category ?: SettingsCategory.Appearance)
    }
}
