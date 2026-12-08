package com.tripian.trpcore.ui.timeline

import android.os.Looper
import android.text.TextUtils
import androidx.lifecycle.MutableLiveData
import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.one.api.timeline.model.TimelineStep
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.manager.AvailabilityCheckManager
import com.tripian.trpcore.domain.usecase.timeline.CreateSegmentUseCase
import com.tripian.trpcore.domain.usecase.timeline.CreateTimelineUseCase
import com.tripian.trpcore.domain.usecase.timeline.DeleteSegmentUseCase
import com.tripian.trpcore.domain.usecase.timeline.DeleteStepUseCase
import com.tripian.trpcore.domain.usecase.timeline.FetchTimelineUseCase
import com.tripian.trpcore.domain.usecase.timeline.GetTimelineStepRoutesUseCase
import com.tripian.trpcore.domain.usecase.timeline.ResolveCitiesUseCase
import com.tripian.trpcore.domain.usecase.timeline.UpdateSegmentTimeUseCase
import com.tripian.trpcore.domain.usecase.timeline.UpdateStepTimeUseCase
import com.tripian.trpcore.domain.usecase.timeline.WaitForGenerationUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.AddMissingBookedActivitiesUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.DetectReservedToBookedTransitionUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.RemoveObsoleteSegmentsUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.ResolveCityIdsForActivitiesUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.SyncBookedActivityTimesUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.SyncReservedToBookedUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.UpdateDateRangeUseCase
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TripRepository
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.ui.timeline.mapper.MapItemMapper
import com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
import com.tripian.trpcore.util.DeletedActivitiesStore
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import io.mockk.coVerify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import io.mockk.coEvery
import io.mockk.just
import com.tripian.trpcore.repository.base.ResponseModelBase
import io.mockk.Runs
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import com.tripian.trpcore.analytics.TRPAnalytics
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import com.tripian.trpcore.ui.common.loader.LottieLoadingText
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import com.tripian.one.api.pois.model.AdditionalData
import com.tripian.one.api.pois.model.Poi
import org.junit.Before
import org.junit.Test

/**
 * Pins that user writes and plan-entry requests wait for the timeline sync gate and re-find
 * their target afterwards. The gate is closed through the VM's internal sync gate.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMSyncGateTest {

    private val deleteStepUseCase: DeleteStepUseCase = mockk(relaxed = true)
    private val deleteSegmentUseCase: DeleteSegmentUseCase = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private val preferences: Preferences = mockk(relaxed = true)
    private val loaderEvents = mutableListOf<Boolean>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        coEvery { deleteSegmentUseCase(any()) } returns ResponseModelBase().apply { status = 200 }
        coEvery { deleteStepUseCase(any()) } returns ResponseModelBase().apply { status = 200 }
        mockkObject(LottieLoadingText.Rotating.Companion)
        every { LottieLoadingText.Rotating.default() } returns LottieLoadingText.Rotating(listOf("loading"))
        mockkObject(TRPAnalytics)
        every { TRPAnalytics.log(any(), any()) } just Runs
    }

    @After
    fun tearDown() {
        unmockkObject(TRPAnalytics)
        unmockkObject(LottieLoadingText.Rotating.Companion)
        unmockkStatic(TextUtils::class)
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun vm(): ACTimelineVM {
        val vm = ACTimelineVM(
            doLightLogin = mockk<DoLightLogin>(relaxed = true),
            fetchTimelineUseCase = mockk<FetchTimelineUseCase>(relaxed = true),
            createTimelineUseCase = mockk<CreateTimelineUseCase>(relaxed = true),
            createSegmentUseCase = mockk<CreateSegmentUseCase>(relaxed = true),
            waitForGenerationUseCase = mockk<WaitForGenerationUseCase>(relaxed = true),
            deleteSegmentUseCase = deleteSegmentUseCase,
            deleteStepUseCase = deleteStepUseCase,
            updateStepTimeUseCase = mockk<UpdateStepTimeUseCase>(relaxed = true),
            updateSegmentTimeUseCase = mockk<UpdateSegmentTimeUseCase>(relaxed = true),
            getTimelineStepRoutesUseCase = mockk<GetTimelineStepRoutesUseCase>(relaxed = true),
            resolveCitiesUseCase = mockk<ResolveCitiesUseCase>(relaxed = true),
            tripRepository = mockk<TripRepository>(relaxed = true),
            timelineRepository = mockk<TimelineRepository>(relaxed = true),
            preferences = preferences,
            resolveCityIdsForActivitiesUseCase = mockk<ResolveCityIdsForActivitiesUseCase>(relaxed = true),
            detectReservedToBookedTransitionUseCase = mockk<DetectReservedToBookedTransitionUseCase>(relaxed = true),
            syncReservedToBookedUseCase = mockk<SyncReservedToBookedUseCase>(relaxed = true),
            addMissingBookedActivitiesUseCase = mockk<AddMissingBookedActivitiesUseCase>(relaxed = true),
            syncBookedActivityTimesUseCase = mockk<SyncBookedActivityTimesUseCase>(relaxed = true),
            updateDateRangeUseCase = mockk<UpdateDateRangeUseCase>(relaxed = true),
            removeObsoleteSegmentsUseCase = mockk<RemoveObsoleteSegmentsUseCase>(relaxed = true),
            availabilityCheckManager = mockk<AvailabilityCheckManager>(relaxed = true),
            mapItemMapper = mockk<MapItemMapper>(relaxed = true),
            displayItemBuilder = mockk<TimelineDisplayItemBuilder>(relaxed = true)
        )
        vm.strings = mockk<Strings>(relaxed = true)
        vm.miscRepository = mockk<MiscRepository>(relaxed = true)
        return vm
    }

    private fun seedTimeline(vm: ACTimelineVM, timeline: Timeline, tripHash: String) {
        val timelineField = ACTimelineVM::class.java.getDeclaredField("_timeline")
        timelineField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (timelineField.get(vm) as MutableLiveData<Timeline>).value = timeline

        val tripHashField = ACTimelineVM::class.java.getDeclaredField("_tripHash")
        tripHashField.isAccessible = true
        tripHashField.set(vm, tripHash)
    }

    private fun gateOf(vm: ACTimelineVM): TimelineSyncGate = vm.syncGate

    private fun seedTimeline(vm: ACTimelineVM, timeline: Timeline) {
        val timelineField = ACTimelineVM::class.java.getDeclaredField("_timeline")
        timelineField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (timelineField.get(vm) as MutableLiveData<Timeline>).value = timeline
        val tripHashField = ACTimelineVM::class.java.getDeclaredField("_tripHash")
        tripHashField.isAccessible = true
        tripHashField.set(vm, "trip-1")
    }

    private fun timeline(stepIds: List<Int>, segmentCount: Int = 1): Timeline {
        val steps = stepIds.map { TimelineStep().apply { id = it; stepType = "activity" } }
        val segments = (0 until segmentCount).map { index ->
            TimelineSegment().apply {
                segmentType = SegmentType.ITINERARY
                dayIds = listOf(index + 1)
            }
        }
        return Timeline().apply {
            tripHash = "trip-1"
            plans = mutableListOf(TimelinePlan().apply { id = "1"; this.steps = steps.toMutableList() })
            tripProfile = TimelineProfile().apply { this.segments = segments.toMutableList() }
        }
    }

    private fun observeLoader(vm: ACTimelineVM) {
        vm.lottieLoadingEvent.observeForever { loaderEvents.add(it.show) }
    }

    @Test
    fun `test deleteStep during sync waits and deletes after the gate opens`() = runTest {
        val vm = vm()
        seedTimeline(vm, timeline(listOf(5)))
        val gate = gateOf(vm)
        gate.syncStarted()

        vm.deleteStep(5)
        coVerify(exactly = 0) { deleteStepUseCase(any()) }

        gate.syncFinished()

        coVerify(exactly = 1) { deleteStepUseCase(any()) }
    }

    @Test
    fun `test deleteStep during sync hides the loader and skips the call when the step is gone`() = runTest {
        val vm = vm()
        seedTimeline(vm, timeline(listOf(5)))
        observeLoader(vm)
        val gate = gateOf(vm)
        gate.syncStarted()

        vm.deleteStep(5)
        seedTimeline(vm, timeline(listOf(6)))
        gate.syncFinished()

        coVerify(exactly = 0) { deleteStepUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
    }

    @Test
    fun `test deleteSegment during sync deletes the re-indexed segment not the tap-time index`() = runTest {
        val vm = vm()
        val original = timeline(listOf(5), segmentCount = 2)
        seedTimeline(vm, original)
        val gate = gateOf(vm)
        gate.syncStarted()

        vm.deleteSegment(1)
        val refreshed = timeline(listOf(5), segmentCount = 2)
        refreshed.tripProfile?.segments = mutableListOf(
            TimelineSegment().apply { segmentType = SegmentType.ITINERARY; dayIds = listOf(9) },
            refreshed.tripProfile!!.segments!![0],
            refreshed.tripProfile!!.segments!![1]
        )
        seedTimeline(vm, refreshed)
        gate.syncFinished()

        coVerify(exactly = 1) { deleteSegmentUseCase(any()) }
        assertEquals(listOf(9, 1), refreshed.tripProfile?.segments?.map { it.dayIds?.first() })
    }

    @Test
    fun `test deleteSegment during sync is silent when the segment is gone`() = runTest {
        val vm = vm()
        seedTimeline(vm, timeline(listOf(5), segmentCount = 2))
        observeLoader(vm)
        val gate = gateOf(vm)
        gate.syncStarted()

        vm.deleteSegment(1)
        seedTimeline(vm, timeline(listOf(5), segmentCount = 1))
        gate.syncFinished()

        coVerify(exactly = 0) { deleteSegmentUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
    }

    @Test
    fun `test deleteStep when idle runs immediately`() = runTest {
        val vm = vm()
        seedTimeline(vm, timeline(listOf(5)))

        vm.deleteStep(5)

        coVerify(exactly = 1) { deleteStepUseCase(any()) }
    }

    @Test
    fun `test requestPlanEntry returns true when idle`() = runTest {
        val vm = vm()

        assertTrue(vm.requestPlanEntry(ACTimelineVM.PlanEntry.ADD_PLAN))
        assertNull(vm.openPlanEntry.value)
    }

    @Test
    fun `test requestPlanEntry during sync defers and posts the entry once`() = runTest {
        val vm = vm()
        observeLoader(vm)
        val gate = gateOf(vm)
        gate.syncStarted()

        assertFalse(vm.requestPlanEntry(ACTimelineVM.PlanEntry.SAVED_PLANS))
        assertFalse(vm.requestPlanEntry(ACTimelineVM.PlanEntry.ADD_PLAN))
        assertNull(vm.openPlanEntry.value)

        gate.syncFinished()

        assertEquals(ACTimelineVM.PlanEntry.SAVED_PLANS, vm.openPlanEntry.value)
        assertEquals(listOf(true, false), loaderEvents)

        vm.clearOpenPlanEntry()
        assertNull(vm.openPlanEntry.value)
    }

    @Test
    fun `test onCleared drops waiting writes`() = runTest {
        val vm = vm()
        seedTimeline(vm, timeline(listOf(5)))
        val gate = gateOf(vm)
        gate.syncStarted()
        vm.deleteStep(5)

        val onCleared = ACTimelineVM::class.java.getDeclaredMethod("onCleared")
        onCleared.isAccessible = true
        onCleared.invoke(vm)
        gate.syncFinished()

        coVerify(exactly = 0) { deleteStepUseCase(any()) }
    }
}
