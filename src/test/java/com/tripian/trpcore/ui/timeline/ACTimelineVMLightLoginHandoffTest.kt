package com.tripian.trpcore.ui.timeline

import android.os.Looper
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.LightLoginHandoff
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
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TripRepository
import com.tripian.trpcore.ui.timeline.mapper.MapItemMapper
import com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import io.mockk.coEvery
import io.mockk.coVerify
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pins that the timeline skips its light login only for the identity the splash just logged in. */
@OptIn(ExperimentalCoroutinesApi::class)
class ACTimelineVMLightLoginHandoffTest {

    private val doLightLogin: DoLightLogin = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private var previousCore: TRPCore? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        previousCore = runCatching { TRPCore.core }.getOrNull()
        TRPCore.core = mockk<TRPCore>(relaxed = true)
        every { doLightLogin.resolveUniqueId(any()) } answers { firstArg<String?>().orEmpty().ifEmpty { "device" } }
        every { doLightLogin.currentSessionToken() } returns "token-a"
        LightLoginHandoff.shared.clear()
    }

    @After
    fun tearDown() {
        LightLoginHandoff.shared.clear()
        previousCore?.let { TRPCore.core = it }
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun vm(uniqueId: String?): ACTimelineVM {
        val vm = ACTimelineVM(
            doLightLogin = doLightLogin,
            fetchTimelineUseCase = mockk<FetchTimelineUseCase>(relaxed = true),
            createTimelineUseCase = mockk<CreateTimelineUseCase>(relaxed = true),
            createSegmentUseCase = mockk<CreateSegmentUseCase>(relaxed = true),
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
        vm.miscRepository = mockk<MiscRepository>(relaxed = true)
        ACTimelineVM::class.java.getDeclaredField("uniqueId").apply { isAccessible = true }.set(vm, uniqueId)
        return vm
    }

    private fun login(vm: ACTimelineVM) {
        ACTimelineVM::class.java.getDeclaredMethod("performLightLoginInBackground")
            .apply { isAccessible = true }.invoke(vm)
    }

    private fun isLoggedIn(vm: ACTimelineVM): Boolean =
        ACTimelineVM::class.java.getDeclaredField("isLoggedIn").apply { isAccessible = true }.getBoolean(vm)

    @Test
    fun matchingHandoffSkipsTheLogin() = runTest {
        LightLoginHandoff.shared.mark("identity-a", "token-a", 86_400)
        val vm = vm("identity-a")

        login(vm)

        coVerify(exactly = 0) { doLightLogin(any()) }
        assertTrue(isLoggedIn(vm))
    }

    @Test
    fun missingHandoffRunsTheLogin() = runTest {
        coEvery { doLightLogin(any()) } returns mockk(relaxed = true)
        val vm = vm("identity-a")

        login(vm)

        coVerify(exactly = 1) { doLightLogin(any()) }
        assertTrue(isLoggedIn(vm))
    }

    @Test
    fun accountSwitchLogsInTheRequestedIdentity() = runTest {
        coEvery { doLightLogin(any()) } returns mockk(relaxed = true)
        LightLoginHandoff.shared.mark("identity-b", "token-a", 86_400)

        login(vm("identity-a"))

        coVerify(exactly = 1) { doLightLogin(match { it.uniqueId == "identity-a" }) }
        coVerify(exactly = 0) { doLightLogin(match { it.uniqueId == "identity-b" }) }
    }

    @Test
    fun sameIdentityWithChangedTokenRunsTheLogin() = runTest {
        coEvery { doLightLogin(any()) } returns mockk(relaxed = true)
        LightLoginHandoff.shared.mark("identity-a", "token-old", 86_400)

        login(vm("identity-a"))

        coVerify(exactly = 1) { doLightLogin(match { it.uniqueId == "identity-a" }) }
    }

    @Test
    fun missingSessionTokenRunsTheLogin() = runTest {
        coEvery { doLightLogin(any()) } returns mockk(relaxed = true)
        every { doLightLogin.currentSessionToken() } returns null
        LightLoginHandoff.shared.mark("identity-a", "token-a", 86_400)

        login(vm("identity-a"))

        coVerify(exactly = 1) { doLightLogin(any()) }
    }

    @Test
    fun handoffWithoutUniqueIdMatchesTheDeviceIdentity() = runTest {
        LightLoginHandoff.shared.mark("device", "token-a", 86_400)
        val vm = vm(null)

        login(vm)

        coVerify(exactly = 0) { doLightLogin(any()) }
    }
}
