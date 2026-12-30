package com.github.mytv.bv.harness.mcp

import com.github.mytv.bv.harness.HarnessToolDefinition
import com.github.mytv.bv.harness.HarnessToolResult
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * 局域网 MCP 服务权限档位（支持热切换，无需重启服务）。
 */
@Serializable
enum class BvMcpPermission(val displayName: String, val summary: String) {
    @SerialName("read_only")
    READ_ONLY(
        displayName = "仅读",
        summary = "只允许公开查询与播放状态诊断（搜索、视频详情、播放快照、设置查询/预览、解码器、缓存统计）",
    ),

    @SerialName("control")
    CONTROL(
        displayName = "播放控制",
        summary = "在仅读基础上增加播放控制、打开视频详情与当前视频 CDN 测速",
    ),

    @SerialName("admin")
    ADMIN(
        displayName = "管理",
        summary = "在播放控制基础上增加设置写入/撤销、清理缓存、应用日志、观看历史与收藏/稍后再看读取（仍禁止 logcat）",
    ),
}

@Serializable
data class BvMcpConfig(
    val enabled: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val permission: BvMcpPermission = BvMcpPermission.CONTROL,
) {
    companion object {
        const val DEFAULT_PORT = 10594
    }
}

data class BvMcpStatus(
    val enabled: Boolean = false,
    val running: Boolean = false,
    val port: Int = BvMcpConfig.DEFAULT_PORT,
    val endpoints: List<String> = emptyList(),
    val permission: BvMcpPermission = BvMcpPermission.CONTROL,
    val token: String = "",
    val tokenPersisted: Boolean = true,
    val lastError: String = "",
)

/**
 * 由 UI 层注册的工具提供者，将 MCP 请求桥接到 myHarness 的现有工具实现。
 */
interface BvMcpToolProvider {
    fun listTools(permission: BvMcpPermission): List<HarnessToolDefinition>

    suspend fun callTool(
        name: String,
        arguments: JsonObject,
        permission: BvMcpPermission,
    ): HarnessToolResult
}
