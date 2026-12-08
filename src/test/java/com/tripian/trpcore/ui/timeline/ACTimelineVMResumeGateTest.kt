package com.tripian.trpcore.ui.timeline

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.one.api.users.model.LoginResponse
import com.tripian.trpcore.analytics.TRPAnalytics
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.base.host.HostStrategy
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.manager.AvailabilityCheckManager
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityItem
import com.tripian.trpcore.domain.model.itinerary.SegmentDestinationItem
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
import com.tripian.trpcore.ui.common.loader.LottieLoadingText
import com.tripian.trpcore.ui.timeline.mapper.MapItemMapper
import com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pins the open-time resume/recreate gate of the timeline screen: a stored timeline whose own
 * dates do not overlap the incoming reservations is replaced by a new one and never written to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMResumeGateTest {

    private val fetchTimelineUseCase: FetchTimelineUseCase = mockk(relaxed = true)
    private val createTimelineUseCase: CreateTimelineUseCase = mockk(relaxed = true)
    private val waitForGenerationUseCase: WaitForGenerationUseCase = mockk(relaxed = true)
    private val deleteSegmentUseCase: DeleteSegmentUseCase = mockk(relaxed = true)
    private val deleteStepUseCase: DeleteStepUseCase = mockk(relaxed = true)
    private val createSegmentUseCase: CreateSegmentUseCase = mockk(relaxed = true)
    private val updateStepTimeUseCase: UpdateStepTimeUseCase = mockk(relaxed = true)
    private val updateSegmentTimeUseCase: UpdateSegmentTimeUseCase = mockk(relaxed = true)
    private val resolveCityIdsForActivitiesUseCase: ResolveCityIdsForActivitiesUseCase = mockk(relaxed = true)
    private val detectReservedToBookedTransitionUseCase: DetectReservedToBookedTransitionUseCase = mockk(relaxed = true)
    private val syncReservedToBookedUseCase: SyncReservedToBookedUseCase = mockk(relaxed = true)
    private val addMissingBookedActivitiesUseCase: AddMissingBookedActivitiesUseCase = mockk(relaxed = true)
    private val syncBookedActivityTimesUseCase: SyncBookedActivityTimesUseCase = mockk(relaxed = true)
    private val updateDateRangeUseCase: UpdateDateRangeUseCase = mockk(relaxed = true)
    private val removeObsoleteSegmentsUseCase: RemoveObsoleteSegmentsUseCase = mockk(relaxed = true)
    private val preferences: Preferences = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private var previousCore: TRPCore? = null
    private var previousHost: HostStrategy? = null
    private val host = RecordingHost()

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
        previousHost = TRPCore.host
        TRPCore.host = host
        mockkObject(LottieLoadingText.Rotating.Companion)
        every { LottieLoadingText.Rotating.default() } returns LottieLoadingText.Rotating(listOf("loading"))
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } returns true
        every { anyConstructed<Handler>().postDelayed(any(), any()) } returns true
        mockkObject(TRPAnalytics)
        every { TRPAnalytics.log(any(), any()) } just Runs
        every { TRPAnalytics.screen(any(), any()) } just Runs
        coEvery { resolveCityIdsForActivitiesUseCase(any()) } throws java.io.IOException("offline")
        coEvery { createTimelineUseCase(any()) } returns Timeline().apply { tripHash = NEW_HASH }
        coEvery { waitForGenerationUseCase(any()) } returns storedTimeline(NEW_HASH, "2027-05-10", "2027-05-15")
    }

    @After
    fun tearDown() {
        unmockkObject(TRPAnalytics)
        unmockkConstructor(Handler::class)
        unmockkStatic(Log::class)
        unmockkObject(LottieLoadingText.Rotating.Companion)
        previousHost?.let { TRPCore.host = it }
        previousCore?.let { TRPCore.core = it }
        unmockkStatic(TextUtils::class)
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun vm(itinerary: ItineraryWithActivities?, tripHash: String = OLD_HASH): ACTimelineVM {
        val vm = bareVm()
        setField(vm, "_tripHash", tripHash)
        setField(vm, "itinerary", itinerary)
        return vm
    }

    private fun lightLogin(): DoLightLogin {
        val login = mockk<DoLightLogin>(relaxed = true)
        coEvery { login(any()) } returns LoginResponse()
        every { login.resolveUniqueId(any()) } returns "unique-fake"
        return login
    }

    private fun bareVm(): ACTimelineVM {
        val vm = ACTimelineVM(
            doLightLogin = lightLogin(),
            fetchTimelineUseCase = fetchTimelineUseCase,
            createTimelineUseCase = createTimelineUseCase,
            createSegmentUseCase = createSegmentUseCase,
            waitForGenerationUseCase = waitForGenerationUseCase,
            deleteSegmentUseCase = deleteSegmentUseCase,
            deleteStepUseCase = deleteStepUseCase,
            updateStepTimeUseCase = updateStepTimeUseCase,
            updateSegmentTimeUseCase = updateSegmentTimeUseCase,
            getTimelineStepRoutesUseCase = mockk<GetTimelineStepRoutesUseCase>(relaxed = true),
            resolveCitiesUseCase = mockk<ResolveCitiesUseCase>(relaxed = true),
            tripRepository = mockk<TripRepository>(relaxed = true),
            timelineRepository = mockk<TimelineRepository>(relaxed = true),
            preferences = preferences,
            resolveCityIdsForActivitiesUseCase = resolveCityIdsForActivitiesUseCase,
            detectReservedToBookedTransitionUseCase = detectReservedToBookedTransitionUseCase,
            syncReservedToBookedUseCase = syncReservedToBookedUseCase,
            addMissingBookedActivitiesUseCase = addMissingBookedActivitiesUseCase,
            syncBookedActivityTimesUseCase = syncBookedActivityTimesUseCase,
            updateDateRangeUseCase = updateDateRangeUseCase,
            removeObsoleteSegmentsUseCase = removeObsoleteSegmentsUseCase,
            availabilityCheckManager = mockk<AvailabilityCheckManager>(relaxed = true),
            mapItemMapper = mockk<MapItemMapper>(relaxed = true),
            displayItemBuilder = mockk<TimelineDisplayItemBuilder>(relaxed = true)
        )
        vm.strings = mockk<Strings>(relaxed = true)
        vm.miscRepository = mockk<MiscRepository>(relaxed = true) {
            every { isLanguagesLoaded } returns true
        }
        return vm
    }

    private class StateBundle(val bundle: Bundle, val values: MutableMap<String, String>)

    private fun stateBundle(): StateBundle {
        val values = mutableMapOf<String, String>()
        val bundle = mockk<Bundle>(relaxed = true)
        every { bundle.putString(any(), any()) } answers {
            values[firstArg()] = secondArg()
        }
        every { bundle.getString(any()) } answers { values[firstArg()] }
        return StateBundle(bundle, values)
    }

    private fun launchArguments(): Bundle {
        val bundle = mockk<Bundle>(relaxed = true)
        every { bundle.getString(any()) } returns null
        every { bundle.getString(TRPCore.EXTRA_TRIP_HASH) } returns OLD_HASH
        every { bundle.getParcelable<ItineraryWithActivities>(TRPCore.EXTRA_ITINERARY) } returns
            reservedItinerary("2027-05-10", "2027-05-15").copy(destinationItems = emptyList())
        return bundle
    }

    private fun stubFetchBySentinel(vararg ranges: Pair<String, Pair<String, String>>) {
        val byHash = ranges.toMap()
        coEvery { fetchTimelineUseCase(any()) } answers {
            val hash = firstArg<FetchTimelineUseCase.Params>().tripHash
            val (start, end) = byHash.getValue(hash)
            storedTimeline(hash, start, end)
        }
    }

    private fun setField(vm: ACTimelineVM, name: String, value: Any?) {
        val field = ACTimelineVM::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(vm, value)
    }

    private fun reservedItinerary(startDay: String, endDay: String) = ItineraryWithActivities(
        startDatetime = "$startDay 00:00",
        endDatetime = "$endDay 23:59",
        uniqueId = "unique-fake",
        tripianHash = OLD_HASH,
        destinationItems = listOf(
            SegmentDestinationItem(title = "City", coordinate = "41.0,2.0", cityId = 7)
        ),
        tripItems = listOf(
            SegmentActivityItem(
                activityId = "act-1",
                title = "Reserved tour",
                startDatetime = "$startDay 10:00",
                endDatetime = "$startDay 12:00",
                cityId = 7
            )
        )
    )

    private fun storedTimeline(hash: String, startDay: String, endDay: String) = Timeline().apply {
        tripHash = hash
        plans = listOf(TimelinePlan().apply { id = "plan-1"; startDate = "$startDay 00:00"; endDate = "$startDay 23:59" })
        tripProfile = TimelineProfile().apply {
            segments = listOf(
                TimelineSegment().apply {
                    title = "TimelineDate"
                    available = false
                    startDate = "$startDay 00:00"
                    endDate = "$endDay 23:59"
                    segmentType = SegmentType.ITINERARY
                    cityId = 7
                },
                TimelineSegment().apply {
                    title = "Old booked tour"
                    available = true
                    startDate = "$startDay 10:00"
                    endDate = "$startDay 12:00"
                    segmentType = SegmentType.BOOKED_ACTIVITY
                    cityId = 7
                    additionalData = TimelineSegmentAdditionalData().apply { activityId = "act-old" }
                }
            )
        }
    }

    private fun verifyNoSyncWrites() {
        coVerify(exactly = 0) { updateDateRangeUseCase(any()) }
        coVerify(exactly = 0) { addMissingBookedActivitiesUseCase(any()) }
        coVerify(exactly = 0) { syncBookedActivityTimesUseCase(any()) }
        coVerify(exactly = 0) { syncReservedToBookedUseCase(any()) }
        coVerify(exactly = 0) { detectReservedToBookedTransitionUseCase(any()) }
        coVerify(exactly = 0) { removeObsoleteSegmentsUseCase(any()) }
        coVerify(exactly = 0) { deleteSegmentUseCase(any()) }
        coVerify(exactly = 0) { deleteStepUseCase(any()) }
        coVerify(exactly = 0) { createSegmentUseCase(any()) }
        coVerify(exactly = 0) { updateStepTimeUseCase(any()) }
        coVerify(exactly = 0) { updateSegmentTimeUseCase(any()) }
    }

    private fun hasSyncCallWith(hash: String): Boolean = listOf<() -> Unit>(
        { coVerify(atLeast = 1) { updateDateRangeUseCase(match { it.tripHash == hash }) } },
        { coVerify(atLeast = 1) { addMissingBookedActivitiesUseCase(match { it.tripHash == hash }) } },
        { coVerify(atLeast = 1) { syncBookedActivityTimesUseCase(match { it.tripHash == hash }) } },
        { coVerify(atLeast = 1) { syncReservedToBookedUseCase(match { it.tripHash == hash }) } },
        { coVerify(atLeast = 1) { removeObsoleteSegmentsUseCase(match { it.tripHash == hash }) } },
        { coVerify(atLeast = 1) { detectReservedToBookedTransitionUseCase(match { it.timeline.tripHash == hash }) } }
    ).any { check -> runCatching { check() }.isSuccess }

    private fun stubFetch(startDay: String, endDay: String) {
        coEvery { fetchTimelineUseCase(any()) } answers {
            storedTimeline(firstArg<FetchTimelineUseCase.Params>().tripHash, startDay, endDay)
        }
    }

    @Test
    fun `test stored timeline with disjoint dates is recreated and never synced`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11")
        val vm = vm(reservedItinerary("2027-05-10", "2027-05-15"))

        vm.fetchTimeline()

        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        verifyNoSyncWrites()
        coVerify(exactly = 1) { fetchTimelineUseCase(FetchTimelineUseCase.Params(OLD_HASH)) }
        assertEquals(1, host.clearCalls)
        assertEquals(listOf(NEW_HASH), host.createdHashes)
        assertEquals(NEW_HASH, vm.tripHash)
    }

    @Test
    fun `test recreate never hands the old hash to another use case and never shows the old timeline`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11")
        val vm = vm(reservedItinerary("2027-05-10", "2027-05-15"))

        vm.fetchTimeline()

        coVerify(exactly = 0) { waitForGenerationUseCase(match { it.tripHash == OLD_HASH }) }
        coVerify(exactly = 1) { waitForGenerationUseCase(match { it.tripHash == NEW_HASH }) }
        assertEquals(listOf(NEW_HASH), host.createdHashes)
        assertEquals(NEW_HASH, vm.tripHash)
        assertFalse(hasSyncCallWith(OLD_HASH))
        val shown = vm.timeline.value
        assertTrue(shown == null || shown.tripHash == NEW_HASH)
    }

    @Test
    fun `test overlapping stored timeline is resumed and synced`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-05-08", "2027-05-11")
        val vm = vm(reservedItinerary("2027-05-10", "2027-05-15"))

        vm.fetchTimeline()

        coVerify(exactly = 0) { createTimelineUseCase(any()) }
        assertEquals(0, host.clearCalls)
        assertTrue(host.createdHashes.isEmpty())
        assertEquals(OLD_HASH, vm.tripHash)
        assertTrue(hasSyncCallWith(OLD_HASH))
    }

    @Test
    fun `test open without itinerary never recreates or syncs`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11")
        val vm = vm(null)

        vm.fetchTimeline()

        coVerify(exactly = 0) { createTimelineUseCase(any()) }
        assertEquals(0, host.clearCalls)
        verifyNoSyncWrites()
        assertEquals(OLD_HASH, vm.tripHash)
    }

    @Test
    fun `test config change after recreate starts no new flow on the same vm`() = runTest {
        stubFetchBySentinel(OLD_HASH to ("2027-03-08" to "2027-03-11"), NEW_HASH to ("2027-05-10" to "2027-05-15"))
        val vm = bareVm()
        vm.arguments = launchArguments()

        vm.onViewCreated(null)
        val saved = stateBundle()
        vm.onSaveInstanceState(saved.bundle)
        vm.onViewCreated(saved.bundle)

        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        coVerify(exactly = 1) { fetchTimelineUseCase(FetchTimelineUseCase.Params(OLD_HASH)) }
        coVerify(exactly = 0) { fetchTimelineUseCase(FetchTimelineUseCase.Params(NEW_HASH)) }
        assertEquals(1, host.clearCalls)
        assertFalse(hasSyncCallWith(OLD_HASH))
        assertEquals(NEW_HASH, host.storedHash)
        assertEquals(NEW_HASH, vm.tripHash)
    }

    @Test
    fun `test second view creation logs the screen again`() = runTest {
        stubFetchBySentinel(OLD_HASH to ("2027-05-08" to "2027-05-11"))
        val vm = bareVm()
        vm.arguments = launchArguments()

        vm.onViewCreated(null)
        vm.onViewCreated(null)

        verify(exactly = 2) { TRPAnalytics.screen(any(), any()) }
    }

    @Test
    fun `test second view creation while the old fetch is suspended creates exactly once`() = runTest {
        val gate = CompletableDeferred<Timeline>()
        coEvery { fetchTimelineUseCase(any()) } coAnswers { gate.await() }
        val vm = bareVm()
        vm.arguments = launchArguments()

        vm.onViewCreated(null)
        vm.onViewCreated(null)
        gate.complete(storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11"))

        coVerify(exactly = 1) { fetchTimelineUseCase(any()) }
        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        assertEquals(1, host.clearCalls)
        assertEquals(NEW_HASH, vm.tripHash)
    }

    @Test
    fun `test second view creation while create is suspended creates exactly once`() = runTest {
        val gate = CompletableDeferred<Timeline>()
        stubFetchBySentinel(OLD_HASH to ("2027-03-08" to "2027-03-11"), NEW_HASH to ("2027-05-10" to "2027-05-15"))
        coEvery { createTimelineUseCase(any()) } coAnswers { gate.await() }
        val vm = bareVm()
        vm.arguments = launchArguments()

        vm.onViewCreated(null)
        vm.onViewCreated(null)
        gate.complete(Timeline().apply { tripHash = NEW_HASH })

        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        coVerify(exactly = 1) { fetchTimelineUseCase(any()) }
        assertEquals(NEW_HASH, vm.tripHash)
    }

    @Test
    fun `test second view creation while generation wait is suspended starts no extra fetch or sync`() = runTest {
        val gate = CompletableDeferred<Timeline>()
        stubFetchBySentinel(OLD_HASH to ("2027-03-08" to "2027-03-11"), NEW_HASH to ("2027-05-10" to "2027-05-15"))
        coEvery { waitForGenerationUseCase(any()) } coAnswers { gate.await() }
        val vm = bareVm()
        vm.arguments = launchArguments()

        vm.onViewCreated(null)
        vm.onViewCreated(null)
        coVerify(exactly = 1) { fetchTimelineUseCase(any()) }
        verifyNoSyncWrites()
        gate.complete(storedTimeline(NEW_HASH, "2027-05-10", "2027-05-15"))

        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        coVerify(exactly = 1) { waitForGenerationUseCase(any()) }
        assertFalse(hasSyncCallWith(OLD_HASH))
    }

    @Test
    fun `test process death after recreate reopens the new timeline and never the old hash`() = runTest {
        stubFetchBySentinel(OLD_HASH to ("2027-03-08" to "2027-03-11"), NEW_HASH to ("2027-05-10" to "2027-05-15"))
        val first = bareVm()
        first.arguments = launchArguments()
        first.onViewCreated(null)
        val saved = stateBundle()
        first.onSaveInstanceState(saved.bundle)
        assertEquals(NEW_HASH, saved.values[ACTimelineVM.STATE_TRIP_HASH])

        val second = bareVm()
        second.arguments = launchArguments()
        second.onViewCreated(saved.bundle)

        assertReopenedNewTimeline(second)
    }

    @Test
    fun `test open without saved state uses the intent hash`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } answers {
            storedTimeline(firstArg<FetchTimelineUseCase.Params>().tripHash, "2027-05-08", "2027-05-11")
        }
        val vm = bareVm()
        vm.arguments = launchArguments()

        vm.onViewCreated(null)

        coVerify(atLeast = 1) { fetchTimelineUseCase(FetchTimelineUseCase.Params(OLD_HASH)) }
        coVerify(exactly = 0) { fetchTimelineUseCase(FetchTimelineUseCase.Params(NEW_HASH)) }
        coVerify(exactly = 0) { createTimelineUseCase(any()) }
        assertEquals(OLD_HASH, vm.tripHash)
    }

    @Test
    fun `test saved hash with a genuinely new reservation date is still recreated`() = runTest {
        stubFetchBySentinel(OLD_HASH to ("2027-03-08" to "2027-03-11"), NEW_HASH to ("2027-03-08" to "2027-03-11"))
        val vm = bareVm()
        vm.arguments = launchArguments()
        val saved = stateBundle()
        saved.bundle.putString(ACTimelineVM.STATE_TRIP_HASH, NEW_HASH)

        vm.onViewCreated(saved.bundle)

        coVerify(exactly = 1) { fetchTimelineUseCase(FetchTimelineUseCase.Params(NEW_HASH)) }
        coVerify(exactly = 0) { fetchTimelineUseCase(FetchTimelineUseCase.Params(OLD_HASH)) }
        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        assertEquals(1, host.clearCalls)
    }

    @Test
    fun `test saving state with an empty hash writes nothing`() = runTest {
        val vm = bareVm()
        val saved = stateBundle()

        vm.onSaveInstanceState(saved.bundle)

        assertTrue(saved.values.isEmpty())
        verify(exactly = 0) { saved.bundle.putString(any(), any()) }
    }

    private fun assertReopenedNewTimeline(vm: ACTimelineVM) {
        coVerify(exactly = 1) { createTimelineUseCase(any()) }
        assertEquals(1, host.clearCalls)
        assertFalse(hasSyncCallWith(OLD_HASH))
        coVerify(exactly = 1) { fetchTimelineUseCase(FetchTimelineUseCase.Params(OLD_HASH)) }
        coVerify(atLeast = 1) { fetchTimelineUseCase(FetchTimelineUseCase.Params(NEW_HASH)) }
        verify {
            Log.d("TRPReconcile", "open decision=resume existing=2027-05-10..2027-05-15 incoming=2027-05-10..2027-05-15")
        }
        assertEquals(NEW_HASH, host.storedHash)
        assertEquals(NEW_HASH, vm.tripHash)
    }

    @Test
    fun `test create failure on recreate writes nothing and surfaces an error`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11")
        coEvery { createTimelineUseCase(any()) } throws java.io.IOException("offline")
        val vm = vm(reservedItinerary("2027-05-10", "2027-05-15"))

        vm.fetchTimeline()

        verifyNoSyncWrites()
        assertEquals(1, host.clearCalls)
        assertTrue(host.createdHashes.isEmpty())
        assertNotNull(vm.error.value)
        coVerify(exactly = 0) { waitForGenerationUseCase(any()) }
    }

    @Test
    fun `test default host keeps the stored timeline despite disjoint dates`() = runTest {
        val defaultHost = object : HostStrategy() {
            var clears = 0
            override fun clearStoredTripHash(preferences: Preferences) {
                clears++
            }
        }
        TRPCore.host = defaultHost
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11")
        val vm = vm(reservedItinerary("2027-05-10", "2027-05-15"))

        vm.fetchTimeline()

        coVerify(exactly = 0) { createTimelineUseCase(any()) }
        assertEquals(0, defaultHost.clears)
        assertEquals(OLD_HASH, vm.tripHash)
        assertTrue(hasSyncCallWith(OLD_HASH))
    }

    @Test
    fun `test decision is logged with both day ranges`() = runTest {
        coEvery { fetchTimelineUseCase(any()) } returns storedTimeline(OLD_HASH, "2027-03-08", "2027-03-11")
        val vm = vm(reservedItinerary("2027-05-10", "2027-05-15"))

        vm.fetchTimeline()

        verify {
            Log.d("TRPReconcile", "open decision=recreate existing=2027-03-08..2027-03-11 incoming=2027-05-10..2027-05-15")
        }
    }

    /** Host double that recreates on date mismatch and records hash persistence calls. */
    private class RecordingHost : HostStrategy() {
        var clearCalls = 0
        var storedHash = ""
        val createdHashes = mutableListOf<String>()

        override fun recreatesTimelineOnDateMismatch(timeline: Timeline): Boolean = true

        override fun clearStoredTripHash(preferences: Preferences) {
            clearCalls++
            storedHash = ""
        }

        override fun onTimelineCreated(preferences: Preferences, tripHash: String) {
            createdHashes += tripHash
            storedHash = tripHash
        }
    }

    private companion object {
        const val OLD_HASH = "old-hash"
        const val NEW_HASH = "new-hash"
    }
}
