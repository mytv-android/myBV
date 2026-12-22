package com.github.mytv.bv.ui.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.theme.BvType

/** 折叠屏 / 双面屏的设置：一侧分类，一侧详情，各滚各的；折叠边和铰链里不放内容。 */
@Composable
internal fun SettingsFold(nav: NavController, initial: SettingsCategory, panes: BvPaneLayout.Split) {
    var selectedId by rememberSaveable { mutableStateOf(initial.id) }
    val selected = SettingsCategory.of(selectedId) ?: SettingsCategory.Appearance
    val scheme = MaterialTheme.colorScheme
    BvTwoPane(
        panes,
        Modifier.background(scheme.surface),
        first = {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_arrow_back_24),
                        contentDescription = stringResource(R.string.ds_back),
                        onClick = { nav.popBackStack() },
                    )
                    Text(stringResource(R.string.settings_title), style = BvType.PaneTitle, color = scheme.onSurface)
                }
                SettingsCategory.entries.forEach { category ->
                    SettingsCategoryItem(
                        category = category,
                        selected = category == selected,
                        onClick = { selectedId = category.id },
                    )
                }
            }
        },
        second = {
            key(selected) {
                SettingsCategoryContent(category = selected, nav = nav, paneColor = scheme.surface) { content ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .then(if (panes.vertical) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
                            .verticalScroll(rememberScrollState())
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        Text(stringResource(selected.title), style = BvType.PaneTitle, color = scheme.onSurface)
                        content()
                    }
                }
            }
        },
    )
}
