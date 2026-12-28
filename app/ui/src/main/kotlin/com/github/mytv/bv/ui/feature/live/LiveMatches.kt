package com.github.mytv.bv.ui.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.horizontalBleed
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.OnTopLevelRefresh
import com.github.mytv.bv.ui.navigation.TopLevel
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.live.LiveMatchViewModel
import dev.aaa1115910.biliapi.entity.live.LiveMatch
import dev.aaa1115910.biliapi.entity.live.LiveMatchPlayer
import dev.aaa1115910.biliapi.entity.live.LiveMatchStatus
import dev.aaa1115910.biliapi.entity.live.LiveMatchTeam
import org.koin.androidx.compose.koinViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一星到五星，接口里一星是 2 分 */
private val Scores = listOf(10, 8, 6, 4, 2)

/**
 * 赛程、回放和选手评分。直播首页的“赛事”页签和赛事直播间共用。
 *
 * @param gameId 赛事房对应的游戏；0 表示不限，上面多一排游戏可选
 */
@Composable
internal fun LiveMatchPane(
    onOpenRoom: (Int) -> Unit,
    modifier: Modifier = Modifier,
    gameId: Int = 0,
    horizontal: Dp = 12.dp,
    bottom: Dp = 8.dp,
    tabModifier: Modifier = Modifier,
) {
    val vm: LiveMatchViewModel = koinViewModel()
    val links = rememberBvLinkOpener()
    val messages = LocalBvMessages.current
    var finished by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<LiveMatch?>(null) }
    val list = if (finished) vm.finished else vm.schedule
    val load = { refresh: Boolean -> if (finished) vm.loadFinished(refresh) else vm.loadSchedule(refresh) }
    OnTopLevelRefresh(TopLevel.Home) { load(true) }
    val nothing = stringResource(R.string.live_match_no_action)

    LaunchedEffect(gameId) { if (gameId > 0) vm.selectGame(gameId) else vm.loadGames() }
    LaunchedEffect(vm.gameId, finished) { if (!list.loaded) load(false) }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = horizontal, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BvChip(
                stringResource(R.string.live_match_schedule),
                selected = !finished,
                onClick = { if (finished) finished = false else load(true) },
                modifier = tabModifier,
            )
            BvChip(
                stringResource(R.string.live_match_finished),
                selected = finished,
                onClick = { if (finished) load(true) else finished = true },
            )
        }
        if (gameId == 0 && vm.games.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(start = horizontal, end = horizontal, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = 0) {
                    BvChip(
                        stringResource(R.string.live_match_all),
                        selected = vm.gameId == 0,
                        onClick = { vm.selectGame(0) },
                    )
                }
                items(vm.games.filter { it.id > 0 }.distinctBy { it.id }, key = { it.id }) { game ->
                    BvChip(game.name, selected = vm.gameId == game.id, onClick = { vm.selectGame(game.id) })
                }
            }
        }
        val error = list.error
        when {
            list.matches.isEmpty() && error != null ->
                PageMessage(error.userMessage(), Modifier.weight(1f), onRetry = { load(false) })

            list.matches.isEmpty() && list.loaded ->
                PageMessage(stringResource(R.string.live_match_empty), Modifier.weight(1f))

            list.matches.isEmpty() -> FullPageLoading(Modifier.weight(1f))
            else -> key(finished, vm.gameId) {
                val state = rememberLazyListState()
                state.LoadMoreEffect { if (list.hasMore && list.error == null) load(false) }
                TvColumnPivot {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        state = state,
                        contentPadding = PaddingValues(start = horizontal, end = horizontal, bottom = bottom),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(list.matches, key = { _, match -> match.id }) { index, match ->
                            val day = remember(match.startTime) { dayText(match.startTime) }
                            val previous = list.matches.getOrNull(index - 1)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (previous == null || dayText(previous.startTime) != day) {
                                    Text(
                                        day,
                                        modifier = Modifier.padding(top = 6.dp),
                                        style = BvType.Section,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                LiveMatchCard(match) {
                                    if (match.canOpen) picked = match else messages.show(nothing)
                                }
                            }
                        }
                        if (list.loading) item { LoadMoreIndicator() }
                        if (error != null) {
                            item(key = "error") {
                                BvButton(
                                    stringResource(R.string.ds_retry),
                                    onClick = { load(false) },
                                    style = BvButtonStyle.Tonal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    picked?.let { match ->
        BvActionMenu(
            title = "${match.home.name} - ${match.away.name}",
            subtitle = listOf(match.season, match.stage).filter { it.isNotBlank() }.joinToString(" · "),
            onDismiss = { picked = null },
            actions = buildList {
                if (match.status != LiveMatchStatus.Finished && match.roomId > 0) {
                    add(
                        BvAction(stringResource(R.string.live_match_watch), R.drawable.ic_live_tv_24) {
                            onOpenRoom(match.roomId)
                        }
                    )
                }
                if (match.playbackUrl.isNotBlank()) {
                    add(
                        BvAction(stringResource(R.string.live_match_playback), R.drawable.ic_play_arrow_24) {
                            links.open(match.playbackUrl)
                        }
                    )
                }
                if (match.status != LiveMatchStatus.NotStarted) {
                    add(
                        BvAction(stringResource(R.string.live_match_grade), R.drawable.ic_star_outlined_24) {
                            vm.openGrade(match)
                        }
                    )
                }
            },
        )
    }
    if (vm.gradeMatch != null) LiveGradeSheet(vm)
}

private val LiveMatch.canOpen: Boolean
    get() = status != LiveMatchStatus.NotStarted || roomId > 0 || playbackUrl.isNotBlank()

private fun dayText(seconds: Long): String =
    SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(seconds * 1000L))

private fun timeText(seconds: Long): String =
    SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(seconds * 1000L))

@Composable
private fun LiveMatchCard(match: LiveMatch, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .bvFocus(scale = 1.01f, corner = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .combinedClickable(onLongClick = onClick, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                remember(match.startTime) { timeText(match.startTime) },
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
            )
            Text(
                listOf(match.season, match.stage).filter { it.isNotBlank() }.joinToString(" · "),
                modifier = Modifier.weight(1f),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (match.status == LiveMatchStatus.Live) {
                Text(stringResource(R.string.live_match_live), style = BvType.Label, color = scheme.error)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TeamSide(match.home, iconLast = true)
            Text(
                if (match.status == LiveMatchStatus.NotStarted) stringResource(R.string.live_match_versus)
                else stringResource(R.string.live_match_score, match.homeScore, match.awayScore),
                style = BvType.PanelTitle,
                color = scheme.onSurface,
            )
            TeamSide(match.away, iconLast = false)
        }
    }
}

@Composable
private fun RowScope.TeamSide(team: LiveMatchTeam, iconLast: Boolean) {
    Row(
        Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(8.dp, if (iconLast) Alignment.End else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!iconLast) TeamIcon(team.icon)
        Text(
            team.name,
            modifier = Modifier.weight(1f, fill = false),
            style = BvType.BodyBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = if (iconLast) TextAlign.End else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (iconLast) TeamIcon(team.icon)
    }
}

@Composable
private fun TeamIcon(url: String) {
    if (url.isNotBlank()) AsyncImage(model = url, contentDescription = null, modifier = Modifier.size(32.dp))
}

// ------------------------------------------------------------- 选手评分

@Composable
private fun LiveGradeSheet(vm: LiveMatchViewModel) {
    val match = vm.gradeMatch ?: return
    val grade = vm.grade
    val error = vm.gradeError
    var rating by remember { mutableStateOf<LiveMatchPlayer?>(null) }
    BvOverlay(onDismiss = { vm.closeGrade() }, maxWidth = 560.dp, tvWidth = 480.dp) {
        BvOverlayHeader(
            stringResource(R.string.live_match_grade),
            subtitle = "${match.home.name} - ${match.away.name}",
        )
        if (grade != null && grade.rounds > 1) {
            LazyRow(
                Modifier
                    .padding(bottom = 8.dp)
                    .horizontalBleed(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items((1..grade.rounds).toList(), key = { it }) { round ->
                    BvChip(
                        stringResource(R.string.live_match_round, round),
                        selected = round == grade.round,
                        onClick = { if (round != grade.round) vm.openGrade(match, round) },
                    )
                }
            }
        }
        when {
            error != null -> PageMessage(
                error.userMessage(),
                Modifier.weight(1f, fill = false),
                onRetry = { vm.openGrade(match, grade?.round ?: 0) },
            )

            grade == null || vm.gradeLoading -> FullPageLoading(Modifier.weight(1f, fill = false))
            grade.teams.all { it.players.isEmpty() } ->
                PageMessage(stringResource(R.string.live_match_grade_empty), Modifier.weight(1f, fill = false))

            else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                grade.teams.forEachIndexed { teamIndex, team ->
                    item(key = "team-$teamIndex") {
                        Text(
                            team.name,
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                            style = BvType.Section,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    itemsIndexed(team.players, key = { index, player -> "$teamIndex-${player.id}-$index" }) { _, player ->
                        LivePlayerRow(player) { rating = player }
                    }
                }
            }
        }
    }
    rating?.let { player ->
        LiveScoreMenu(vm, match.id, grade?.round ?: 0, player, onDismiss = { rating = null })
    }
}

@Composable
private fun LivePlayerRow(player: LiveMatchPlayer, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val detail = buildList {
        if (player.position.isNotBlank()) add(player.position)
        add(stringResource(R.string.live_match_kda, player.kill, player.death, player.assist))
        if (player.voters > 0) add(stringResource(R.string.live_match_voters, compactCount(player.voters.toLong())))
        if (player.myScore > 0) add(stringResource(R.string.live_match_my_score, player.myScore))
    }
    Column {
        BvListItem(
            title = player.name,
            subtitle = detail.joinToString(" · "),
            leading = { BvAvatar(player.portrait, size = 40.dp, fallbackText = player.name) },
            trailing = if (player.score.isBlank()) null else {
                { Text(player.score, style = BvType.PanelTitle, color = scheme.primary) }
            },
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            focusScale = 1.02f,
        )
        if (player.remark.isNotBlank()) {
            Text(
                player.remark,
                modifier = Modifier.padding(start = 62.dp, end = 8.dp, bottom = 6.dp),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LiveScoreMenu(
    vm: LiveMatchViewModel,
    matchId: Long,
    round: Int,
    player: LiveMatchPlayer,
    onDismiss: () -> Unit,
) {
    val gate = LocalWriteGate.current
    val done = stringResource(R.string.live_match_grade_done)
    BvActionMenu(
        title = stringResource(R.string.live_match_grade_player, player.name),
        onDismiss = onDismiss,
        actions = Scores.map { score ->
            BvAction(
                stringResource(R.string.live_match_grade_value, score),
                R.drawable.ic_star_24,
                checked = score == player.myScore,
            ) {
                gate.run(success = done) { account -> vm.submitScore(account, matchId, round, player.id, score) }
            }
        },
    )
}
