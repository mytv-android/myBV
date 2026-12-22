package com.github.mytv.bv.ui.feature.message

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.github.mytv.bv.ui.navigation.NoticeRoute
import com.github.mytv.bv.ui.navigation.ChatRoute

@Composable
fun MessagesScreen(nav: NavController) = Unit

@Composable
fun NoticeScreen(nav: NavController, route: NoticeRoute) = Unit

@Composable
fun ChatScreen(nav: NavController, route: ChatRoute) = Unit
