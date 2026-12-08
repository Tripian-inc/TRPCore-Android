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
 * Pins that [ACTimelineVM.deleteStep] records the deleted itinerary activity in
 * [DeletedActivitiesStore] on success and never records items of a booked segment.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMDeleteStepRecordsDeletedTest {

    private val deleteStepUseCase: DeleteStepUseCase = mockk(relaxed = true)
    private val deleteSegmentUseCase: DeleteSegmentUseCase = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private val storage = mutableMapOf<String, String>()
    private val preferences: Preferences = mockk(relaxed = true)

    private val stepId = 42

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
        mockkObject(TRPAnalytics)
        every { TRPAnalytics.log(any(), any()) } just Runs
        every { preferences.getString(any()) } answers { storage[firstArg()] }
        every { preferences.setString(any(), any()) } answers { storage[firstArg()] = secondArg() }
    }

    @After
    fun tearDown() {
        unmockkObject(TRPAnalytics)
        unmockkStatic(TextUtils::class)
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun timelineWithActivityStep(
        segmentType: String,
        productId: String,
        segmentActivityId: String? = null
    ): Timeline {
        val step = TimelineStep().apply {
            id = stepId
            stepType = "activity"
            poi = Poi().apply { additionalData = AdditionalData().apply {
                this.productId = productId
                providerId = 15
            } }
        }
        val plan = TimelinePlan().apply {
            id = "1"
            steps = mutableListOf(step)
        }
        val segment = TimelineSegment().apply {
            this.segmentType = segmentType
            dayIds = listOf(1)
            segmentActivityId?.let { additionalData = TimelineSegmentAdditionalData().apply { activityId = it } }
        }
        return Timeline().apply {
            tripHash = "trip-1"
            plans = mutableListOf(plan)
            tripProfile = TimelineProfile().apply { segments = mutableListOf(segment) }
        }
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

    @Test
    fun `test deleteStep records itinerary activity with its provider on success`() = runTest {
        val vm = vm()
        seedTimeline(vm, timelineWithActivityStep(SegmentType.ITINERARY, "C_15423_15_28"), "trip-1")

        vm.deleteStep(stepId)

        coVerify(exactly = 1) { deleteStepUseCase(any()) }
        assertEquals(setOf("15423_15"), DeletedActivitiesStore.deletedEntries(preferences, "trip-1"))
    }

    @Test
    fun `test deleteStep records the activity of a reserved activity segment`() = runTest {
        val vm = vm()
        seedTimeline(vm, timelineWithActivityStep(SegmentType.RESERVED_ACTIVITY, "C_15423_15_28"), "trip-1")

        vm.deleteStep(stepId)

        coVerify(exactly = 1) { deleteStepUseCase(any()) }
        assertEquals(setOf("15423_15"), DeletedActivitiesStore.deletedEntries(preferences, "trip-1"))
    }

    @Test
    fun `test deleteStep records nothing for a booked activity segment`() = runTest {
        val vm = vm()
        seedTimeline(vm, timelineWithActivityStep(SegmentType.BOOKED_ACTIVITY, "C_15423_15_28"), "trip-1")

        vm.deleteStep(stepId)

        coVerify(exactly = 1) { deleteStepUseCase(any()) }
        verify(exactly = 0) { preferences.setString(any(), any()) }
        assertEquals(emptySet<String>(), DeletedActivitiesStore.deletedEntries(preferences, "trip-1"))
    }

    @Test
    fun `test deleteSegment records the activity of a reserved segment`() = runTest {
        val vm = vm()
        seedTimeline(
            vm,
            timelineWithActivityStep(SegmentType.RESERVED_ACTIVITY, "", segmentActivityId = "C_999_15_28"),
            "trip-1"
        )

        vm.deleteSegment(0)

        assertEquals(setOf("999"), DeletedActivitiesStore.deletedEntries(preferences, "trip-1"))
    }

    private fun readOnlyTimeline(segmentCount: Int, stepIds: List<Int>): Timeline {
        val plans = (0 until segmentCount).map { index ->
            TimelinePlan().apply {
                id = "plan-$index"
                steps = if (index == 0) stepIds.map { stepWithId(it) } else listOf(stepWithId(1000 + index))
            }
        }
        val segments = (0 until segmentCount).map {
            TimelineSegment().apply {
                segmentType = SegmentType.ITINERARY
                dayIds = listOf(1)
            }
        }
        return Timeline().apply {
            tripHash = "trip-1"
            this.plans = plans
            tripProfile = TimelineProfile().apply { this.segments = segments }
        }
    }

    private fun stepWithId(stepId: Int) = TimelineStep().apply {
        id = stepId
        stepType = "activity"
    }

    @Test
    fun `test deleteSegment on read-only lists removes the segment and its plan`() = runTest {
        val vm = vm()
        val timeline = readOnlyTimeline(segmentCount = 2, stepIds = listOf(1))
        seedTimeline(vm, timeline, "trip-1")

        vm.deleteSegment(0)

        coVerify(exactly = 1) { deleteSegmentUseCase(any()) }
        assertEquals(1, timeline.tripProfile?.segments?.size)
        assertEquals(listOf("plan-1"), timeline.plans?.map { it.id })
        assertEquals(timeline, vm.timeline.value)
    }

    @Test
    fun `test deleteSegment on single-element read-only lists leaves an empty timeline`() = runTest {
        val vm = vm()
        val timeline = readOnlyTimeline(segmentCount = 1, stepIds = listOf(1))
        seedTimeline(vm, timeline, "trip-1")

        vm.deleteSegment(0)

        assertEquals(emptyList<TimelineSegment>(), timeline.tripProfile?.segments)
        assertEquals(emptyList<TimelinePlan>(), timeline.plans)
    }

    @Test
    fun `test deleteStep on read-only lists removes only that step`() = runTest {
        val vm = vm()
        val timeline = readOnlyTimeline(segmentCount = 2, stepIds = listOf(1, stepId))
        seedTimeline(vm, timeline, "trip-1")

        vm.deleteStep(stepId)

        coVerify(exactly = 1) { deleteStepUseCase(any()) }
        assertEquals(listOf(1), timeline.plans?.first()?.steps?.map { it.id })
        assertEquals(listOf(1001), timeline.plans?.get(1)?.steps?.map { it.id })
    }

    @Test
    fun `test deleteStep on a single-element read-only list empties the plan steps`() = runTest {
        val vm = vm()
        val timeline = readOnlyTimeline(segmentCount = 1, stepIds = listOf(stepId))
        seedTimeline(vm, timeline, "trip-1")

        vm.deleteStep(stepId)

        assertEquals(emptyList<TimelineStep>(), timeline.plans?.first()?.steps)
    }
}
