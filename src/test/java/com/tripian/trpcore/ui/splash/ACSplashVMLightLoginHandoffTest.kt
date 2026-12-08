package com.tripian.trpcore.ui.splash

import android.os.Bundle
import android.os.Looper
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.tour.model.TourProduct
import com.tripian.one.api.tour.model.TourProductLookupResponse
import com.tripian.one.api.users.model.LoginResponse
import com.tripian.one.api.users.model.Token
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.base.host.HostStrategy
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.LightLoginHandoff
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.domain.usecase.timeline.LookupTourProductUseCase
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TripRepository
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.Strings
import com.tripian.trpcore.util.ViewListener
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pins that the splash marks its successful light login for the timeline only when it moves on. */
@OptIn(ExperimentalCoroutinesApi::class)
class ACSplashVMLightLoginHandoffTest {

    private val miscRepository: MiscRepository = mockk(relaxed = true)
    private val timelineRepository: TimelineRepository = mockk(relaxed = true)
    private val doLightLogin: DoLightLogin = mockk(relaxed = true)
    private val mainLooper: Looper = mockk(relaxed = true)
    private val originalHost = TRPCore.host

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        TRPCore.host = mockk<HostStrategy>(relaxed = true) {
            every { createsTimelineFromScratchOnEmpty() } returns true
        }
        coEvery { timelineRepository.getUserTimelinesAsync(any(), any(), any()) } returns emptyList()
        coEvery { miscRepository.waitForLanguagesLoadedAsync() } returns true
        every { miscRepository.isLanguagesLoaded } returns true
        every { doLightLogin.resolveUniqueId(any()) } answers { firstArg<String?>().orEmpty().ifEmpty { "device" } }
        every { doLightLogin.currentSessionToken() } returns "token-guest"
        coEvery { doLightLogin(any()) } returns loginResponse("token-a", 86_400)
        LightLoginHandoff.shared.clear()
    }

    @After
    fun tearDown() {
        LightLoginHandoff.shared.clear()
        TRPCore.host = originalHost
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
    }

    private fun loginResponse(idToken: String?, expiresIn: Int?): LoginResponse =
        LoginResponse().apply {
            data = Token().apply {
                this.idToken = idToken
                this.expiresIn = expiresIn
            }
        }

    private fun vm(
        tripRepository: TripRepository = mockk(relaxed = true),
        lookupTourProductUseCase: LookupTourProductUseCase = mockk(relaxed = true),
        reservations: String? = null
    ): ACSplashVM {
        val vm = ACSplashVM(
            doLightLogin = doLightLogin,
            tripRepository = tripRepository,
            timelineRepository = timelineRepository,
            lookupTourProductUseCase = lookupTourProductUseCase,
            preferences = mockk<Preferences>(relaxed = true)
        )
        vm.strings = mockk<Strings>(relaxed = true)
        vm.miscRepository = miscRepository
        vm.viewListener = mockk<ViewListener>(relaxed = true)
        vm.arguments = mockk<Bundle> {
            every { getString(any()) } returns null
            every { getString("uniqueId") } returns "identity-a"
            every { getString("language") } returns "es"
            every { getString("reservations") } returns reservations
        }
        return vm
    }

    private fun start(vm: ACSplashVM = vm()) {
        vm.onViewCreated(null)
    }

    @Test
    fun createFromScratchBranchMarksTheLoginsTokenNotTheCurrentSession() = runTest {
        start()
        runCurrent()

        assertTrue(LightLoginHandoff.shared.consume("identity-a", "token-a"))
    }

    @Test
    fun createFromScratchHandoffIsNotValidForTheGuestSessionToken() = runTest {
        start()
        runCurrent()

        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-guest"))
    }

    @Test
    fun itineraryBranchMarksTheLoginsToken() = runTest {
        val lookup = mockk<LookupTourProductUseCase> {
            coEvery { this@mockk.invoke(any()) } returns mockk<TourProductLookupResponse> {
                every { data } returns TourProduct().apply { cityId = 42 }
            }
        }
        val tripRepository = mockk<TripRepository>(relaxed = true) {
            every { getCachedCityById(42) } returns mockk<City>(relaxed = true)
        }
        val vm = vm(
            tripRepository = tripRepository,
            lookupTourProductUseCase = lookup,
            reservations = "[{\"ProductId\":123,\"Title\":\"Tour\",\"Date\":\"2026-12-01T10:00:00\"}]"
        )
        var itineraryEvents = 0
        vm.onItineraryReady.observeForever { itineraryEvents++ }

        start(vm)
        runCurrent()

        assertEquals(1, itineraryEvents)
        assertTrue(LightLoginHandoff.shared.consume("identity-a", "token-a"))
    }

    @Test
    fun loginResponseWithoutDataDoesNotMarkTheHandoff() = runTest {
        coEvery { doLightLogin(any()) } returns LoginResponse()

        start()
        runCurrent()

        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-a"))
        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-guest"))
    }

    @Test
    fun loginResponseWithoutTokenDoesNotMarkTheHandoff() = runTest {
        coEvery { doLightLogin(any()) } returns loginResponse(null, 86_400)

        start()
        runCurrent()

        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-guest"))
    }

    @Test
    fun loginResponseWithoutExpiryDoesNotMarkTheHandoff() = runTest {
        coEvery { doLightLogin(any()) } returns loginResponse("token-a", null)

        start()
        runCurrent()

        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-a"))
    }

    @Test
    fun failedLightLoginDoesNotMarkTheHandoff() = runTest {
        coEvery { doLightLogin(any()) } throws RuntimeException("light login failed")

        start()
        runCurrent()

        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-a"))
    }

    @Test
    fun unresolvableDestinationDoesNotMarkTheHandoff() = runTest {
        every { TRPCore.host.createsTimelineFromScratchOnEmpty() } returns false

        start()
        runCurrent()

        assertFalse(LightLoginHandoff.shared.consume("identity-a", "token-a"))
    }
}
