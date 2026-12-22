package com.github.mytv.bv.ui.feature.following

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.user.FollowedUser
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.feature.timeline.SubGridSpec
import com.github.mytv.bv.ui.feature.timeline.SubPageGrid
import com.github.mytv.bv.viewmodel.user.FollowViewModel

/** 关注的 UP 主，见 [PeopleScreen]。 */
@Composable
fun FollowingScreen(nav: NavController) = PeopleScreen(nav)

/** UP 主列表（「我的」平板右栏用 2 列）。 */
@Composable
internal fun FollowingContent(
    vm: FollowViewModel,
    grid: SubGridSpec,
    onOpen: (FollowedUser) -> Unit,
    modifier: Modifier = Modifier,
    firstRequester: FocusRequester? = null,
) {
    SubPageGrid(
        list = vm.followedUsers,
        grid = grid,
        loading = vm.updating,
        noMore = true,
        modifier = modifier,
        emptyMessage = stringResource(R.string.following_empty),
        firstRequester = firstRequester,
        itemKey = { it.mid },
    ) { _, up, itemModifier ->
        BvListItem(
            title = up.name,
            modifier = itemModifier,
            subtitle = up.sign.trim().ifEmpty { null },
            onClick = { onOpen(up) },
            leading = { BvAvatar(url = up.avatar.ifBlank { null }, size = 40.dp, fallbackText = up.name) },
        )
    }
}
