package com.github.mytv.bv.player.entity

import android.content.Context
import com.github.mytv.bv.player.shared.R

enum class VideoAspectRatio(private val strRes: Int) {
    Default(R.string.video_aspect_ratio_default),
    FourToThree(R.string.video_aspect_ratio_four_to_three),
    SixteenToNine(R.string.video_aspect_ratio_sixteen_to_nine),
    NineToSixteen(R.string.video_aspect_ratio_nine_to_sixteen),
    EqualWidth(R.string.video_aspect_ratio_equal_width),
    EqualHeight(R.string.video_aspect_ratio_equal_height),
    Stretch(R.string.video_aspect_ratio_stretch),

    /** 裁剪铺满：保持比例放大到填满，多出来的裁掉 */
    Crop(R.string.video_aspect_ratio_crop),

    /** 原始大小：一个视频像素对应一个屏幕像素，放不下时按默认方式缩小 */
    Original(R.string.video_aspect_ratio_original);

    fun getDisplayName(context: Context) = context.getString(strRes)

    fun resolveAspectRatio(defaultAspectRatio: Float): Float {
        val fallbackAspectRatio = defaultAspectRatio.takeIf { it > 0f } ?: (16f / 9f)
        return when (this) {
            Default,
            EqualWidth,
            EqualHeight,
            Stretch,
            Crop,
            Original -> fallbackAspectRatio

            FourToThree -> 4f / 3f
            SixteenToNine -> 16f / 9f
            NineToSixteen -> 9f / 16f
        }
    }
}