package com.github.mytv.bv.harness

import com.github.mytv.bv.harness.provider.HarnessProviderClient
import com.github.mytv.bv.util.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.annotation.Single

@Single
class HarnessController(
    val configStore: HarnessConfigStore,
    private val keys: HarnessKeyStore,
    private val sessionsStore: HarnessSessionStore,
    private val providers: HarnessProviderClient,
) {
    private val _sessions = MutableStateFlow<List<HarnessSession>>(emptyList())
    private val _currentId = MutableStateFlow("")
    private val _running = MutableStateFlow(false)
    private val _pendingApproval = MutableStateFlow<HarnessApprovalRequest?>(null)
    private val _error = MutableStateFlow("")
    private val sessionGrants = mutableSetOf<String>()
    private var approval: CompletableDeferred<Boolean>? = null
    private var approvalSessionId: String = ""
    private var job: Job? = null

    val sessions = _sessions.asStateFlow()
    val currentId = _currentId.asStateFlow()
    val running = _running.asStateFlow()
    val pendingApproval = _pendingApproval.asStateFlow()
    val error = _error.asStateFlow()
    val activeEndpoint = configStore.activeEndpoint
    val hasReadyEndpoint = configStore.hasReadyEndpoint
    val current: StateFlow<HarnessSession?> = combine(_sessions, _currentId) { sessions, id ->
        sessions.firstOrNull { it.id == id }
    }.stateIn(AppScope, SharingStarted.Eagerly, null)

    init {
        AppScope.launch {
            val saved = sessionsStore.load()
            val created = _sessions.value
            _sessions.value = (created + saved).distinctBy { it.id }
            if (_currentId.value.isEmpty()) {
                _currentId.value = created.firstOrNull()?.id ?: saved.firstOrNull()?.id.orEmpty()
            }
        }
    }

    fun newSession() {
        job?.cancel()
        val session = HarnessSession(selectedAgent = configStore.configState.value.selectedAgent)
        _sessions.value = listOf(session) + _sessions.value
        _currentId.value = session.id
        _error.value = ""
    }

    fun selectSession(id: String) {
        if (_running.value) return
        if (_sessions.value.any { it.id == id }) {
            _currentId.value = id
            _error.value = ""
        }
    }

    fun deleteSession(id: String) {
        if (id == _currentId.value) stop()
        _sessions.value = _sessions.value.filterNot { it.id == id }
        if (_currentId.value == id) _currentId.value = _sessions.value.firstOrNull()?.id.orEmpty()
        AppScope.launch { sessionsStore.delete(id) }
    }

    fun setAgent(agent: HarnessAgent) {
        updateCurrent { it.copy(selectedAgent = agent, routedAgent = agent, updatedAt = System.currentTimeMillis()) }
        AppScope.launch { configStore.setAgent(agent) }
    }

    fun clearError() { _error.value = "" }

    fun resetLocalData() {
        stop()
        _sessions.value = emptyList()
        _currentId.value = ""
        _error.value = ""
        sessionGrants.clear()
    }

    fun send(text: String, tools: List<HarnessToolDefinition>, executor: HarnessToolExecutor) {
        val prompt = text.trim()
        if (prompt.isEmpty() || _running.value) return
        val endpoint = configStore.activeState.value
        if (endpoint == null) {
            _error.value = "请先配置并启用一个 LLM 端点"
            return
        }
        val existing = _sessions.value.firstOrNull { it.id == _currentId.value }
            ?: HarnessSession(selectedAgent = configStore.configState.value.selectedAgent)
        // 自动路由只在每个用户回合开始时进行一次；后续工具轮沿用本回合选定的 Agent。
        val session = existing.copy(
            routedAgent = if (existing.selectedAgent == HarnessAgent.Auto) HarnessAgent.Auto else existing.selectedAgent,
            title = if (existing.turns.none { it.role == HarnessRole.User }) prompt.take(32) else existing.title,
            endpointId = endpoint.id,
            turns = existing.turns + HarnessTurn(role = HarnessRole.User, text = prompt),
            updatedAt = System.currentTimeMillis(),
        )
        upsert(session)
        _currentId.value = session.id
        _running.value = true
        _error.value = ""
        job = AppScope.launch {
            try {
                val apiKey = if (endpoint.provider.keyRequired) keys.get(endpoint.id) else ""
                if (endpoint.provider.keyRequired && apiKey.isEmpty()) {
                    throw HarnessException("API Key 不可用，请重新输入", "missing_key")
                }
                runLoop(session.id, endpoint, apiKey, tools, executor)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val message = HarnessRedactor.clean(error.message ?: error.javaClass.simpleName).text
                _error.value = message
                appendAssistantError(session.id, message)
            } finally {
                _pendingApproval.value?.let { pending -> updateCall(session.id, pending.callId) { it.copy(status = HarnessToolStatus.Denied) } }
                approval?.cancel()
                approval = null
                approvalSessionId = ""
                _pendingApproval.value = null
                _running.value = false
                _sessions.value.firstOrNull { it.id == session.id }?.let { sessionsStore.save(it) }
            }
        }
    }

    private suspend fun runLoop(
        sessionId: String,
        endpoint: HarnessEndpoint,
        apiKey: String,
        allTools: List<HarnessToolDefinition>,
        executor: HarnessToolExecutor,
    ) {
        repeat(12) {
            val session = _sessions.value.firstOrNull { it.id == sessionId } ?: return
            val agent = if (session.selectedAgent == HarnessAgent.Auto) session.routedAgent else session.selectedAgent
            val tools = HarnessAgents.toolsFor(agent, allTools)
            val assistant = HarnessTurn(role = HarnessRole.Assistant)
            updateSession(sessionId) { it.copy(turns = it.turns + assistant) }
            val ready = linkedMapOf<String, HarnessToolCall>()
            providers.stream(
                endpoint = endpoint,
                apiKey = apiKey,
                request = HarnessRequest(
                    endpoint = endpoint,
                    systemPrompt = HarnessAgents.systemPrompt(agent),
                    turns = _sessions.value.first { it.id == sessionId }.turns.dropLast(1),
                    tools = tools,
                ),
            ).collect { event ->
                when (event) {
                    HarnessStreamEvent.Started -> Unit
                    is HarnessStreamEvent.TextDelta -> updateTurn(sessionId, assistant.id) {
                        it.copy(text = it.text + event.text)
                    }
                    is HarnessStreamEvent.ReasoningDelta -> updateTurn(sessionId, assistant.id) {
                        it.copy(reasoning = it.reasoning + event.text)
                    }
                    is HarnessStreamEvent.ToolCallStarted -> updateTurn(sessionId, assistant.id) { turn ->
                        if (turn.toolCalls.any { it.id == event.id }) turn else turn.copy(
                            toolCalls = turn.toolCalls + HarnessToolCall(event.id, event.name)
                        )
                    }
                    is HarnessStreamEvent.ToolCallArgumentsDelta -> updateCall(assistant.id, event.id, sessionId) {
                        it.copy(arguments = it.arguments + event.delta)
                    }
                    is HarnessStreamEvent.ToolCallReady -> {
                        val call = HarnessToolCall(event.id, event.name, event.arguments)
                        ready[event.id] = call
                        updateTurn(sessionId, assistant.id) { turn ->
                            val existing = turn.toolCalls.indexOfFirst { it.id == event.id }
                            if (existing >= 0) turn.copy(toolCalls = turn.toolCalls.mapIndexed { index, item ->
                                if (index == existing) item.copy(name = event.name, arguments = event.arguments) else item
                            }) else turn.copy(toolCalls = turn.toolCalls + call)
                        }
                    }
                    is HarnessStreamEvent.Usage -> Unit
                    is HarnessStreamEvent.Finished -> Unit
                    is HarnessStreamEvent.Failed -> throw HarnessException(event.message, event.code)
                }
            }
            persist(sessionId)
            if (ready.isEmpty()) return
            ready.values.forEach { call -> executeCall(sessionId, assistant.id, call, tools, executor) }
            persist(sessionId)
        }
        throw HarnessException("本轮工具调用已达到 12 次上限，请缩小任务后重试", "loop_limit")
    }

    private suspend fun executeCall(
        sessionId: String,
        assistantId: String,
        call: HarnessToolCall,
        tools: List<HarnessToolDefinition>,
        executor: HarnessToolExecutor,
    ) {
        if (call.name == HarnessAgents.SelectTool) {
            val selected = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(call.arguments).jsonObject["agent"]?.jsonPrimitive?.content
                    ?.let(HarnessAgents::agentFromId)
            }.getOrNull()
            val ok = selected != null && selected != HarnessAgent.Auto
            val result = if (ok && selected != null) {
                updateSession(sessionId) { it.copy(routedAgent = selected) }
                "已切换到 ${selected.displayName}（${selected.id}）"
            } else "无法选择该 Agent，请使用 app-guide"
            finishCall(sessionId, assistantId, call, HarnessToolResult(result, !ok))
            return
        }
        val tool = tools.firstOrNull { it.name == call.name }
        if (tool == null) {
            finishCall(sessionId, assistantId, call, HarnessToolResult("当前 Agent 不允许调用 ${call.name}", true))
            return
        }
        val args = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(call.arguments.ifBlank { "{}" }) as? JsonObject
        }.getOrNull()
        if (args == null) {
            finishCall(sessionId, assistantId, call, HarnessToolResult("工具参数不是有效 JSON 对象", true))
            return
        }
        if (tool.access != HarnessAccess.Public && !hasSessionGrant(sessionId, tool)) {
            updateCall(assistantId, call.id, sessionId) { it.copy(status = HarnessToolStatus.WaitingApproval) }
            val allowed = waitForApproval(HarnessApprovalRequest(tool = tool, arguments = args, callId = call.id), sessionId)
            if (!allowed) {
                finishCall(sessionId, assistantId, call, HarnessToolResult("用户拒绝了本次操作", true), HarnessToolStatus.Denied)
                return
            }
        }
        updateCall(assistantId, call.id, sessionId) { it.copy(status = HarnessToolStatus.Running) }
        val result = try {
            executor.execute(call.name, args)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            HarnessToolResult(error.message ?: error.javaClass.simpleName, true)
        }
        val cleaned = HarnessRedactor.clean(result.content)
        finishCall(
            sessionId, assistantId, call,
            result.copy(content = cleaned.text),
            if (result.isError) HarnessToolStatus.Failed else HarnessToolStatus.Done,
        )
    }

    private suspend fun waitForApproval(request: HarnessApprovalRequest, sessionId: String): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        approval = deferred
        approvalSessionId = sessionId
        _pendingApproval.value = request
        return try { deferred.await() } finally {
            _pendingApproval.compareAndSet(request, null)
            if (approval === deferred) approval = null
        }
    }

    fun respondApproval(allow: Boolean, rememberForSession: Boolean = false) {
        val request = _pendingApproval.value ?: return
        if (allow && rememberForSession && canRemember(request.tool)) {
            sessionGrants += "${approvalSessionId.ifEmpty { _currentId.value }}:${request.tool.name.substringBefore('.')}"
        }
        approval?.complete(allow)
    }

    private fun canRemember(tool: HarnessToolDefinition): Boolean = tool.access in setOf(
        HarnessAccess.SensitiveRead, HarnessAccess.ActiveProbe,
    ) || tool.name == "player.control"

    private fun hasSessionGrant(sessionId: String, tool: HarnessToolDefinition): Boolean =
        canRemember(tool) && "$sessionId:${tool.name.substringBefore('.')}" in sessionGrants

    private fun finishCall(
        sessionId: String,
        assistantId: String,
        call: HarnessToolCall,
        result: HarnessToolResult,
        status: HarnessToolStatus = if (result.isError) HarnessToolStatus.Failed else HarnessToolStatus.Done,
    ) {
        updateCall(assistantId, call.id, sessionId) { it.copy(status = status, result = result.content) }
        updateSession(sessionId) {
            it.copy(turns = it.turns + HarnessTurn(
                role = HarnessRole.Tool,
                toolCallId = call.id,
                toolName = call.name,
                toolResult = result.content,
                error = result.isError,
            ))
        }
    }

    private fun appendAssistantError(sessionId: String, message: String) {
        val session = _sessions.value.firstOrNull { it.id == sessionId } ?: return
        val last = session.turns.lastOrNull()
        if (last?.role == HarnessRole.Assistant && last.text.isBlank() && last.toolCalls.isEmpty()) {
            updateTurn(sessionId, last.id) { it.copy(text = "请求失败：$message", error = true) }
        } else {
            updateSession(sessionId) { it.copy(turns = it.turns + HarnessTurn(role = HarnessRole.Assistant, text = "请求失败：$message", error = true)) }
        }
    }

    fun stop() {
        job?.cancel()
        approval?.complete(false)
        _pendingApproval.value = null
        _running.value = false
    }

    private fun updateCurrent(transform: (HarnessSession) -> HarnessSession) {
        updateSession(_currentId.value, transform)
    }

    private fun updateSession(id: String, transform: (HarnessSession) -> HarnessSession) {
        _sessions.value = _sessions.value.map { if (it.id == id) transform(it).copy(updatedAt = System.currentTimeMillis()) else it }
    }

    private fun updateTurn(sessionId: String, turnId: String, transform: (HarnessTurn) -> HarnessTurn) {
        updateSession(sessionId) { session ->
            session.copy(turns = session.turns.map { if (it.id == turnId) transform(it) else it })
        }
    }

    private fun updateCall(turnId: String, callId: String, sessionId: String, transform: (HarnessToolCall) -> HarnessToolCall) {
        updateTurn(sessionId, turnId) { turn ->
            turn.copy(toolCalls = turn.toolCalls.map { if (it.id == callId) transform(it) else it })
        }
    }

    private fun updateCall(sessionId: String, callId: String, transform: (HarnessToolCall) -> HarnessToolCall) {
        updateSession(sessionId) { session ->
            session.copy(turns = session.turns.map { turn ->
                turn.copy(toolCalls = turn.toolCalls.map { if (it.id == callId) transform(it) else it })
            })
        }
    }

    private fun upsert(session: HarnessSession) {
        _sessions.value = listOf(session) + _sessions.value.filterNot { it.id == session.id }
    }

    private suspend fun persist(id: String) {
        _sessions.value.firstOrNull { it.id == id }?.let { sessionsStore.save(it) }
    }
}
