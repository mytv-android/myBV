package com.github.mytv.bv.player.playback

import com.github.mytv.bv.player.playback.decoderHasKnownSurfaceSwitchIssue
import com.github.mytv.bv.player.playback.deviceDefaultsToSurfaceRecreateCompat
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 「换面重建解码器」默认值判定的纯逻辑单测。
 *
 * 前缀匹配是唯一会随名单扩充而变的部分，逐条钉死命中与不误伤；
 * 出厂默认值在 JVM 单测环境（无真实 MediaCodecList / Build，方法会抛 not mocked）
 * 必须整体落在 runCatching 里安全返回 false，不能崩。
 */
class VideoSurfaceCompatibilityTest {

    @Test
    fun knownSurfaceSwitchDecodersMatch() {
        assertTrue(decoderHasKnownSurfaceSwitchIssue("OMX.amlogic.avc.decoder.awesome"))
        assertTrue(decoderHasKnownSurfaceSwitchIssue("c2.amlogic.avc.decoder"))
        assertTrue(decoderHasKnownSurfaceSwitchIssue("OMX.NVT.Video.Decoder.avc"))
        assertTrue(decoderHasKnownSurfaceSwitchIssue("OMX.NVT.Video.Decoder.hevc"))
        assertTrue(decoderHasKnownSurfaceSwitchIssue("c2.nvt.avc.decoder"))
    }

    @Test
    fun unrelatedDecodersDoNotMatch() {
        // 前缀必须带结尾的点，避免误伤 amlogic_/NVTfoo 这类名字，也不能把 MTK/Google 软硬解算进来
        assertFalse(decoderHasKnownSurfaceSwitchIssue("OMX.amlogic_notreally.decoder"))
        assertFalse(decoderHasKnownSurfaceSwitchIssue("OMX.NVTfoo.decoder"))
        assertFalse(decoderHasKnownSurfaceSwitchIssue("OMX.google.h264.decoder"))
        assertFalse(decoderHasKnownSurfaceSwitchIssue("c2.mtk.avc.decoder"))
    }

    @Test
    fun deviceDefaultIsSafeFalseInJvm() {
        // JVM 单测无真实解码器名单 / Build，整体 runCatching 必须安全落到 false
        assertFalse(deviceDefaultsToSurfaceRecreateCompat)
    }
}
