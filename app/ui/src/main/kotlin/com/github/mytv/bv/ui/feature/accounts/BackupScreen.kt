package com.github.mytv.bv.ui.feature.accounts

import android.text.format.DateUtils
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.backup.BackupCounts
import com.github.mytv.bv.backup.BackupItem
import com.github.mytv.bv.backup.WebDavConfig
import com.github.mytv.bv.migration.LegacyState
import com.github.mytv.bv.security.BackupCrypto
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.focusContainerColor
import com.github.mytv.bv.ui.designsystem.focus.focusContentColor
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.timeline.SubPageFrame
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.util.LastBackup
import com.github.mytv.bv.viewmodel.UserSwitchViewModel
import com.github.mytv.bv.viewmodel.account.BackupViewModel.Busy
import org.koin.androidx.compose.koinViewModel

/**
 * 备份与恢复。手机：一列；电视：左边选内容，右边 WebDAV 和其他；
 * 平板、折叠屏、双面屏：和账号管理是同一页，账号在左、备份在右。
 */
@Composable
fun BackupScreen(nav: NavController) {
    val layout = rememberBvPaneLayout(tabletFirst = 480.dp)
    if (layout is BvPaneLayout.Split) {
        val accounts: UserSwitchViewModel = koinViewModel()
        LaunchedEffect(accounts) { accounts.updateData() }
        AccountsTwoPane(nav, accounts, layout)
        return
    }
    SubPageFrame(stringResource(R.string.backup_title), onBack = { nav.popBackStack() }) { spec ->
        if (spec.tv) {
            BackupTv(Modifier.weight(1f))
        } else {
            BackupContent(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = spec.top, bottom = spec.bottom),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 一列放完所有内容，自己滚动 */
@Composable
internal fun BackupContent(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val flow = rememberBackupFlow()
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BackupItems(flow)
            FileRows(flow)
            WebDavRows(flow)
            OtherRows(flow)
        }
        Working(flow)
    }
    BackupDialogs(flow)
}

@Composable
private fun BackupTv(modifier: Modifier = Modifier) {
    val flow = rememberBackupFlow()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        first.tryRequestFocus()
    }
    Box(modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            TvColumn(Modifier.weight(1f)) {
                BackupItems(flow, first)
                FileRows(flow)
            }
            TvColumn(Modifier.weight(1f)) {
                WebDavRows(flow)
                OtherRows(flow)
            }
        }
        Working(flow)
    }
    BackupDialogs(flow)
}

@Composable
private fun TvColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .focusGroup()
            // 滚动容器会裁剪焦点框
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** 要等一会儿、又没有弹层挡着的时候转圈 */
@Composable
private fun Working(flow: BackupFlow) {
    if (flow.vm.busy != Busy.None && flow.step == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
    }
}

// ---------- 放进备份的内容 ----------

@Composable
private fun BackupItems(flow: BackupFlow, first: FocusRequester? = null) {
    val vm = flow.vm
    val counts = vm.counts
    GroupTitle(stringResource(R.string.backup_items))
    BackupItem.entries.filter { counts.has(it) }.forEachIndexed { index, item ->
        CheckRow(
            title = stringResource(item.title),
            text = itemText(item, counts),
            checked = item in vm.selected,
            onChange = { vm.select(item, it) },
            modifier = if (index == 0 && first != null) Modifier.focusRequester(first) else Modifier,
        )
    }
}

/** 没有账号、没有身份时不列出来 */
private fun BackupCounts?.has(item: BackupItem): Boolean = when (item) {
    BackupItem.SponsorId -> this?.hasSponsorId == true
    BackupItem.Accounts -> !this?.accounts.isNullOrEmpty()
    BackupItem.WebDav -> this?.hasWebDav == true
    else -> true
}

internal val BackupItem.title: Int
    get() = when (this) {
        BackupItem.Settings -> R.string.backup_item_settings
        BackupItem.SearchHistory -> R.string.backup_item_searches
        BackupItem.Rules -> R.string.backup_item_rules
        BackupItem.SponsorId -> R.string.backup_item_sponsor
        BackupItem.Accounts -> R.string.backup_item_accounts
        BackupItem.WebDav -> R.string.backup_item_web_dav
    }

@Composable
private fun itemText(item: BackupItem, counts: BackupCounts?): String = when (item) {
    BackupItem.Settings -> stringResource(R.string.backup_item_settings_sub)
    BackupItem.SearchHistory -> stringResource(R.string.backup_item_searches_sub, counts?.searches ?: 0)
    BackupItem.Rules -> stringResource(R.string.backup_item_rules_sub, counts?.rules ?: 0)
    BackupItem.SponsorId -> stringResource(R.string.backup_item_sponsor_sub)
    BackupItem.Accounts -> stringResource(R.string.backup_item_accounts_sub, counts?.accounts?.size ?: 0)
    BackupItem.WebDav -> stringResource(R.string.backup_item_web_dav_sub)
}

/** 可勾选的一项，说明可以有几行 */
@Composable
internal fun CheckRow(
    title: String,
    text: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val container by focusContainerColor(focused, Color.Transparent)
    val content by focusContentColor(focused, scheme.onSurface)
    Surface(
        checked = checked,
        onCheckedChange = onChange,
        modifier = modifier
            .fillMaxWidth()
            .bvFocus(scale = 1.03f, corner = 16.dp),
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = content,
        interactionSource = interaction,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(
                    if (checked) R.drawable.ic_check_circle_filled_24 else R.drawable.ic_radio_button_unchecked_24
                ),
                contentDescription = null,
                tint = if (checked && !focused) scheme.primary else content,
                modifier = Modifier.size(24.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = BvType.BodyBold)
                Text(text, style = BvType.Label, color = content.copy(alpha = .75f))
            }
        }
    }
}

// ---------- 动作 ----------

@Composable
private fun FileRows(flow: BackupFlow) {
    val last = flow.vm.last?.takeUnless { it.webDav }
    ActionRow(
        title = stringResource(R.string.backup_save),
        subtitle = last?.let { lastText(it) }
            ?: stringResource(R.string.backup_save_sub, BackupCrypto.MIN_PASSWORD_LENGTH),
        icon = R.drawable.ic_save_24,
        onClick = flow::save,
    )
    ActionRow(
        title = stringResource(R.string.backup_open),
        subtitle = stringResource(R.string.backup_open_sub),
        icon = R.drawable.ic_file_open_24,
        onClick = { flow.open(BackupStep.OpenFile) },
    )
}

@Composable
private fun WebDavRows(flow: BackupFlow) {
    val config = flow.vm.webDav
    GroupTitle(stringResource(R.string.backup_dav))
    if (config == null) {
        ActionRow(
            title = stringResource(R.string.backup_dav_connect),
            subtitle = stringResource(R.string.backup_dav_connect_sub),
            icon = R.drawable.ic_cloud_24,
            onClick = { flow.open(BackupStep.WebDavForm) },
        )
        return
    }
    ActionRow(
        title = config.place(),
        subtitle = flow.vm.last?.takeIf { it.webDav }?.let { lastText(it) } ?: stringResource(R.string.backup_never),
        icon = R.drawable.ic_cloud_24,
        trailing = stringResource(R.string.backup_dav_edit),
        onClick = { flow.open(BackupStep.WebDavForm) },
    )
    ActionRow(
        title = stringResource(R.string.backup_dav_now),
        subtitle = stringResource(R.string.backup_dav_now_sub),
        icon = R.drawable.ic_cloud_upload_24,
        onClick = flow::uploadPlain,
    )
    ActionRow(
        title = stringResource(R.string.backup_dav_locked),
        subtitle = stringResource(R.string.backup_dav_locked_sub),
        icon = R.drawable.ic_lock_24,
        onClick = flow::uploadEncrypted,
    )
    ActionRow(
        title = stringResource(R.string.backup_dav_remote),
        subtitle = stringResource(R.string.backup_dav_remote_sub),
        icon = R.drawable.ic_cloud_download_24,
        onClick = { flow.open(BackupStep.Remote) },
    )
}

@Composable
private fun OtherRows(flow: BackupFlow) {
    val legacy = flow.vm.legacy
    GroupTitle(stringResource(R.string.backup_other))
    if (legacy != LegacyState.Missing) {
        ActionRow(
            title = stringResource(R.string.backup_legacy),
            subtitle = stringResource(
                if (legacy == LegacyState.Ready) R.string.backup_legacy_sub else R.string.backup_legacy_old
            ),
            icon = R.drawable.ic_move_item_24,
            onClick = flow::openLegacy,
        )
    }
    ActionRow(
        title = stringResource(R.string.backup_reset),
        subtitle = stringResource(R.string.backup_reset_sub),
        icon = R.drawable.ic_settings_backup_restore_24,
        onClick = { flow.open(BackupStep.Reset) },
        danger = true,
    )
    ActionRow(
        title = stringResource(R.string.backup_clear),
        subtitle = stringResource(R.string.backup_clear_sub),
        icon = R.drawable.ic_delete_sweep_24,
        onClick = flow::askClear,
        danger = true,
    )
}

/** 「dav.jianguoyun.com/myBV」 */
internal fun WebDavConfig.place(): String =
    (listOf(baseUrl()?.host ?: url) + folderSegments()).joinToString("/")

/** 「3 天前备份过」 */
@Composable
private fun lastText(last: LastBackup): String {
    val now = System.currentTimeMillis()
    val ago = if (now - last.at < DateUtils.MINUTE_IN_MILLIS) {
        stringResource(R.string.backup_just_now)
    } else {
        DateUtils.getRelativeTimeSpanString(last.at, now, DateUtils.MINUTE_IN_MILLIS).toString()
    }
    return stringResource(R.string.backup_last, ago)
}
