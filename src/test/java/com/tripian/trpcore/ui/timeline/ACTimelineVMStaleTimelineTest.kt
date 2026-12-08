package com.tripian.trpcore.ui.timeline

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.text.TextUtils
import com.google.gson.Gson
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.trpcore.analytics.TRPAnalytics
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.manager.AvailabilityCheckManager
import com.tripian.trpcore.domain.model.timeline.AddPlanData
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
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
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TripRepository
import com.tripian.trpcore.repository.base.ResponseModelBase
import com.tripian.trpcore.ui.common.loader.LottieLoadingText
import com.tripian.trpcore.ui.timeline.mapper.MapItemMapper
import com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.GregorianCalendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Pins the stale-timeline rule of the timeline screen (a write waiting behind a mutating sync
 * re-fetches first) and that the initial sync reads the raw fetch, not the processed one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMStaleTimelineTest {

    private val fetchTimelineUseCase: FetchTimelineUseCase = mockk(relaxed = true)
    private val deleteSegmentUseCase: DeleteSegmentUseCase = mockk(relaxed = true)
    private val updateDateRangeUseCase: UpdateDateRangeUseCase = mockk(relaxed = true)
    private val deleteStepUseCase: DeleteStepUseCase = mockk(relaxed = true)
    private val updateSegmentTimeUseCase: UpdateSegmentTimeUseCase = mockk(relaxed = true)
    private val updateStepTimeUseCase: UpdateStepTimeUseCase = mockk(relaxed = true)
    private val createSegmentUseCase: CreateSegmentUseCase = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private val loaderEvents = mutableListOf<Boolean>()
    private var previousCore: TRPCore? = null
    private var fetchCalls = 0
    private val fetchScript = mutableListOf<() -> Timeline>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        previousCore = runCatching { TRPCore.core }.getOrNull()
        TRPCore.core = mockk<TRPCore>(relaxed = true)
        mockkObject(LottieLoadingText.Rotating.Companion)
        every { LottieLoadingText.Rotating.default() } returns LottieLoadingText.Rotating(listOf("loading"))
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } returns true
        mockkObject(TRPAnalytics)
        every { TRPAnalytics.log(any(), any()) } just Runs
        coEvery { deleteSegmentUseCase(any()) } returns ResponseModelBase().apply { status = 200 }
        coEvery { fetchTimelineUseCase(any()) } answers {
            fetchCalls++
            fetchScript.removeAt(0).invoke()
        }
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        unmockkConstructor(Handler::class)
        unmockkObject(TRPAnalytics)
        unmockkObject(LottieLoadingText.Rotating.Companion)
        previousCore?.let { TRPCore.core = it }
        unmockkStatic(TextUtils::class)
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun vm(): ACTimelineVM {
        val vm = ACTimelineVM(
            doLightLogin = mockk<DoLightLogin>(relaxed = true),
            fetchTimelineUseCase = fetchTimelineUseCase,
            createTimelineUseCase = mockk<CreateTimelineUseCase>(relaxed = true),
            createSegmentUseCase = createSegmentUseCase,
            waitForGenerationUseCase = mockk<WaitForGenerationUseCase>(relaxed = true),
            deleteSegmentUseCase = deleteSegmentUseCase,
            deleteStepUseCase = deleteStepUseCase,
            updateStepTimeUseCase = updateStepTimeUseCase,
            updateSegmentTimeUseCase = updateSegmentTimeUseCase,
            getTimelineStepRoutesUseCase = mockk<GetTimelineStepRoutesUseCase>(relaxed = true),
            resolveCitiesUseCase = mockk<ResolveCitiesUseCase>(relaxed = true),
            tripRepository = mockk<TripRepository>(relaxed = true),
            timelineRepository = mockk<TimelineRepository>(relaxed = true),
            preferences = mockk<Preferences>(relaxed = true),
            resolveCityIdsForActivitiesUseCase = mockk<ResolveCityIdsForActivitiesUseCase>(relaxed = true),
            detectReservedToBookedTransitionUseCase = mockk<DetectReservedToBookedTransitionUseCase>(relaxed = true),
            syncReservedToBookedUseCase = mockk<SyncReservedToBookedUseCase>(relaxed = true),
            addMissingBookedActivitiesUseCase = mockk<AddMissingBookedActivitiesUseCase>(relaxed = true),
            syncBookedActivityTimesUseCase = mockk<SyncBookedActivityTimesUseCase>(relaxed = true),
            updateDateRangeUseCase = updateDateRangeUseCase,
            removeObsoleteSegmentsUseCase = mockk<RemoveObsoleteSegmentsUseCase>(relaxed = true),
            availabilityCheckManager = mockk<AvailabilityCheckManager>(relaxed = true),
            mapItemMapper = mockk<MapItemMapper>(relaxed = true),
            displayItemBuilder = mockk<TimelineDisplayItemBuilder>(relaxed = true)
        )
        vm.strings = mockk<Strings>(relaxed = true)
        vm.miscRepository = mockk<MiscRepository>(relaxed = true).also {
            every { it.getLanguageValueForKey(LanguageConst.COMMON_ERROR) } returns GENERIC_ERROR
        }
        setField(vm, "_tripHash", "trip-hash-fake")
        setField(
            vm,
            "itinerary",
            ItineraryWithActivities(
                startDatetime = "2026-01-01 00:00",
                endDatetime = "2026-01-10 00:00",
                uniqueId = "unique-fake"
            )
        )
        return vm
    }

    private fun setField(vm: ACTimelineVM, name: String, value: Any?) {
        val field = ACTimelineVM::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(vm, value)
    }

    private fun bookedSegment(activityId: String, day: Int, cityId: Int? = 1) = TimelineSegment().apply {
        segmentType = SegmentType.BOOKED_ACTIVITY
        dayIds = listOf(day)
        this.cityId = cityId
        title = "title-$activityId"
        startDate = "2026-01-0$day 10:00"
        endDate = "2026-01-0$day 12:00"
        additionalData = TimelineSegmentAdditionalData().apply { this.activityId = activityId }
    }

    private fun timelineOf(vararg segments: TimelineSegment, planCityId: Int? = null) = Timeline().apply {
        tripHash = "trip-hash-fake"
        plans = segments.map {
            TimelinePlan().apply {
                id = "plan-${it.title}"
                if (planCityId != null) city = Gson().fromJson("{\"id\":$planCityId}", City::class.java)
            }
        }
        tripProfile = TimelineProfile().apply { this.segments = segments.toList() }
    }

    private fun threeSegments() = timelineOf(
        bookedSegment("act-a", 1),
        bookedSegment("act-b", 2),
        bookedSegment("act-c", 3)
    )

    private fun movedUpSegments() = timelineOf(
        bookedSegment("act-a", 1),
        bookedSegment("act-c", 3),
        bookedSegment("act-x", 4)
    )

    private fun mutatingSync() {
        coEvery { updateDateRangeUseCase(any()) } returns UpdateDateRangeUseCase.Result(mutated = true)
    }

    private fun observeLoader(vm: ACTimelineVM) {
        vm.lottieLoadingEvent.observeForever { loaderEvents.add(it.show) }
    }

    @Test
    fun `test delete after a mutating sync whose re-fetch failed fetches first and deletes the re-indexed segment`() = runTest {
        val vm = vm()
        mutatingSync()
        fetchScript += { threeSegments() }
        fetchScript += { throw java.io.IOException("offline") }
        fetchScript += { movedUpSegments() }
        vm.fetchTimeline()
        assertEquals(2, fetchCalls)

        vm.deleteSegment(2)

        assertEquals(3, fetchCalls)
        coVerify(exactly = 1) { deleteSegmentUseCase(DeleteSegmentUseCase.Params("trip-hash-fake", 1)) }
        coVerify(exactly = 1) { deleteSegmentUseCase(any()) }
    }

    @Test
    fun `test delete after a mutating sync is dropped with the error shown when the pre-fetch fails`() = runTest {
        val vm = vm()
        mutatingSync()
        fetchScript += { threeSegments() }
        fetchScript += { throw java.io.IOException("offline") }
        fetchScript += { throw java.io.IOException("offline") }
        observeLoader(vm)
        vm.fetchTimeline()
        assertNull(vm.error.value)
        loaderEvents.clear()

        vm.deleteSegment(2)

        assertEquals(3, fetchCalls)
        coVerify(exactly = 0) { deleteSegmentUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test delete after a sync that mutated nothing does not fetch first`() = runTest {
        val vm = vm()
        coEvery { updateDateRangeUseCase(any()) } returns UpdateDateRangeUseCase.Result(mutated = false)
        fetchScript += { threeSegments() }
        fetchScript += { threeSegments() }
        fetchScript += { threeSegments() }
        vm.fetchTimeline()
        val fetchesAfterSync = fetchCalls

        vm.deleteSegment(2)

        assertEquals(fetchesAfterSync, fetchCalls)
        coVerify(exactly = 1) { deleteSegmentUseCase(DeleteSegmentUseCase.Params("trip-hash-fake", 2)) }
    }

    @Test
    fun `test sync steps see segments with an empty cityId while the screen shows the filled one`() = runTest {
        val vm = vm()
        val params = slot<UpdateDateRangeUseCase.Params>()
        coEvery { updateDateRangeUseCase(capture(params)) } returns UpdateDateRangeUseCase.Result(mutated = false)
        fetchScript += { timelineOf(bookedSegment("act-a", 1, cityId = null), planCityId = 7) }
        fetchScript += { timelineOf(bookedSegment("act-a", 1, cityId = null), planCityId = 7) }

        vm.fetchTimeline()

        assertNull(params.captured.timeline.tripProfile?.segments?.first()?.cityId)
        assertEquals(7, vm.timeline.value?.tripProfile?.segments?.first()?.cityId)
        assertNotSame(vm.timeline.value, params.captured.timeline)
    }

    private fun staleAfterMutatingSync(vm: ACTimelineVM) {
        mutatingSync()
        fetchScript += { threeSegments() }
        fetchScript += { throw java.io.IOException("offline") }
        vm.fetchTimeline()
        assertNull(vm.error.value)
    }

    @Test
    fun `test a failed re-fetch after a mutating sync stays silent until the user writes`() = runTest {
        val vm = vm()

        staleAfterMutatingSync(vm)

        assertEquals(2, fetchCalls)
        assertNull(vm.error.value)
        coVerify(exactly = 0) { deleteSegmentUseCase(any()) }
    }

    @Test
    fun `test inline segment time change closes and shows the error when the stale pre-fetch fails`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        val results = mutableListOf<Boolean>()

        vm.updateSegmentTime(
            segment = bookedSegment("act-b", 2),
            segmentIndex = 1,
            startTime = "09:00",
            endTime = "10:00",
            useInlineLoader = true,
            onInlineResult = { results.add(it) }
        )

        coVerify(exactly = 0) { updateSegmentTimeUseCase(any()) }
        assertEquals(false, vm.changeTimeFinished.value)
        assertEquals(listOf(false), results)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test bottom sheet segment time change hides the loader and shows the error when the stale pre-fetch fails`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        observeLoader(vm)
        loaderEvents.clear()

        vm.updateSegmentTime(
            segment = bookedSegment("act-b", 2),
            segmentIndex = 1,
            startTime = "09:00",
            endTime = "10:00"
        )

        coVerify(exactly = 0) { updateSegmentTimeUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test delete step after a failed stale pre-fetch sends nothing and shows the error`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        observeLoader(vm)
        loaderEvents.clear()

        vm.deleteStep(5)

        coVerify(exactly = 0) { deleteStepUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test plan entry after a failed stale pre-fetch shows the error and does not open the entry`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        observeLoader(vm)
        loaderEvents.clear()
        val callsBeforeEntry = fetchCalls

        val opensNow = vm.requestPlanEntry(ACTimelineVM.PlanEntry.ADD_PLAN)

        assertEquals(false, opensNow)
        assertEquals(callsBeforeEntry + 1, fetchCalls)
        assertNull(vm.openPlanEntry.value)
        assertEquals(listOf(true, false), loaderEvents)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test plan entry can be requested again after a failed stale pre-fetch and opens once the refresh succeeds`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        fetchScript += { movedUpSegments() }
        observeLoader(vm)
        loaderEvents.clear()
        vm.requestPlanEntry(ACTimelineVM.PlanEntry.ADD_PLAN)
        val callsAfterFailure = fetchCalls

        val opensNow = vm.requestPlanEntry(ACTimelineVM.PlanEntry.SAVED_PLANS)

        assertEquals(false, opensNow)
        assertEquals(callsAfterFailure + 1, fetchCalls)
        assertEquals(ACTimelineVM.PlanEntry.SAVED_PLANS, vm.openPlanEntry.value)
        assertEquals(listOf(true, false, true, false), loaderEvents)
    }

    private fun futureSmartPlan() = AddPlanData(
        selectedDay = GregorianCalendar(2099, 0, 5).time,
        selectedCity = Gson().fromJson("{\"id\":7,\"name\":\"city-fake\"}", City::class.java),
        startTime = "10:00",
        endTime = "12:00"
    )

    @Test
    fun `test smart create after a failed stale pre-fetch shows its own error and ends the progress`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        val progress = mutableListOf<Boolean>()
        vm.smartCreateInProgress.observeForever { progress.add(it) }
        val callsBeforeCreate = fetchCalls

        vm.createSmartRecommendationSegment(futureSmartPlan())

        assertEquals(callsBeforeCreate + 1, fetchCalls)
        coVerify(exactly = 0) { createSegmentUseCase(any()) }
        assertEquals(listOf(true, false), progress)
        assertEquals(false, vm.smartCreateInProgress.value)
        assertEquals(GENERIC_ERROR, vm.smartCreateError.value)
        assertNull(vm.error.value)
    }

    @Test
    fun `test bottom sheet step time change hides the loader and shows the error when the stale pre-fetch fails`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        observeLoader(vm)
        loaderEvents.clear()

        vm.updateStepTime(stepId = 5, startTime = "09:00", endTime = "10:00")

        coVerify(exactly = 0) { updateStepTimeUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test inline step time change closes and shows the error when the stale pre-fetch fails`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { throw java.io.IOException("offline") }
        observeLoader(vm)
        loaderEvents.clear()
        val results = mutableListOf<Boolean>()

        vm.updateStepTime(
            stepId = 5,
            startTime = "09:00",
            endTime = "10:00",
            useInlineLoader = true,
            onInlineResult = { results.add(it) }
        )

        coVerify(exactly = 0) { updateStepTimeUseCase(any()) }
        assertEquals(emptyList<Boolean>(), loaderEvents)
        assertEquals(false, vm.changeTimeFinished.value)
        assertEquals(listOf(false), results)
        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test delete whose segment is gone after a successful stale refresh is dropped without an error`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { movedUpSegments() }
        observeLoader(vm)
        loaderEvents.clear()
        val callsBeforeDelete = fetchCalls

        vm.deleteSegment(1)

        assertEquals(callsBeforeDelete + 1, fetchCalls)
        coVerify(exactly = 0) { deleteSegmentUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
        assertNull(vm.error.value)
    }

    @Test
    fun `test step time change whose step is gone after a successful stale refresh is dropped without an error`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        fetchScript += { movedUpSegments() }
        observeLoader(vm)
        loaderEvents.clear()
        val callsBeforeChange = fetchCalls

        vm.updateStepTime(stepId = 5, startTime = "09:00", endTime = "10:00")

        assertEquals(callsBeforeChange + 1, fetchCalls)
        coVerify(exactly = 0) { updateStepTimeUseCase(any()) }
        assertEquals(listOf(true, false), loaderEvents)
        assertNull(vm.error.value)
    }

    @Test
    fun `test writes arriving during the stale pre-fetch run in arrival order after it completes`() = runTest {
        val vm = vm()
        staleAfterMutatingSync(vm)
        val fetchRelease = CompletableDeferred<Unit>()
        coEvery { fetchTimelineUseCase(any()) } coAnswers {
            fetchCalls++
            fetchRelease.await()
            movedUpSegments()
        }
        val callsBeforeWrites = fetchCalls

        vm.deleteSegment(2)
        vm.deleteSegment(0)
        coVerify(exactly = 0) { deleteSegmentUseCase(any()) }
        fetchRelease.complete(Unit)

        assertEquals(callsBeforeWrites + 1, fetchCalls)
        coVerifyOrder {
            deleteSegmentUseCase(DeleteSegmentUseCase.Params("trip-hash-fake", 1))
            deleteSegmentUseCase(DeleteSegmentUseCase.Params("trip-hash-fake", 0))
        }
        coVerify(exactly = 2) { deleteSegmentUseCase(any()) }
    }

    private companion object {
        const val GENERIC_ERROR = "generic-error-fake"
    }
}
