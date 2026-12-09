package com.example.agent

import com.example.browser.BrowserController
import com.example.data.prefs.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The agent loop: ask the brain for a step, check it against the safety policy, ask the user when
 * needed, run it, feed the result back. Stops on finish, on the step limit, on a repeated step,
 * or when the user presses stop.
 */
class AgentRunner(
    private val scope: CoroutineScope,
    private val brain: AgentBrain,
    private val toolbox: Toolbox,
    private val browser: BrowserController,
    private val nowText: () -> String
) {
    private val _log = MutableStateFlow<List<AgentLogEntry>>(emptyList())
    val log: StateFlow<List<AgentLogEntry>> = _log.asStateFlow()

    private val _status = MutableStateFlow<AgentStatus>(AgentStatus.Idle)
    val status: StateFlow<AgentStatus> = _status.asStateFlow()

    private val _pendingConfirm = MutableStateFlow<ConfirmRequest?>(null)
    val pendingConfirm: StateFlow<ConfirmRequest?> = _pendingConfirm.asStateFlow()

    private var job: Job? = null
    private var gate: CompletableDeferred<Boolean>? = null
    private var nextId = 1L

    val isRunning: Boolean get() = job?.isActive == true

    fun start(goal: String, language: AppLanguage, onDone: (AgentStatus) -> Unit) {
        if (isRunning || goal.isBlank()) return
        _log.value = emptyList()
        job = scope.launch {
            val result: AgentStatus = try {
                loop(goal.trim(), language)
            } catch (_: CancellationException) {
                AgentStatus.Stopped
            } catch (e: Exception) {
                add(LogKind.ERROR, e.message ?: e.javaClass.simpleName)
                AgentStatus.Failed(e.message ?: "error")
            }
            browser.setAgentControlled(false)
            _pendingConfirm.value = null
            gate = null
            _status.value = result
            onDone(result)
        }
    }

    fun stop() {
        if (!isRunning) return
        add(LogKind.WARNING, "Stopped by user.")
        gate?.complete(false)
        job?.cancel()
    }

    /** Called by the confirm dialog (tap) or by a spoken yes/no. */
    fun answerConfirmation(approved: Boolean) {
        gate?.complete(approved)
    }

    fun clearLog() {
        if (!isRunning) {
            _log.value = emptyList()
            _status.value = AgentStatus.Idle
        }
    }

    // ------------------------------------------------------------------ loop

    private suspend fun loop(goal: String, language: AppLanguage): AgentStatus {
        val system = AgentProtocol.systemPrompt(language, toolbox.describe(), nowText())
        val turns = ArrayList<AgentTurn>()
        turns += AgentTurn("user", "GOAL: $goal")
        add(LogKind.GOAL, goal)
        browser.setAgentControlled(true)

        var badReplies = 0
        var lastSignature = ""
        var repeats = 0

        for (step in 1..AgentProtocol.MAX_STEPS) {
            _status.value = AgentStatus.Running(goal, step)

            val raw = brain.next(system, turns)
            val call = AgentProtocol.parse(raw)
            if (call == null) {
                badReplies++
                if (badReplies >= 3) return AgentStatus.Failed("The AI did not follow the agent format.")
                turns += AgentTurn("model", raw.take(600))
                turns += AgentTurn(
                    "user",
                    "FORMAT ERROR. Reply with exactly one JSON object: " +
                        "{\"thought\":\"...\",\"tool\":\"...\",\"args\":{}}"
                )
                continue
            }

            if (call.thought.isNotBlank()) add(LogKind.THOUGHT, call.thought)

            if (call.tool == "finish") {
                val answer = call.args.optString("answer").ifBlank { call.thought }.ifBlank { "Done." }
                add(LogKind.FINAL, answer)
                return AgentStatus.Finished(answer)
            }

            val signature = call.tool + call.args.toString()
            repeats = if (signature == lastSignature) repeats + 1 else 0
            lastSignature = signature
            val allowedRepeats = if (call.tool == "browser_scroll") 5 else 2
            if (repeats >= allowedRepeats) {
                return AgentStatus.Failed("Stopped: the agent kept repeating the same step.")
            }

            add(LogKind.ACTION, describe(call))
            turns += AgentTurn("model", raw.take(900))

            val assessment = toolbox.assess(call)
            val confirm = assessment.confirm
            val observation: String = when {
                assessment.blocked != null -> {
                    add(LogKind.WARNING, "Blocked: ${assessment.blocked}")
                    "BLOCKED BY SAFETY POLICY: ${assessment.blocked}. " +
                        "Choose a different approach or finish and tell the user what they must do."
                }
                confirm != null && !askUser(confirm) -> {
                    add(LogKind.WARNING, "Denied: ${confirm.title}")
                    "USER DENIED this action. Do not retry it. Choose another approach or finish."
                }
                else -> {
                    val out = toolbox.execute(call)
                    add(
                        if (out.isError) LogKind.WARNING else LogKind.RESULT,
                        out.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(140)
                    )
                    out.text
                }
            }
            turns += AgentTurn("user", AgentProtocol.wrapObservation(observation))

            // Keep the transcript bounded: drop the oldest model/user pair after the goal.
            while (turns.size > 17) {
                turns.removeAt(1)
                turns.removeAt(1)
            }
        }
        return AgentStatus.Failed("Step limit reached (${AgentProtocol.MAX_STEPS}) before the goal was completed.")
    }

    private suspend fun askUser(c: ConfirmText): Boolean {
        val d = CompletableDeferred<Boolean>()
        gate = d
        _pendingConfirm.value = ConfirmRequest(nextId++, c.title, c.detail, c.risk)
        return try {
            // No answer within two minutes counts as "no".
            withTimeoutOrNull(120_000L) { d.await() } ?: false
        } finally {
            _pendingConfirm.value = null
            gate = null
        }
    }

    private fun describe(call: ToolCall): String {
        val args = call.args.toString()
        return if (args == "{}") call.tool else call.tool + " " + args.take(120)
    }

    private fun add(kind: LogKind, text: String) {
        _log.value = (_log.value + AgentLogEntry(nextId++, kind, text)).takeLast(80)
    }
}
