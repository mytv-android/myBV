package com.github.mytv.bv.util

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

private val logger = KotlinLogging.logger("AppScope")

/** 应用级协程：离开页面后也要做完的事（撤销提示到期后的提交、写操作、离线缓存）。 */
val AppScope: CoroutineScope = CoroutineScope(
    SupervisorJob() + Dispatchers.Main.immediate +
        CoroutineExceptionHandler { _, e -> logger.error(e) { "Uncaught error in AppScope" } }
)
