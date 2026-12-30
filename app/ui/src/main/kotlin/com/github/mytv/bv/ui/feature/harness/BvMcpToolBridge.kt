package com.github.mytv.bv.ui.feature.harness

import com.github.mytv.bv.harness.HarnessAccess
import com.github.mytv.bv.harness.HarnessRedactor
import com.github.mytv.bv.harness.HarnessToolDefinition
import com.github.mytv.bv.harness.HarnessToolExecutor
import com.github.mytv.bv.harness.HarnessToolResult
import com.github.mytv.bv.harness.mcp.BvMcpPermission
import com.github.mytv.bv.harness.mcp.BvMcpToolProvider
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject

/**
 * 将 myHarness 的工具定义与执行器桥接到局域网 MCP Server。
 *
 * 权限策略：
 * - 始终禁用 `logs.logcat.capture`（避免通过局域网暴露系统级 logcat）。
 * - `READ_ONLY`：仅放行 `HarnessAccess.Public`。
 * - `CONTROL`：放行 `Public` + `Navigate` + `ActiveProbe`。
 * - `ADMIN`：放行除禁用清单外的全部工具（含 `Write` 与 `SensitiveRead`）。
 * - 控制、写操作与主动探测通过 [controlMutex] 串行执行，并加 15 秒超时保护。
 */
internal class BvMcpToolBridge(
    private val definitions: List<HarnessToolDefinition>,
    private val executor: HarnessToolExecutor,
) : BvMcpToolProvider {

    constructor(tools: HarnessTools) : this(tools.definitions, tools.executor)

    companion object {
        private const val TOOL_TIMEOUT_MS = 15_000L
        val FORBIDDEN_TOOLS: Set<String> = setOf(
            "logs.logcat.capture",
        )

        fun isToolAllowed(tool: HarnessToolDefinition, permission: BvMcpPermission): Boolean {
            if (tool.name in FORBIDDEN_TOOLS) return false
            return when (permission) {
                BvMcpPermission.READ_ONLY -> tool.access == HarnessAccess.Public
                BvMcpPermission.CONTROL -> tool.access in setOf(
                    HarnessAccess.Public,
                    HarnessAccess.Navigate,
                    HarnessAccess.ActiveProbe,
                )
                BvMcpPermission.ADMIN -> true
            }
        }
    }

    private val controlMutex = Mutex()

    override fun listTools(permission: BvMcpPermission): List<HarnessToolDefinition> =
        definitions.filter { isToolAllowed(it, permission) }

    override suspend fun callTool(
        name: String,
        arguments: JsonObject,
        permission: BvMcpPermission,
    ): HarnessToolResult {
        if (name in FORBIDDEN_TOOLS) {
            return HarnessToolResult("工具 $name 在局域网 MCP 模式下禁止调用。", isError = true)
        }
        val def = definitions.firstOrNull { it.name == name }
            ?: return HarnessToolResult("未知工具：$name", isError = true)
        if (!isToolAllowed(def, permission)) {
            return HarnessToolResult(
                "当前 MCP 权限档位（${permission.displayName}）不允许调用 $name。",
                isError = true,
            )
        }
        val needsLock = def.access in setOf(
            HarnessAccess.Navigate,
            HarnessAccess.Write,
            HarnessAccess.ActiveProbe,
        )
        return try {
            val raw = if (needsLock) {
                controlMutex.withLock {
                    withTimeout(TOOL_TIMEOUT_MS) { executor.execute(name, arguments) }
                }
            } else {
                withTimeout(TOOL_TIMEOUT_MS) { executor.execute(name, arguments) }
            }
            val cleaned = HarnessRedactor.clean(raw.content).text
            raw.copy(content = cleaned)
        } catch (_: TimeoutCancellationException) {
            HarnessToolResult("工具 $name 执行超时（>${TOOL_TIMEOUT_MS / 1000}s）。", isError = true)
        } catch (e: Throwable) {
            val msg = HarnessRedactor.clean(e.message ?: e.javaClass.simpleName).text
            HarnessToolResult(msg, isError = true)
        }
    }
}
