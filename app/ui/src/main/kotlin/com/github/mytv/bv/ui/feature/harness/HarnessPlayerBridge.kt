package com.github.mytv.bv.ui.feature.harness

import com.github.mytv.bv.harness.PlaybackSessionRegistry
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel

internal fun VideoPlayerV3ViewModel.attachHarnessPlayer(player: AbstractVideoPlayer): String =
    PlaybackSessionRegistry.attach(
        player = player,
        metadata = {
            PlaybackSessionRegistry.Metadata(
                aid = playingAid,
                cid = currentCid,
                epid = playingEpid,
                title = title,
                partTitle = partTitle,
                quality = currentQuality.name,
                availableQuality = availableQuality.map { it.code },
                codec = currentVideoCodec.name,
                loadState = loadState.name,
                error = errorMessage,
                buffering = showBuffering,
            )
        },
        quality = { code -> playQuality(qn = Resolution.fromCode(code) ?: Resolution.R1080P) },
        cdnTest = ::measureCurrentCdns,
    )
