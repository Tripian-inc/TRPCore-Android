package com.tripian.trpcore.ui.timeline

import android.os.Looper
import com.google.gson.Gson
import com.tripian.one.api.cities.model.City
import com.tripian.trpcore.base.ApiErrorMapper
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.manager.AvailabilityCheckManager
import com.tripian.trpcore.domain.model.timeline.AddPlanData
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
import com.tripian.trpcore.repository.TripianUserRepository
import com.tripian.trpcore.repository.base.ErrorModel
import com.tripian.trpcore.ui.timeline.mapper.MapItemMapper
import com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import io.mockk.coEvery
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.ConnectException
import java.util.Calendar

/** Smart Recommendation add failures must show only the NO_NETWORK or COMMON_ERROR text. */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMSmartCreateErrorTest {

    private companion object {
        const val COMMON = "common error text"
        const val NO_NET = "no network text"
        const val RAW = "raw server text"
    }

    private val createSegmentUseCase: CreateSegmentUseCase = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private val misc: MiscRepository = mockk(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        every { misc.getLanguageValueForKey(LanguageConst.COMMON_ERROR) } returns COMMON
        every { misc.getLanguageValueForKey(LanguageConst.NO_NETWORK) } returns NO_NET
    }

    @After
    fun tearDown() {
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun vm(): ACTimelineVM {
        val vm = ACTimelineVM(
            doLightLogin = mockk<DoLightLogin>(relaxed = true),
            fetchTimelineUseCase = mockk<FetchTimelineUseCase>(relaxed = true),
            createTimelineUseCase = mockk<CreateTimelineUseCase>(relaxed = true),
            createSegmentUseCase = createSegmentUseCase,
            waitForGenerationUseCase = mockk<WaitForGenerationUseCase>(relaxed = true),
            deleteSegmentUseCase = mockk<DeleteSegmentUseCase>(relaxed = true),
            deleteStepUseCase = mockk<DeleteStepUseCase>(relaxed = true),
            updateStepTimeUseCase = mockk<UpdateStepTimeUseCase>(relaxed = true),
            updateSegmentTimeUseCase = mockk<UpdateSegmentTimeUseCase>(relaxed = true),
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
        vm.miscRepository = misc
        return vm
    }

    private fun data(): AddPlanData {
        val city = Gson().fromJson("{\"id\":7,\"name\":\"X\",\"timezone\":\"UTC\"}", City::class.java)
        val future = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 30) }.time
        return AddPlanData(selectedCity = city, selectedDay = future, startTime = "10:00", endTime = "18:00")
    }

    private fun httpException(): HttpException {
        val body = "{\"message\":\"$RAW\"}".toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(500, body))
    }

    private fun failWith(error: Throwable): String? {
        coEvery { createSegmentUseCase(any()) } throws error
        val vm = vm()
        vm.createSmartRecommendationSegment(data())
        return vm.smartCreateError.value
    }

    @Test
    fun `smart add shows common error for http failure with server message`() = runTest {
        assertEquals(COMMON, failWith(httpException()))
    }

    @Test
    fun `smart add shows common error for error model carrying raw server text`() = runTest {
        assertEquals(COMMON, failWith(ErrorModel(RAW)))
    }

    @Test
    fun `smart add shows common error for generic exception message`() = runTest {
        assertEquals(COMMON, failWith(RuntimeException(RAW)))
    }

    @Test
    fun `smart add shows no network text for raw connect exception`() = runTest {
        assertEquals(NO_NET, failWith(ConnectException("refused")))
    }

    @Test
    fun `smart add shows no network text for error model mapped from connect exception`() = runTest {
        val mapped = ApiErrorMapper.map(ConnectException(), misc, mockk<TripianUserRepository>(relaxed = true))
        assertEquals(NO_NET, failWith(mapped))
    }
}
