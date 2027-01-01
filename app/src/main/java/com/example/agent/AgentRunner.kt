package com.example.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import com.example.ai.GeminiAgentPlanner
import com.example.data.AgentSettings
import com.example.data.ScreenPilotRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "AgentRunner"
private const val SERVICE_BIND_WAIT_MS = 2500L
private const val SERVICE_POLL_INTERVAL_MS = 150L

class AgentRunner(
    private val context: Context,
    private val planner: GeminiAgentPlanner,
    private val repository: ScreenPilotRepository,
    private val scope: CoroutineScope,
    private val onDirectModelAutoSelected: (String) -> Unit = {},
    private val onSpeakReply: (text: String, settings: AgentSettings, priority: Boolean) -> Unit = { _, _, _ -> },
    private val onMemoryDiscovered: (category: String, content: String) -> Unit = { _, _ -> },
    private val onScheduleDiscovered: (ScheduledTaskRequest) -> Unit = {},
    private val onTaskFinished: (goal: String, status: String, summary: String, stepCount: Int) -> Unit = { _, _, _, _ -> }
) {
    private val _state = MutableStateFlow(AgentRunState())
    val state: StateFlow<AgentRunState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    @Volatile
    private var currentRunId: Long = 0L

    fun startTask(
        goal: String,
        settings: AgentSettings,
        isPlanOnly: Boolean,
        isScheduledTrigger: Boolean = false
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        stop(saveIfRunning = false)
        val runId = ++currentRunId

        activeJob = scope.launch {
            repository.logConversationMessage(
                role = if (isScheduledTrigger) "EVENT" else "USER",
                text = if (isScheduledTrigger) "Scheduled task started: $cleanGoal" else cleanGoal,
                relatedStatus = if (isScheduledTrigger) "SCHEDULED" else null
            )
            if (isPlanOnly) {
                runPlanPreview(runId, cleanGoal, settings, ScreenPilotAccessibilityService.instance)
            } else {
                val service = awaitAccessibilityService(cleanGoal)
                if (runId != currentRunId) return@launch
                if (service == null) {
                    _state.value = AgentRunState(
                        status = AgentRunStatus.FAILED,
                        goal = cleanGoal,
                        isPlanOnly = false,
                        isUnlimitedSteps = settings.runUntilDone,
                        errorMessage = "Enable ScreenPilot AI Agent in Android Accessibility Settings to control your screen, or switch to Plan mode to preview Gemini's first step."
                    )
                    return@launch
                }
                runLiveLoop(runId, cleanGoal, settings, service)
            }
        }
    }

    private suspend fun awaitAccessibilityService(goal: String): ScreenPilotAccessibilityService? {
        ScreenPilotAccessibilityService.instance?.let { return it }
        if (!ScreenPilotAccessibilityService.isEnabledInSettings(context)) {
            return null
        }
        // When returning from Settings, Android may take a brief moment to bind the service.
        _state.value = AgentRunState(
            status = AgentRunStatus.OBSERVING,
            goal = goal,
            currentActionLabel = "Connecting to Accessibility Service..."
        )
        var elapsed = 0L
        while (elapsed < SERVICE_BIND_WAIT_MS) {
            delay(SERVICE_POLL_INTERVAL_MS)
            elapsed += SERVICE_POLL_INTERVAL_MS
            ScreenPilotAccessibilityService.instance?.let { return it }
        }
        return null
    }

    fun respondToConfirmation(approved: Boolean) {
        confirmDeferred?.complete(approved)
    }

    fun stop(saveIfRunning: Boolean = true) {
        currentRunId++
        confirmDeferred?.cancel()
        confirmDeferred = null
        val previous = _state.value
        activeJob?.cancel()
        activeJob = null
        if (saveIfRunning) {
            ScreenPilotAccessibilityService.instance?.hideOverlay()
        }

        if (saveIfRunning && previous.isActive) {
            val updated = previous.copy(
                status = AgentRunStatus.STOPPED,
                summary = "Stopped by user after ${previous.steps.size} step(s).",
                pendingQuestion = null,
                pendingAction = null
            )
            _state.value = updated
            scope.launch {
                repository.saveTaskRun(
                    goal = updated.goal,
                    status = updated.status.name,
                    isPlanOnly = updated.isPlanOnly,
                    modelUsed = updated.modelUsed,
                    summary = updated.summary,
                    steps = updated.steps
                )
                repository.logConversationMessage(
                    role = "EVENT",
                    text = "Stopped task \"${updated.goal.take(60)}\" after ${updated.steps.size} step(s).",
                    relatedStatus = "STOPPED"
                )
            }
        }
    }

    fun clearBanner() {
        if (!_state.value.isActive) {
            _state.value = AgentRunState()
        }
    }

    private suspend fun runPlanPreview(
        runId: Long,
        goal: String,
        settings: AgentSettings,
        service: ScreenPilotAccessibilityService?
    ) {
        if (runId != currentRunId) return
        _state.value = AgentRunState(
            status = AgentRunStatus.THINKING,
            goal = goal,
            isPlanOnly = true,
            currentStep = 1,
            maxSteps = 1,
            isUnlimitedSteps = false,
            modelUsed = settings.selectedModel.displayName
        )

        try {
            val snapshot = if (service != null) {
                service.captureScreenSnapshot(includeScreenshot = false)
            } else {
                buildContextOnlySnapshot()
            }

            val fullContext = repository.buildFullContextForPrompt(goal)
            val decision = planner.planNextStep(
                goal = goal,
                snapshot = snapshot,
                history = emptyList(),
                settings = settings,
                isPlanPreview = true,
                memoriesContext = fullContext,
                onModelSwitched = { newModelId, _ ->
                    onDirectModelAutoSelected(newModelId)
                }
            )
            handleSideEffects(decision)

            val stepLog = AgentStepLog(
                stepNumber = 1,
                thought = decision.thought,
                actionType = decision.rawActionType,
                actionLabel = decision.action.label,
                resultMessage = "Preview only — enable Accessibility to execute on screen.",
                success = true,
                modelUsed = decision.modelUsed
            )

            val replyText = decision.reply.ifBlank { decision.action.label }
            val summary = if (decision.action is AgentAction.Done) {
                decision.action.summary
            } else {
                "Next step: ${decision.action.label} — ${decision.thought}"
            }
            _state.value = AgentRunState(
                status = AgentRunStatus.COMPLETED,
                goal = goal,
                isPlanOnly = true,
                currentStep = 1,
                maxSteps = 1,
                activePackage = snapshot.packageName,
                currentThought = decision.thought,
                currentActionLabel = decision.action.label,
                summary = summary,
                assistantReply = replyText,
                assistantMood = decision.mood,
                steps = listOf(stepLog),
                modelUsed = decision.modelUsed
            )
            onSpeakReply(replyText, settings, true)

            repository.saveTaskRun(
                goal = goal,
                status = AgentRunStatus.COMPLETED.name,
                isPlanOnly = true,
                modelUsed = decision.modelUsed,
                summary = summary,
                steps = listOf(stepLog)
            )
            repository.logConversationMessage(
                role = "ASSISTANT",
                text = replyText,
                mood = decision.mood.name,
                relatedStatus = AgentRunStatus.COMPLETED.name
            )
            onTaskFinished(goal, AgentRunStatus.COMPLETED.name, replyText, 1)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Plan preview failed: type=${e.javaClass.simpleName}, cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message}",
                e
            )
            val errMsg = GeminiAgentPlanner.describeError(e)
            _state.value = _state.value.copy(
                status = AgentRunStatus.FAILED,
                errorMessage = errMsg,
                summary = errMsg
            )
            onSpeakReply(errMsg, settings, true)
            repository.saveTaskRun(
                goal = goal,
                status = AgentRunStatus.FAILED.name,
                isPlanOnly = true,
                modelUsed = settings.selectedModel.displayName,
                summary = errMsg,
                steps = emptyList()
            )
            repository.logConversationMessage(
                role = "ASSISTANT",
                text = errMsg,
                relatedStatus = AgentRunStatus.FAILED.name
            )
            onTaskFinished(goal, AgentRunStatus.FAILED.name, errMsg, 0)
        }
    }

    private suspend fun runLiveLoop(
        runId: Long,
        goal: String,
        settings: AgentSettings,
        service: ScreenPilotAccessibilityService
    ) {
        val steps = mutableListOf<AgentStepLog>()
        var lastModelUsed = settings.selectedModel.displayName
        var lastActionPackage = ""
        var lastActionLabel = ""
        var lastTappedSwitchOnPermissionPage = false
        var lastTapX = -1
        var lastTapY = -1
        var lastScreenSig = ""
        var sameScreenCount = 0
        var retriedColdStart = false

        if (settings.showFloatingOverlay) {
            service.showOverlay(
                status = "ScreenPilot Active",
                stepLabel = "Starting task...",
                onStop = { stop() }
            )
        }

        _state.value = AgentRunState(
            status = AgentRunStatus.OBSERVING,
            goal = goal,
            isPlanOnly = false,
            currentStep = 0,
            maxSteps = settings.maxSteps,
            isUnlimitedSteps = settings.runUntilDone,
            modelUsed = lastModelUsed
        )

        try {
            var stepIndex = 0
            while (currentCoroutineContext().isActive &&
                runId == currentRunId &&
                (settings.runUntilDone || stepIndex < settings.maxSteps)
            ) {
                stepIndex++
                val stepBadge = formatStepBadge(stepIndex, settings)

                // 1. Observe current screen
                _state.value = _state.value.copy(
                    status = AgentRunStatus.OBSERVING,
                    currentStep = stepIndex,
                    currentActionLabel = "Reading screen..."
                )
                if (settings.showFloatingOverlay) {
                    service.updateOverlay("Reading screen", stepBadge)
                }

                val snapshot = service.captureScreenSnapshot(
                    includeScreenshot = settings.visionEnabled || settings.usingLocal
                )

                val isPermissionGrantPage = isPermissionGrantSubPage(snapshot)
                val hasEnabledToggle = snapshot.elements.any {
                    it.isToggleLike && (it.isChecked || it.stateDescription.equals("On", ignoreCase = true))
                }
                val goalAsksForPermissionPage = goal.lowercase().let { g ->
                    "all files" in g || "unknown apps" in g || "permission" in g || "settings" in g
                }

                // Deterministic guard: if we just enabled a single-permission Settings toggle
                // and it is now ON, immediately press Back so we never toggle it back OFF.
                if (lastTappedSwitchOnPermissionPage &&
                    isPermissionGrantPage &&
                    hasEnabledToggle &&
                    !goalAsksForPermissionPage
                ) {
                    lastTappedSwitchOnPermissionPage = false
                    lastActionPackage = snapshot.packageName
                    lastActionLabel = "Press back"
                    lastTapX = -1
                    lastTapY = -1

                    _state.value = _state.value.copy(
                        status = AgentRunStatus.ACTING,
                        activePackage = snapshot.packageName,
                        currentThought = "Permission is enabled; returning to previous app.",
                        currentActionLabel = "Press back"
                    )
                    if (settings.showFloatingOverlay) {
                        service.updateOverlay("Permission enabled → Back", stepBadge)
                    }
                    val backResult = service.executeAction(
                        AgentAction.Global(SystemGlobalAction.BACK, label = "Press back")
                    )
                    steps.add(
                        AgentStepLog(
                            stepNumber = stepIndex,
                            thought = "Permission toggle is already ON — returning to previous app to continue.",
                            actionType = "global",
                            actionLabel = "Press back",
                            resultMessage = backResult.message,
                            success = backResult.success,
                            modelUsed = "ScreenPilot guard"
                        )
                    )
                    _state.value = _state.value.copy(steps = steps.toList())
                    delay(settings.stepDelayMs)
                    continue
                }

                val currentSig = snapshot.screenSignature()
                if (currentSig == lastScreenSig && lastActionPackage == snapshot.packageName) {
                    sameScreenCount++
                } else {
                    lastScreenSig = currentSig
                    sameScreenCount = 0
                }

                val loopWarning = buildLoopWarning(
                    snapshot = snapshot,
                    isPermissionGrantPage = isPermissionGrantPage,
                    hasEnabledToggle = hasEnabledToggle,
                    lastActionPackage = lastActionPackage,
                    lastActionLabel = lastActionLabel,
                    lastTappedSwitchOnPermissionPage = lastTappedSwitchOnPermissionPage,
                    sameScreenCount = sameScreenCount
                )

                // 2. Think via Gemini
                _state.value = _state.value.copy(
                    status = AgentRunStatus.THINKING,
                    activePackage = snapshot.packageName,
                    assistantMood = AssistantMood.LISTENING,
                    currentActionLabel = if (settings.usingLocal) "Thinking offline (slow)..." else "Asking Gemini..."
                )
                if (settings.showFloatingOverlay) {
                    service.updateOverlay("Thinking...", stepBadge)
                }

                var activeSettings = settings
                val fullContext = repository.buildFullContextForPrompt(goal)
                val rawDecision = try {
                    planner.planNextStep(
                        goal = goal,
                        snapshot = snapshot,
                        history = steps,
                        settings = activeSettings,
                        isPlanPreview = false,
                        loopWarning = loopWarning,
                        memoriesContext = fullContext,
                        onModelSwitched = { newModelId, reason ->
                            activeSettings = activeSettings.copy(selectedDirectModelId = newModelId)
                            onDirectModelAutoSelected(newModelId)
                            _state.value = _state.value.copy(
                                currentThought = "Switched to $newModelId ($reason).",
                                modelUsed = newModelId
                            )
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (stepIndex == 1 && !retriedColdStart && isColdStartRetryable(e)) {
                        retriedColdStart = true
                        Log.w(TAG, "Cold-start Step 1 failure; retrying once automatically", e)
                        delay(700L)
                        currentCoroutineContext().ensureActive()
                        if (runId != currentRunId) return
                        planner.planNextStep(
                            goal = goal,
                            snapshot = service.captureScreenSnapshot(
                                includeScreenshot = settings.visionEnabled || settings.usingLocal
                            ),
                            history = steps,
                            settings = activeSettings,
                            isPlanPreview = false,
                            loopWarning = loopWarning,
                            memoriesContext = fullContext,
                            onModelSwitched = { newModelId, _ ->
                                onDirectModelAutoSelected(newModelId)
                            }
                        )
                    } else {
                        throw e
                    }
                }
                if (runId != currentRunId) return
                lastModelUsed = rawDecision.modelUsed
                handleSideEffects(rawDecision)

                // Secondary guard: if Gemini still tries to tap the exact same toggle/spot
                // while a permission grant switch is already ON, redirect to Back instead.
                val decision = if (isPermissionGrantPage &&
                    hasEnabledToggle &&
                    rawDecision.action is AgentAction.Tap &&
                    isSameTapAsLast(rawDecision.action, snapshot.packageName, lastActionPackage, lastActionLabel, lastTapX, lastTapY)
                ) {
                    rawDecision.copy(
                        thought = "Permission is already enabled; pressing Back instead of toggling it off.",
                        action = AgentAction.Global(SystemGlobalAction.BACK, label = "Press back"),
                        isSensitive = false,
                        rawActionType = "global"
                    )
                } else {
                    rawDecision
                }

                // 3. Handle Done
                if (decision.action is AgentAction.Done) {
                    val replyText = decision.reply.ifBlank { decision.action.summary }
                    val doneLog = AgentStepLog(
                        stepNumber = stepIndex,
                        thought = decision.thought,
                        actionType = "done",
                        actionLabel = "Done",
                        resultMessage = decision.action.summary,
                        success = true,
                        modelUsed = decision.modelUsed
                    )
                    steps.add(doneLog)
                    service.hideOverlay()
                    val finished = _state.value.copy(
                        status = AgentRunStatus.COMPLETED,
                        currentStep = stepIndex,
                        currentThought = decision.thought,
                        currentActionLabel = "Completed",
                        summary = decision.action.summary,
                        assistantReply = replyText,
                        assistantMood = if (decision.mood == AssistantMood.HAPPY) AssistantMood.PROUD else decision.mood,
                        steps = steps.toList(),
                        modelUsed = decision.modelUsed
                    )
                    _state.value = finished
                    onSpeakReply(replyText, activeSettings, true)
                    repository.saveTaskRun(
                        goal = goal,
                        status = AgentRunStatus.COMPLETED.name,
                        isPlanOnly = false,
                        modelUsed = decision.modelUsed,
                        summary = decision.action.summary,
                        steps = steps
                    )
                    repository.logConversationMessage(
                        role = "ASSISTANT",
                        text = replyText,
                        mood = finished.assistantMood.name,
                        relatedStatus = AgentRunStatus.COMPLETED.name
                    )
                    onTaskFinished(goal, AgentRunStatus.COMPLETED.name, decision.action.summary, steps.size)
                    return
                }

                // 4. Handle Sensitive Confirmation or AskUser
                val fileQuestion = service.fileApprovalQuestion(decision.action)
                val needsConfirmation = decision.action is AgentAction.AskUser || fileQuestion != null ||
                    ((settings.confirmSensitiveActions || settings.usingLocal) && decision.isSensitive)

                if (needsConfirmation) {
                    val question = when (val a = decision.action) {
                        is AgentAction.AskUser -> a.question
                        else -> fileQuestion ?: "ScreenPilot wants to \"${decision.action.label}\". Proceed?"
                    }
                    val deferred = CompletableDeferred<Boolean>()
                    confirmDeferred = deferred

                    _state.value = _state.value.copy(
                        status = AgentRunStatus.AWAITING_CONFIRM,
                        currentThought = decision.thought,
                        currentActionLabel = decision.action.label,
                        assistantReply = decision.reply.ifBlank { question },
                        assistantMood = AssistantMood.LISTENING,
                        pendingQuestion = question,
                        pendingAction = decision.action,
                        modelUsed = decision.modelUsed
                    )
                    onSpeakReply(question, activeSettings, true)
                    if (settings.showFloatingOverlay) {
                        service.updateOverlay("Needs confirmation", "Open ScreenPilot")
                    }

                    val approved = deferred.await()
                    confirmDeferred = null
                    _state.value = _state.value.copy(
                        pendingQuestion = null,
                        pendingAction = null
                    )

                    if (!approved) {
                        val cancelSummary = "Cancelled before: ${decision.action.label}"
                        steps.add(
                            AgentStepLog(
                                stepNumber = stepIndex,
                                thought = decision.thought,
                                actionType = decision.rawActionType,
                                actionLabel = decision.action.label,
                                resultMessage = "Cancelled by user",
                                success = false,
                                modelUsed = decision.modelUsed
                            )
                        )
                        service.hideOverlay()
                        _state.value = _state.value.copy(
                            status = AgentRunStatus.STOPPED,
                            summary = cancelSummary,
                            steps = steps.toList()
                        )
                        repository.saveTaskRun(
                            goal = goal,
                            status = AgentRunStatus.STOPPED.name,
                            isPlanOnly = false,
                            modelUsed = decision.modelUsed,
                            summary = cancelSummary,
                            steps = steps
                        )
                        return
                    }

                    if (decision.action is AgentAction.AskUser) {
                        steps.add(
                            AgentStepLog(
                                stepNumber = stepIndex,
                                thought = decision.thought,
                                actionType = "ask_user",
                                actionLabel = "Confirmed by user",
                                resultMessage = question,
                                success = true,
                                modelUsed = decision.modelUsed
                            )
                        )
                        _state.value = _state.value.copy(steps = steps.toList())
                        delay(settings.stepDelayMs)
                        continue
                    }
                }

                // 5. Execute real Accessibility Action
                val stepReply = decision.reply.ifBlank { _state.value.assistantReply }
                _state.value = _state.value.copy(
                    status = AgentRunStatus.ACTING,
                    currentThought = decision.thought,
                    currentActionLabel = decision.action.label,
                    assistantReply = stepReply,
                    assistantMood = decision.mood,
                    modelUsed = decision.modelUsed
                )
                if (decision.reply.isNotBlank() && (stepIndex == 1 || activeSettings.speakProgressSteps)) {
                    onSpeakReply(decision.reply, activeSettings, stepIndex == 1)
                }
                if (settings.showFloatingOverlay) {
                    service.updateOverlay(decision.action.label, stepBadge)
                }

                // Approving happens inside ScreenPilot, so go back to the app and make
                // sure the same thing is still under the finger before tapping.
                val lostTarget = needsConfirmation && decision.action is AgentAction.Tap &&
                    !returnToTarget(service, snapshot, decision.action)

                val execResult = if (lostTarget) {
                    ActionExecutionResult(false, "Screen changed after approval, so nothing was tapped")
                } else if (decision.action is AgentAction.Wait) {
                    delay(decision.action.durationMs.coerceIn(400L, 4000L))
                    ActionExecutionResult(true, "Waited ${decision.action.durationMs}ms")
                } else if (decision.action is AgentAction.FileTask) {
                    // Reaching this point with a file question means the user approved it above.
                    service.executeFile(decision.action, approved = fileQuestion != null)
                } else {
                    service.executeAction(decision.action)
                }

                val tapAction = decision.action as? AgentAction.Tap
                val isNavBackTap = tapAction != null && (
                    tapAction.label.contains("navigate up", ignoreCase = true) ||
                        tapAction.label.contains("back", ignoreCase = true)
                    )
                // File work does not change the screen, so it must not trip the loop guard.
                lastActionPackage = if (decision.action is AgentAction.FileTask) "" else snapshot.packageName
                lastActionLabel = decision.action.label
                lastTapX = tapAction?.x ?: -1
                lastTapY = tapAction?.y ?: -1
                lastTappedSwitchOnPermissionPage = execResult.success &&
                    isPermissionGrantPage &&
                    tapAction != null &&
                    !isNavBackTap

                steps.add(
                    AgentStepLog(
                        stepNumber = stepIndex,
                        thought = decision.thought,
                        actionType = decision.rawActionType,
                        actionLabel = decision.action.label,
                        resultMessage = execResult.message,
                        success = execResult.success,
                        modelUsed = decision.modelUsed
                    )
                )
                _state.value = _state.value.copy(steps = steps.toList())

                val settleMs = when (decision.action) {
                    is AgentAction.LaunchApp -> maxOf(settings.stepDelayMs, 1750L)
                    is AgentAction.TypeText -> maxOf(settings.stepDelayMs, 1100L)
                    is AgentAction.Scroll, is AgentAction.Swipe -> maxOf(settings.stepDelayMs, 1000L)
                    else -> settings.stepDelayMs
                }
                delay(settleMs)
            }

            if (runId != currentRunId) return

            if (!settings.runUntilDone) {
                service.hideOverlay()
                val maxMsg = "Reached max step limit (${settings.maxSteps} steps)."
                _state.value = _state.value.copy(
                    status = AgentRunStatus.COMPLETED,
                    summary = maxMsg,
                    steps = steps.toList(),
                    modelUsed = lastModelUsed
                )
                repository.saveTaskRun(
                    goal = goal,
                    status = AgentRunStatus.COMPLETED.name,
                    isPlanOnly = false,
                    modelUsed = lastModelUsed,
                    summary = maxMsg,
                    steps = steps
                )
            }
        } catch (e: CancellationException) {
            if (runId == currentRunId) {
                service.hideOverlay()
            }
            throw e
        } catch (e: Exception) {
            if (runId != currentRunId) return
            Log.e(
                TAG,
                "Agent loop failed: type=${e.javaClass.simpleName}, cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message}",
                e
            )
            service.hideOverlay()
            val errMsg = GeminiAgentPlanner.describeError(e)
            _state.value = _state.value.copy(
                status = AgentRunStatus.FAILED,
                errorMessage = errMsg,
                summary = errMsg,
                steps = steps.toList(),
                modelUsed = lastModelUsed
            )
            onSpeakReply(errMsg, settings, true)
            repository.saveTaskRun(
                goal = goal,
                status = AgentRunStatus.FAILED.name,
                isPlanOnly = false,
                modelUsed = lastModelUsed,
                summary = errMsg,
                steps = steps
            )
            repository.logConversationMessage(
                role = "ASSISTANT",
                text = errMsg,
                relatedStatus = AgentRunStatus.FAILED.name
            )
            onTaskFinished(goal, AgentRunStatus.FAILED.name, errMsg, steps.size)
        }
    }

    private suspend fun returnToTarget(
        service: ScreenPilotAccessibilityService,
        before: ScreenSnapshot,
        tap: AgentAction.Tap
    ): Boolean {
        fun labelsAt(snapshot: ScreenSnapshot) = snapshot.elements
            .filter { tap.x in it.left..it.right && tap.y in it.top..it.bottom }
            .map { it.text + "|" + it.contentDesc }

        var now = service.captureScreenSnapshot(includeScreenshot = false)
        if (now.packageName != before.packageName) {
            val intent = context.packageManager.getLaunchIntentForPackage(before.packageName)
                ?: return false
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(1800L)
            now = service.captureScreenSnapshot(includeScreenshot = false)
        }
        return now.packageName == before.packageName && labelsAt(now) == labelsAt(before)
    }

    private fun handleSideEffects(decision: PlannerDecision) {
        decision.memoryToSave?.let { note ->
            if (note.isNotBlank()) {
                onMemoryDiscovered(decision.memoryCategory, note)
            }
        }
        decision.scheduleRequest?.let { req ->
            onScheduleDiscovered(req)
        }
    }

    private fun formatStepBadge(stepIndex: Int, settings: AgentSettings): String {
        return if (settings.runUntilDone) {
            "Step $stepIndex"
        } else {
            "Step $stepIndex / ${settings.maxSteps}"
        }
    }

    private fun isColdStartRetryable(e: Exception): Boolean {
        val text = buildString {
            append(e.message.orEmpty())
            append(' ')
            append(e.cause?.message.orEmpty())
        }.lowercase()
        val nonRetryable = listOf(
            "app check", "attestation", "403", "401", "400",
            "invalid argument", "invalid gemini api key", "api_key_invalid", "unknownhost"
        )
        return nonRetryable.none { it in text }
    }

    private fun buildContextOnlySnapshot(): ScreenSnapshot {
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        if (display != null) {
            display.getRealMetrics(metrics)
        } else {
            metrics.setTo(context.resources.displayMetrics)
        }

        val apps = try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentActivities(intent, 0)
            }
            resolved.mapNotNull { it.loadLabel(context.packageManager)?.toString()?.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        } catch (_: Exception) {
            emptyList()
        }

        return ScreenSnapshot(
            packageName = context.packageName,
            width = metrics.widthPixels.coerceAtLeast(1080),
            height = metrics.heightPixels.coerceAtLeast(2400),
            elements = listOf(
                UiNodeInfo(
                    id = 1,
                    text = "ScreenPilot Control Center",
                    contentDesc = "Home Screen",
                    className = "TextView",
                    isClickable = false,
                    isEditable = false,
                    isScrollable = false,
                    left = 48, top = 120, right = metrics.widthPixels - 48, bottom = 220
                ),
                UiNodeInfo(
                    id = 2,
                    text = "Accessibility Service Not Enabled",
                    contentDesc = "Setup Required",
                    className = "Button",
                    isClickable = true,
                    isEditable = false,
                    isScrollable = false,
                    left = 48, top = 560, right = metrics.widthPixels - 48, bottom = 680
                )
            ),
            screenshotJpeg = null,
            installedApps = apps
        )
    }

    private fun isPermissionGrantSubPage(snapshot: ScreenSnapshot): Boolean {
        val pkgLower = snapshot.packageName.lowercase()
        val isSettingsLike = "settings" in pkgLower || "permissioncontroller" in pkgLower
        if (!isSettingsLike) return false

        val hasToggle = snapshot.elements.any { it.isToggleLike }
        if (!hasToggle) return false

        val pageText = snapshot.elements.joinToString(" ") {
            "${it.text} ${it.contentDesc}"
        }.lowercase()

        val permissionKeywords = listOf(
            "allow access to manage all files",
            "all files access",
            "manage all files",
            "install unknown apps",
            "allow from this source",
            "display over other apps",
            "appear on top",
            "modify system settings",
            "usage access",
            "allow access"
        )
        return permissionKeywords.any { it in pageText }
    }

    private fun buildLoopWarning(
        snapshot: ScreenSnapshot,
        isPermissionGrantPage: Boolean,
        hasEnabledToggle: Boolean,
        lastActionPackage: String,
        lastActionLabel: String,
        lastTappedSwitchOnPermissionPage: Boolean,
        sameScreenCount: Int
    ): String? {
        if (isPermissionGrantPage && hasEnabledToggle) {
            return "You are on an Android permission sub-page and the toggle switch is ALREADY ON. Do NOT tap the switch again — immediately use action \"global\" with globalAction=\"back\" to return to the calling app and continue."
        }
        if (lastTappedSwitchOnPermissionPage && isPermissionGrantPage) {
            return "You already tapped the permission toggle on the previous step. Check its [toggle:ON/OFF] state before acting — if it is ON, immediately press global \"back\"."
        }
        if (sameScreenCount >= 2) {
            return "The screen did NOT change after \"$lastActionLabel\" ($sameScreenCount times). Try a different approach: tap using exact (x, y) coordinates from the screenshot, scroll slightly, or press global \"back\"."
        }
        if (lastActionPackage == snapshot.packageName && lastActionLabel.isNotBlank()) {
            return "Your previous action in this same app was \"$lastActionLabel\". Avoid repeating the exact same tap unless needed; consider global \"back\", scrolling, or choosing a different control."
        }
        return null
    }

    private fun isSameTapAsLast(
        tap: AgentAction.Tap,
        currentPkg: String,
        lastPkg: String,
        lastLabel: String,
        lastX: Int,
        lastY: Int
    ): Boolean {
        if (currentPkg != lastPkg) return false
        if (tap.label.equals(lastLabel, ignoreCase = true)) return true
        return lastX >= 0 && lastY >= 0 &&
            kotlin.math.abs(tap.x - lastX) <= 80 &&
            kotlin.math.abs(tap.y - lastY) <= 80
    }
}
