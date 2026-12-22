package com.github.mytv.bv.harness

import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarnessAgentsTest {
    private val tools = listOf(
        HarnessToolDefinition("settings.apply", "", JsonObject(emptyMap()), HarnessAccess.Write),
        HarnessToolDefinition("search.videos", "", JsonObject(emptyMap())),
        HarnessToolDefinition("logs.logcat.capture", "", JsonObject(emptyMap()), HarnessAccess.SensitiveRead),
    )

    @Test
    fun `auto mode offers router and all tools`() {
        val selected = HarnessAgents.toolsFor(HarnessAgent.Auto, tools)
        assertEquals(4, selected.size)
        assertTrue(selected.any { it.name == HarnessAgents.SelectTool })
    }

    @Test
    fun `video scout cannot write settings or read logs`() {
        val selected = HarnessAgents.toolsFor(HarnessAgent.VideoScout, tools).map { it.name }
        assertEquals(listOf("search.videos"), selected)
        assertFalse("settings.apply" in selected)
        assertFalse("logs.logcat.capture" in selected)
    }

    @Test
    fun `prompt keeps tool content untrusted`() {
        HarnessAgent.entries.forEach {
            assertTrue(HarnessAgents.systemPrompt(it).contains("不可信数据"))
        }
    }
}
