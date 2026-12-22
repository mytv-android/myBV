package com.github.mytv.bv.player.ui

/** 播放面板的分类，触屏和电视同名同序。 */
internal enum class PlayerPanelTab(val labelRes: Int) {
    Picture(R.string.player_ui_menu_picture),
    Speed(R.string.player_ui_section_speed),
    Audio(R.string.player_ui_menu_audio),
    Danmaku(R.string.player_ui_menu_danmaku),
    Subtitle(R.string.player_ui_menu_subtitle),
    Others(R.string.player_ui_menu_others),
}
