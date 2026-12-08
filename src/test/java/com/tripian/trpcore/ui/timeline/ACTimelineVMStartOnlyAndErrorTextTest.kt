package com.tripian.trpcore.ui.timeline

import android.os.Looper
import androidx.lifecycle.MutableLiveData
import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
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
import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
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
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import retrofit2.HttpException


import java.net.UnknownHostException
import java.net.SocketTimeoutException
import io.mockk.Runs
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.unmockkObject
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.domain.model.itinerary.SegmentDestinationItem
import com.tripian.trpcore.analytics.TRPAnalytics
import okhttp3.ResponseBody.Companion.toResponseBody

/** Pins start-only segment time updates and the user-facing text of timeline fetch / delete failures. */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMStartOnlyAndErrorTextTest {

    private companion object {
        const val GENERIC_ERROR = "generic error"
        const val NO_NETWORK_ERROR = "no network"
    }

    private val updateStepTimeUseCase: UpdateStepTimeUseCase = mockk(relaxed = true)
    private val updateSegmentTimeUseCase: UpdateSegmentTimeUseCase = mockk(relaxed = true)
    private val fetchTimelineUseCase: FetchTimelineUseCase = mockk(relaxed = true)
    private val deleteSegmentUseCase: DeleteSegmentUseCase = mockk(relaxed = true)
    private val deleteStepUseCase: DeleteStepUseCase = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private var previousCore: TRPCore? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        mockkStatic(android.text.TextUtils::class)
        every { android.text.TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        previousCore = runCatching { TRPCore.core }.getOrNull()
        TRPCore.core = mockk<TRPCore>(relaxed = true)
        coEvery { updateSegmentTimeUseCase(any()) } returns com.tripian.trpcore.repository.base.ResponseModelBase()
        mockkObject(TRPAnalytics)
        every { TRPAnalytics.log(any(), any()) } just Runs
    }

    @After
    fun tearDown() {
        unmockkObject(TRPAnalytics)
        previousCore?.let { TRPCore.core = it }
        unmockkStatic(android.text.TextUtils::class)
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun reservedSegment() = TimelineSegment().apply {
        segmentType = SegmentType.RESERVED_ACTIVITY
        startDate = "2024-05-01 09:00"
        endDate = "2024-05-01 18:00"
        additionalData = TimelineSegmentAdditionalData().apply {
            startDatetime = "2024-05-01T09:00:00"
            endDatetime = "2024-05-01T18:00:00"
        }
    }

    private fun timelineWith(segment: TimelineSegment) = Timeline().apply {
        tripHash = "trip-1"
        plans = listOf(TimelinePlan())
        tripProfile = TimelineProfile().apply { segments = listOf(segment) }
    }

    private fun httpError() = HttpException(
        retrofit2.Response.error<Any>(500, "{}".toResponseBody(null))
    )

    private fun vm(): ACTimelineVM {
        val vm = ACTimelineVM(
            doLightLogin = mockk<DoLightLogin>(relaxed = true),
            fetchTimelineUseCase = fetchTimelineUseCase,
            createTimelineUseCase = mockk<CreateTimelineUseCase>(relaxed = true),
            createSegmentUseCase = mockk<CreateSegmentUseCase>(relaxed = true),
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
            updateDateRangeUseCase = mockk<UpdateDateRangeUseCase>(relaxed = true),
            removeObsoleteSegmentsUseCase = mockk<RemoveObsoleteSegmentsUseCase>(relaxed = true),
            availabilityCheckManager = mockk<AvailabilityCheckManager>(relaxed = true),
            mapItemMapper = mockk<MapItemMapper>(relaxed = true),
            displayItemBuilder = mockk<TimelineDisplayItemBuilder>(relaxed = true)
        )
        vm.strings = mockk<Strings>(relaxed = true)
        vm.miscRepository = mockk<MiscRepository>(relaxed = true).also {
            every { it.getLanguageValueForKey(LanguageConst.COMMON_ERROR) } returns GENERIC_ERROR
            every { it.getLanguageValueForKey(LanguageConst.NO_NETWORK) } returns NO_NETWORK_ERROR
        }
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
    fun `test updateSegmentTime with null end time still sends a start-only update`() = runTest {
        val vm = vm()
        val segment = reservedSegment()
        seedTimeline(vm, timelineWith(segment), "trip-1")
        coEvery { fetchTimelineUseCase(any()) } throws RuntimeException("offline")

        vm.updateSegmentTime(segment, 0, "10:00", null)

        coVerify(exactly = 1) {
            updateSegmentTimeUseCase(
                withArg { params ->
                    assertEquals("10:00", params.newStartTime)
                    assertNull(params.newEndTime)
                }
            )
        }
    }

    @Test
    fun `test updateSegmentTime with null end time reports success to the inline callback`() = runTest {
        val vm = vm()
        val segment = reservedSegment()
        seedTimeline(vm, timelineWith(segment), "trip-1")
        coEvery { fetchTimelineUseCase(any()) } throws RuntimeException("offline")
        var result: Boolean? = null

        vm.updateSegmentTime(segment, 0, "10:00", null, onInlineResult = { result = it })

        assertEquals(true, result)
    }

    @Test
    fun `test updateSegmentTime with null end time sets the cached end to the start when refetch fails`() = runTest {
        val vm = vm()
        val segment = reservedSegment()
        seedTimeline(vm, timelineWith(segment), "trip-1")
        coEvery { fetchTimelineUseCase(any()) } throws RuntimeException("offline")

        vm.updateSegmentTime(segment, 0, "10:00", null)

        assertEquals("2024-05-01 10:00", segment.startDate)
        assertEquals("2024-05-01 10:00", segment.endDate)
        assertEquals("2024-05-01 10:00", segment.additionalData?.startDatetime)
        assertEquals("2024-05-01 10:00", segment.additionalData?.endDatetime)
    }

    @Test
    fun `test updateSegmentTime with an end time still updates the cached end when refetch fails`() = runTest {
        val vm = vm()
        val segment = reservedSegment()
        seedTimeline(vm, timelineWith(segment), "trip-1")
        coEvery { fetchTimelineUseCase(any()) } throws RuntimeException("offline")

        vm.updateSegmentTime(segment, 0, "10:00", "11:00")

        assertEquals("2024-05-01 11:00", segment.endDate)
    }

    @Test
    fun `test updateSegmentTime with null start reports failure and sends nothing`() = runTest {
        val vm = vm()
        val segment = reservedSegment()
        seedTimeline(vm, timelineWith(segment), "trip-1")
        var result: Boolean? = null

        vm.updateSegmentTime(segment, 0, null, "11:00", onInlineResult = { result = it })

        assertEquals(false, result)
        coVerify(exactly = 0) { updateSegmentTimeUseCase(any()) }
    }

    @Test
    fun `test fetchTimeline server failure shows the common error text`() = runTest {
        val vm = vm()
        coEvery { fetchTimelineUseCase(any()) } throws httpError()

        vm.fetchTimeline()

        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test fetchTimeline network failure shows the no network text`() = runTest {
        val vm = vm()
        coEvery { fetchTimelineUseCase(any()) } throws UnknownHostException("host")

        vm.fetchTimeline()

        assertEquals(NO_NETWORK_ERROR, vm.error.value)
    }

    @Test
    fun `test deleteSegment server failure shows the common error text`() = runTest {
        val vm = vm()
        coEvery { deleteSegmentUseCase(any()) } throws httpError()

        vm.deleteSegment(0)

        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test deleteSegment network failure shows the no network text`() = runTest {
        val vm = vm()
        coEvery { deleteSegmentUseCase(any()) } throws UnknownHostException("host")

        vm.deleteSegment(0)

        assertEquals(NO_NETWORK_ERROR, vm.error.value)
    }

    @Test
    fun `test deleteStep server failure shows the common error text`() = runTest {
        val vm = vm()
        coEvery { deleteStepUseCase(any()) } throws RuntimeException("boom")

        vm.deleteStep(5)

        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test deleteStep network failure shows the no network text`() = runTest {
        val vm = vm()
        coEvery { deleteStepUseCase(any()) } throws SocketTimeoutException("slow")

        vm.deleteStep(5)

        assertEquals(NO_NETWORK_ERROR, vm.error.value)
    }

    private fun proceed(vm: ACTimelineVM) {
        val m = ACTimelineVM::class.java.getDeclaredMethod("proceedWithTimelineOperations")
        m.isAccessible = true
        m.invoke(vm)
    }

    private fun setItinerary(vm: ACTimelineVM, itinerary: ItineraryWithActivities) {
        val f = ACTimelineVM::class.java.getDeclaredField("itinerary")
        f.isAccessible = true
        f.set(vm, itinerary)
    }

    @Test
    fun `test start with no trip hash and no itinerary shows the common error text`() {
        val vm = vm()

        proceed(vm)

        assertEquals(GENERIC_ERROR, vm.error.value)
    }

    @Test
    fun `test start with no destination coordinates shows the common error text`() {
        val vm = vm()
        setItinerary(
            vm,
            ItineraryWithActivities(
                startDatetime = "2024-05-01 09:00",
                endDatetime = "2024-05-02 18:00",
                uniqueId = "u1",
                destinationItems = listOf(SegmentDestinationItem(title = "X", coordinate = ""))
            )
        )

        proceed(vm)

        assertEquals(GENERIC_ERROR, vm.error.value)
    }
}
