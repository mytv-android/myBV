package com.github.mytv.bv.network

import com.github.mytv.bv.util.LogCatcherUtil
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

object HttpServer {
    var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    @OptIn(DelicateCoroutinesApi::class)
    fun startServer() {
        GlobalScope.launch(Dispatchers.IO) {
            server = embeddedServer(CIO, port = 0) {
                homeModule()
                logsApiModule()
            }
            server?.start(wait = true)
        }
    }

    private fun Application.homeModule() {
        routing {
            get("/") {
                call.respondText(
                    """
                    <!doctype html><html lang="zh-CN"><meta charset="utf-8">
                    <meta name="viewport" content="width=device-width,initial-scale=1"><title>myBV</title>
                    <body style="font:16px/1.6 system-ui;margin:24px"><p>myBV 日志下载服务。</p>
                    <p>myBV 以 AGPL-3.0 发布，<a href="https://github.com/mytv-android/myBV">获取源代码</a>。</p></body></html>
                    """.trimIndent(),
                    ContentType.Text.Html,
                )
            }
        }
    }

    private fun Application.logsApiModule() {
        routing {
            get("/api/logs/{filename}") {
                val filename =
                    call.parameters["filename"] ?: return@get call.respondText(
                        text = "filename is null",
                        status = HttpStatusCode.NotFound
                    )
                LogCatcherUtil.updateLogFiles()
                val file = (LogCatcherUtil.crashFiles + LogCatcherUtil.manualFiles)
                    .find { it.name == filename } ?: return@get call.respondText(
                    text = "file not found",
                    status = HttpStatusCode.NotFound
                )
                call.response.header(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Attachment.withParameter(
                        ContentDisposition.Parameters.FileName,
                        file.name
                    ).toString()
                )
                call.respondFile(file)
            }
        }
    }
}