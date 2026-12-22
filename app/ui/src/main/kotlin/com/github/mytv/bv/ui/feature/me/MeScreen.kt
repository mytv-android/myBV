package com.github.mytv.bv.ui.feature.me

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.message.MessageUnread
import dev.aaa1115910.biliapi.http.entity.user.MyInfoData
import dev.aaa1115910.biliapi.repositories.HistoryRepository
import dev.aaa1115910.biliapi.repositories.SeasonRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.component.TileRole
import com.github.mytv.bv.ui.feature.accounts.AccountUnlockDialog
import com.github.mytv.bv.ui.navigation.AccountsRoute
import com.github.mytv.bv.ui.navigation.FavoriteRoute
import com.github.mytv.bv.ui.navigation.FollowingRoute
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.HarnessRoute
import com.github.mytv.bv.ui.navigation.HistoryRoute
import com.github.mytv.bv.ui.navigation.MessagesRoute
import com.github.mytv.bv.ui.navigation.OfflineRoute
import com.github.mytv.bv.ui.navigation.ToViewRoute
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.puremode.PureModeState
import com.github.mytv.bv.viewmodel.UserSwitchViewModel
import com.github.mytv.bv.viewmodel.UserViewModel
import com.github.mytv.bv.viewmodel.message.MessageUnreadViewModel
import com.github.mytv.bv.viewmodel.user.FavoriteViewModel
import com.github.mytv.bv.viewmodel.user.ToViewViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import com.github.mytv.bv.repository.UserRepository as BvUserRepository

/** 「我的」的入口（手机彩色卡片、平板左侧列表）。 */
internal enum class MeEntry(
    @param:StringRes val title: Int,
    val icon: @Composable () -> Painter,
    val role: TileRole,
    val route: Any,
) {
    Harness(R.string.me_harness, { painterResource(R.drawable.ic_myharness_24) }, TileRole.Primary, HarnessRoute()),
    History(R.string.me_history, { painterResource(R.drawable.ic_history_24) }, TileRole.Primary, HistoryRoute),
    Favorite(R.string.me_favorite, { painterResource(R.drawable.ic_star_24) }, TileRole.Tertiary, FavoriteRoute),
    ToView(R.string.me_toview, { painterResource(R.drawable.ic_watch_later_24) }, TileRole.Secondary, ToViewRoute),
    Seasons(R.string.me_seasons, { painterResource(R.drawable.ic_movie_24) }, TileRole.Primary, FollowingSeasonRoute),
    Following(R.string.me_following, { painterResource(R.drawable.ic_person_24) }, TileRole.Primary, FollowingRoute),
    Offline(R.string.me_offline, { painterResource(R.drawable.ic_download_outlined_24) }, TileRole.Secondary, OfflineRoute),
    Messages(R.string.me_messages, { painterResource(R.drawable.ic_mail_24) }, TileRole.Tertiary, MessagesRoute),
    Accounts(R.string.me_accounts, { painterResource(R.drawable.ic_shield_24) }, TileRole.Primary, AccountsRoute);

    /** 平板 / 折叠屏右栏里没有对应内容，点了直接打开页面 */
    val opensPage: Boolean get() = this == Harness || this == Offline || this == Messages

    companion object {
        /** 四个彩色入口卡（手机 2×2、电视一行 4 个）。 */
        val Tiles = listOf(History, Favorite, ToView, Seasons)

        /** 纯净模式不提供追番（PGC），入口直接去掉。[tiles] 对应彩色卡片，另一条对应平板左侧列表。 */
        fun tiles(pureMode: Boolean): List<MeEntry> = if (pureMode) Tiles.filter { it != Seasons } else Tiles

        fun visible(pureMode: Boolean): List<MeEntry> = if (pureMode) entries.filter { it != Seasons } else entries
    }
}

/**
 * 三端共享的数据（第 9.8 节「数据」）。ViewModel 在 MeScreen 里创建，按当前账号 uid 区分实例：
 * 切换 / 登录账号后得到新的实例并重新加载。追番、关注列表只有平板右栏用到，在右栏里按同样的 key 创建。
 */
@Stable
internal class MeState(
    val uid: Long,
    val user: UserViewModel,
    val data: MeDataViewModel,
    val favorite: FavoriteViewModel,
    val toView: ToViewViewModel,
    val accounts: UserSwitchViewModel,
    /**
     * 纯净模式状态。用 State 而不是一次性快照：开关或关注名单变了，「继续观看」和
     * 平板右栏的历史列表要立刻重新过滤，而这时列表数据本身并没有变。
     */
    private val pureMode: State<PureModeState> = mutableStateOf(PureModeState()),
    private val unreadState: State<MessageUnread> = mutableStateOf(MessageUnread()),
) {
    /** 没读的消息总数，没登录时为 0 */
    val unread: Int get() = if (isLogin) unreadState.value.total else 0

    val isLogin: Boolean get() = user.isLogin
    val info: MyInfoData? get() = user.responseData

    /**
     * 历史快照：只在 entries 变化时 toList() 一次，今日数量与「继续观看」共用，
     * 避免每个入口卡各自扫描 SnapshotStateList。
     * 纯净模式下只留已关注 UP 主的视频（番剧 / 影视一并去掉），在展示层过滤而不是
     * 加载时丢弃：这个页面的 ViewModel 会一直留着，开关切换后列表要马上跟着变。
     */
    private val historySnapshotState = derivedStateOf {
        if (!isLogin) {
            emptyList()
        } else {
            val pure = pureMode.value
            data.entries.toList().filter { pure.allowsHistory(it) }
        }
    }

    /** 继续观看：历史前 20 条（基于同一份历史快照缓存）。 */
    private val continueItemsState = derivedStateOf {
        historySnapshotState.value.take(20)
    }

    private var todayCountSnapshot: List<HistoryEntry>? = null
    private var todayCountDayStart: Long = Long.MIN_VALUE
    private var todayCountValue: Int = 0

    val historySnapshot: List<HistoryEntry> get() = historySnapshotState.value

    val continueItems: List<HistoryEntry> get() = continueItemsState.value

    fun refresh() {
        accounts.updateData()
        if (!isLogin) return
        user.updateUserInfo(forceUpdate = true)
        data.refresh()
        data.loadSeasonTotal()
        if (toView.histories.isEmpty() && !toView.noMore) toView.update()
    }

    fun todayCount(): Int {
        val dayStart = startOfTodaySeconds()
        val snapshot = historySnapshotState.value
        // 跨天后也要重新统计，因此以「今天 0 点时间戳」作为缓存 key，而不是列表长度。
        if (snapshot !== todayCountSnapshot || dayStart != todayCountDayStart) {
            todayCountSnapshot = snapshot
            todayCountDayStart = dayStart
            todayCountValue = snapshot.count { it.viewAt >= dayStart }
        }
        return todayCountValue
    }
}

/** 入口的副标题（未登录或还没取到数据时为空）。[tablet] 时「关注」用「N 位 UP 主」。 */
@Composable
internal fun MeState.subtitle(entry: MeEntry, tablet: Boolean = false): String = when (entry) {
    MeEntry.Harness -> stringResource(R.string.me_harness_sub)
    MeEntry.History -> if (isLogin && (historySnapshot.isNotEmpty() || data.noMore)) {
        stringResource(R.string.me_history_sub, todayCount())
    } else ""

    MeEntry.Offline -> stringResource(R.string.me_offline_sub)
    MeEntry.Messages -> stringResource(R.string.me_messages_sub)

    MeEntry.Favorite -> if (isLogin && !favorite.updatingFolders) {
        stringResource(R.string.me_favorite_sub, favorite.favoriteFolderMetadataList.size)
    } else ""

    MeEntry.ToView -> if (isLogin && (toView.noMore || toView.histories.isNotEmpty())) {
        stringResource(R.string.me_toview_sub, toView.histories.size)
    } else ""

    MeEntry.Seasons -> data.seasonTotal?.takeIf { isLogin }?.let { stringResource(R.string.me_seasons_sub, it) } ?: ""

    MeEntry.Following -> info?.following?.takeIf { isLogin }?.let {
        stringResource(if (tablet) R.string.me_following_sub else R.string.me_following_count, it)
    } ?: ""

    MeEntry.Accounts -> stringResource(R.string.me_accounts_sub, accounts.userDbList.size)
}

/**
 * 我的（第 9.8 节，原型 mePhone / meTablet / meTv）。
 * 数据：UserViewModel（头像、昵称、等级、关注 / 粉丝 / 硬币）、MeDataViewModel（历史，逻辑同 HistoryViewModel）、
 * FavoriteViewModel、ToViewViewModel、FollowingSeasonViewModel、FollowGroupsViewModel、UserSwitchViewModel。
 */
@Composable
fun MeScreen(nav: NavController) {
    val userRepository: BvUserRepository = koinInject()
    val historyRepository: HistoryRepository = koinInject()
    val seasonRepository: SeasonRepository = koinInject()
    val uid = userRepository.uid
    val user: UserViewModel = koinViewModel(key = "me_user_$uid")
    val data: MeDataViewModel = viewModel(key = "me_data_$uid") { MeDataViewModel(historyRepository, seasonRepository) }
    val favorite: FavoriteViewModel = koinViewModel(key = "me_favorite_$uid")
    val toView: ToViewViewModel = koinViewModel(key = "me_toview_$uid")
    val accounts: UserSwitchViewModel = koinViewModel()
    val pureModeState = rememberUpdatedState(LocalPureMode.current)
    val unreadVm: MessageUnreadViewModel = koinViewModel()
    val unreadState = unreadVm.unread.collectAsStateWithLifecycle()
    val state = remember(uid, user, data, favorite, toView, accounts, unreadState) {
        MeState(uid, user, data, favorite, toView, accounts, pureModeState, unreadState)
    }
    // 从消息页返回、回到前台、换号时都要更新角标
    LifecycleResumeEffect(uid) {
        unreadVm.refresh()
        onPauseOrDispose { }
    }

    // 进入页面（以及从其他页面返回、切换账号）时刷新，同旧电视 UserInfoScreen 的 ON_RESUME 刷新
    LaunchedEffect(state) { state.refresh() }

    val layout = LocalDeviceProfile.current.layout
    // 竖向分隔（书本半开 / 双屏跨屏）：入口列表与内容各占一块逻辑屏
    val foldPanes = rememberFoldPanes()?.takeIf { it.vertical && it.isUsable(300.dp) }

    var showLogout by remember(uid) { mutableStateOf(false) }
    // 纯净模式：退出守护账号会连它的用户锁一起删掉，所以先验证纯净模式的密码
    val pureMode: PureModeRepository = koinInject()
    var verifyLogout by remember { mutableStateOf(false) }
    val onLogout = { showLogout = true }
    when {
        foldPanes != null && layout != DeviceLayout.Tv -> MeTablet(nav, state, onLogout, foldPanes = foldPanes)
        layout == DeviceLayout.Phone -> MePhone(nav, state, onLogout)
        layout == DeviceLayout.Tablet -> MeTablet(nav, state, onLogout)
        else -> MeTv(nav, state, onLogout)
    }
    if (showLogout) {
        MeLogoutDialog(
            onDismiss = { showLogout = false },
            onConfirm = {
                showLogout = false
                if (pureMode.isGuardUser(uid) && pureMode.guardLock.isNotBlank()) {
                    verifyLogout = true
                } else {
                    state.user.logout()
                }
            },
        )
    }
    if (verifyLogout) {
        AccountUnlockDialog(
            lock = pureMode.guardLock,
            title = stringResource(R.string.pure_mode_verify_logout, userRepository.username),
            onDismiss = { verifyLogout = false },
            onUnlocked = {
                verifyLogout = false
                state.user.logout()
            },
        )
    }
}
