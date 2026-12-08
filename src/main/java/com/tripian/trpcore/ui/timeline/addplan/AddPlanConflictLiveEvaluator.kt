package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.RouteLegCache
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.usecase.timeline.CheckAddPlanScheduleUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Live schedule warning of an open time-selection sheet. Each [evaluate] publishes the
 * result that needs no route request (overlap, cached travel) at once; otherwise the card
 * is hidden and the travel check runs after [debounceMillis], published only while its
 * selection is still the latest and [scope] is active. Route legs are cached until [reset].
 * [onText] receives the text to show, or null to hide the card, and is called only when
 * that value changes. [settledText] skips the remaining debounce and waits for the result.
 *
 * @param resolveNow synchronous part of the check; null when a route has to be fetched.
 * @param check full check, route requests included; a failure shows no warning.
 * @param messageFor sentence text for a warning with an issue.
 */
class AddPlanConflictLiveEvaluator(
    private val scope: CoroutineScope,
    private val resolveNow: (CheckAddPlanScheduleUseCase.Params) -> AddPlanScheduleWarning?,
    private val check: suspend (CheckAddPlanScheduleUseCase.Params) -> AddPlanScheduleWarning,
    private val messageFor: (AddPlanScheduleWarning) -> String?,
    private val onText: (String?) -> Unit,
    private val debounceMillis: Long = DEBOUNCE_MILLIS
) {

    private val legCache = RouteLegCache()
    private var pendingCheck: Job? = null
    private var pendingResult: Deferred<AddPlanScheduleWarning?>? = null
    private var generation = 0L
    private var lastText: String? = null

    /** Re-evaluates for a new selection; a null [candidate] means the selection is incomplete and hides the card. */
    fun evaluate(candidate: ScheduleCandidate?, coordinate: Coordinate?, daySlots: List<PlannedTimeSlot>) {
        val current = cancelPending()
        if (candidate == null) {
            publish(null)
            return
        }
        val params = CheckAddPlanScheduleUseCase.Params(
            candidate = candidate,
            coordinate = coordinate,
            daySlots = daySlots,
            legCache = legCache
        )
        val immediate = runCatching { resolveNow(params) }.getOrElse { AddPlanScheduleWarning() }
        if (immediate != null) {
            publish(immediate)
            return
        }
        publish(null)
        val result = scope.async(start = CoroutineStart.LAZY) {
            runCatching { check(params) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
        pendingResult = result
        pendingCheck = scope.launch {
            delay(debounceMillis)
            val warning = result.await()
            if (scope.isActive && current == generation) publish(warning)
        }
    }

    /**
     * The card text of the latest selection once its check has finished, starting a check
     * still waiting for the debounce at once. A failed, timed-out or cancelled check counts
     * as no issue; a selection replaced meanwhile is followed to its own result.
     */
    suspend fun settledText(): String? {
        while (true) {
            val result = pendingResult ?: return lastText
            val current = generation
            val warning = try {
                result.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            }
            if (current != generation) continue
            publish(warning)
            return lastText
        }
    }

    /** Starts a new sheet session: drops the pending check and the cached route legs and hides the card. */
    fun reset() {
        cancelPending()
        legCache.clear()
        publish(null)
    }

    private fun cancelPending(): Long {
        pendingCheck?.cancel()
        pendingCheck = null
        pendingResult?.cancel()
        pendingResult = null
        return ++generation
    }

    private fun publish(warning: AddPlanScheduleWarning?) {
        val text = warning?.takeIf { it.hasIssue }?.let(messageFor)
        if (text == lastText) return
        lastText = text
        onText(text)
    }

    companion object {
        const val DEBOUNCE_MILLIS = 400L
    }
}
