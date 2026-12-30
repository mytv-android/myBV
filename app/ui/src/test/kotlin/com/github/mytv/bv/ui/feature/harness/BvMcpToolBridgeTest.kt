package com.github.mytv.bv.ui.feature.harness

import com.github.mytv.bv.harness.HarnessAccess
import com.github.mytv.bv.harness.HarnessToolDefinition
import com.github.mytv.bv.harness.HarnessToolExecutor
import com.github.mytv.bv.harness.HarnessToolResult
import com.github.mytv.bv.harness.mcp.BvMcpPermission
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BvMcpToolBridgeTest {

    private val sampleDefinitions = listOf(
        HarnessToolDefinition("player.snapshot", "snapshot", JsonObject(emptyMap()), HarnessAccess.Public),
        HarnessToolDefinition("player.control", "control", JsonObject(emptyMap()), HarnessAccess.Navigate),
        HarnessToolDefinition("network.cdn.test", "cdn", JsonObject(emptyMap()), HarnessAccess.ActiveProbe),
        HarnessToolDefinition("settings.apply", "apply", JsonObject(emptyMap()), HarnessAccess.Write),
        HarnessToolDefinition("logs.app.query", "app logs", JsonObject(emptyMap()), HarnessAccess.SensitiveRead),
        HarnessToolDefinition("logs.logcat.capture", "logcat", JsonObject(emptyMap()), HarnessAccess.SensitiveRead),
    )

    private val bridge = BvMcpToolBridge(
        definitions = sampleDefinitions,
        executor = HarnessToolExecutor { name, _ -> HarnessToolResult("ok:$name") },
    )

    @Test
    fun `permission levels gate tools and always block logcat`() {
        val roNames = bridge.listTools(BvMcpPermission.READ_ONLY).map { it.name }
        assertEquals(listOf("player.snapshot"), roNames)

        val controlNames = bridge.listTools(BvMcpPermission.CONTROL).map { it.name }
        assertEquals(listOf("player.snapshot", "player.control", "network.cdn.test"), controlNames)

        val adminNames = bridge.listTools(BvMcpPermission.ADMIN).map { it.name }
        assertEquals(
            listOf("player.snapshot", "player.control", "network.cdn.test", "settings.apply", "logs.app.query"),
            adminNames,
        )
        assertFalse("logs.logcat.capture" in adminNames)
    }

    @Test
    fun `callTool blocks forbidden and insufficient permission tools`() = runBlocking {
        val logcat = bridge.callTool("logs.logcat.capture", JsonObject(emptyMap()), BvMcpPermission.ADMIN)
        assertTrue(logcat.isError)

        val writeInControl = bridge.callTool("settings.apply", JsonObject(emptyMap()), BvMcpPermission.CONTROL)
        assertTrue(writeInControl.isError)

        val writeInAdmin = bridge.callTool("settings.apply", JsonObject(emptyMap()), BvMcpPermission.ADMIN)
        assertFalse(writeInAdmin.isError)
        assertEquals("ok:settings.apply", writeInAdmin.content)
    }
}
