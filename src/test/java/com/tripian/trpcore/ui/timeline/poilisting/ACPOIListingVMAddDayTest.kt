package com.tripian.trpcore.ui.timeline.poilisting

import android.os.Looper
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.pois.model.Poi
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.trpcore.domain.GetPoiCategories
import com.tripian.trpcore.domain.manager.POICategoryManager
import com.tripian.trpcore.domain.model.timeline.AddPlanData
import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.usecase.timeline.CheckAddPlanScheduleUseCase
import com.tripian.trpcore.domain.usecase.timeline.CreateManualPoiSegmentUseCase
import com.tripian.trpcore.domain.usecase.timeline.FetchTimelineUseCase
import com.tripian.trpcore.domain.usecase.timeline.SearchPOIsUseCase
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.repository.PoiRepository
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.ui.timeline.TimeSelectionConfirmRule
import com.tripian.trpcore.ui.timeline.addplan.TimePickerHints
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.Strings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/**
 * Pins the add-mode day handling of [ACPOIListingVM]: the inline message follows the day
 * picked in the time sheet and the add chain runs on that day while the listing's own day
 * and city stay put.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ACPOIListingVMAddDayTest {

    private val originalZone: TimeZone = TimeZone.getDefault()
    private val mainLooper: Looper = mockk(relaxed = true)

    private val createUseCase: CreateManualPoiSegmentUseCase = mockk(relaxed = true)
    private val fetchTimelineUseCase: FetchTimelineUseCase = mockk(relaxed = true)
    private val checkUseCase: CheckAddPlanScheduleUseCase = mockk(relaxed = true)
    private val timelineRepository: TimelineRepository = mockk(relaxed = true)
    private val seenDaySlots = mutableListOf<List<PlannedTimeSlot>>()

    private val futureDayA = day(2099, 1, 1)
    private val futureDayB = day(2099, 1, 2)
    private val futureDayC = day(2099, 1, 3)
    private val pastDay = day(2020, 1, 1)
    private val tripDays = listOf(futureDayA, futureDayB, futureDayC)

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Looper::class)
        every { Looper.getMainLooper() } returns mainLooper
        every { Looper.myLooper() } returns mainLooper
        every { mainLooper.thread } returns Thread.currentThread()
        mockkObject(POICategoryManager)
        mockkObject(TimePickerHints)
        every { TimePickerHints.pastTimesUnavailableText() } returns "past"
        every { POICategoryManager.prefetchIfNeeded(any(), any()) } returns Unit
        coEvery { fetchTimelineUseCase(any()) } returns Timeline()
        coEvery { createUseCase(any()) } returns mockk(relaxed = true)
        every { checkUseCase.resolveWithoutRoutes(any()) } answers {
            val params = firstArg<CheckAddPlanScheduleUseCase.Params>()
            seenDaySlots += params.daySlots
            AddPlanScheduleWarning(conflicts = params.daySlots)
        }
    }

    @After
    fun tearDown() {
        unmockkObject(POICategoryManager)
        unmockkObject(TimePickerHints)
        unmockkObject(CityTimeZones)
        unmockkStatic(Looper::class)
        Dispatchers.resetMain()
        TimeZone.setDefault(originalZone)
    }

    private fun day(year: Int, month: Int, dayOfMonth: Int): Date =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, dayOfMonth, 12, 0, 0)
        }.time

    private fun poi(poiId: String = "poi-1") = Poi().apply {
        id = poiId
        name = "Place"
    }

    private fun slot(start: String, end: String, dayKey: String): PlannedTimeSlot {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        return PlannedTimeSlot("s", "Other plan", format.parse("$dayKey $start")!!, format.parse("$dayKey $end")!!)
    }

    private fun vm(
        listingDay: Date = futureDayA,
        planned: Map<String, List<String>> = emptyMap(),
        slots: Map<String, List<PlannedTimeSlot>> = emptyMap()
    ): ACPOIListingVM {
        val city = mockk<City>(relaxed = true) {
            every { id } returns 1
            every { timezone } returns "Europe/Madrid"
        }
        val vm = ACPOIListingVM(
            searchPOIsUseCase = mockk<SearchPOIsUseCase>(relaxed = true),
            createManualPoiSegmentUseCase = createUseCase,
            fetchTimelineUseCase = fetchTimelineUseCase,
            getPoiCategoriesUseCase = mockk<GetPoiCategories>(relaxed = true),
            poiRepository = mockk<PoiRepository>(relaxed = true),
            timelineRepository = timelineRepository,
            checkAddPlanScheduleUseCase = checkUseCase
        )
        vm.strings = mockk<Strings>(relaxed = true)
        vm.miscRepository = mockk<MiscRepository>(relaxed = true).also {
            every { it.getLanguageValueForKey(any()) } answers { firstArg() }
        }
        val planData = AddPlanData(
            selectedDay = listingDay,
            selectedDayIndex = tripDays.indexOfFirst { PoiAddDayRules.dayKey(it) == PoiAddDayRules.dayKey(listingDay) },
            selectedCity = city,
            availableDays = tripDays
        )
        vm.initialize(planData, "trip", POIListingType.PLACES_OF_INTEREST, planned, slots)
        return vm
    }

    private fun kind(vm: ACPOIListingVM) = vm.addInlineState.value?.kind

    @Test
    fun testPastStartIsPastTimeAndBlocksConfirm() {
        val vm = vm()
        vm.onTimeSelectionChanged(poi(), pastDay, "10:00", "11:00")
        assertEquals(PoiAddInlineKind.PAST_TIME, kind(vm))
        assertTrue(vm.addInlineState.value!!.blocksConfirm)
        assertNotNull(vm.addInlineState.value!!.text)
    }

    @Test
    fun testPastStartConfirmIsNeverWritten() {
        val vm = vm(listingDay = futureDayA)
        vm.onTimeConfirmed(poi(), pastDay, "10:00", "11:00")
        coVerify(exactly = 0) { createUseCase(any()) }
        assertNotNull(vm.addSegmentError.value)
    }

    @Test
    fun testEarlyStartOnCityTodayBlocksAndSwitchingBackToAFutureDayClearsIt() {
        val now = Calendar.getInstance(TimeZone.getTimeZone("Europe/Madrid")).apply {
            clear()
            set(2030, Calendar.JUNE, 15, 10, 0, 0)
        }
        mockkObject(CityTimeZones)
        every { CityTimeZones.nowInCity(any()) } returns now
        val candidates = mutableListOf<String>()
        val hhmm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        every { checkUseCase.resolveWithoutRoutes(any()) } answers {
            val candidate = firstArg<CheckAddPlanScheduleUseCase.Params>().candidate
            candidates += "${hhmm.format(candidate.start)}-${hhmm.format(candidate.end)}"
            AddPlanScheduleWarning(conflicts = emptyList())
        }
        val today = day(2030, 6, 15)
        val future = day(2030, 6, 16)
        val vm = vm()

        vm.onTimeSelectionChanged(poi(), future, "08:00", "09:00")
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
        assertTrue(TimeSelectionConfirmRule.canConfirm("08:00", "09:00", false, false, vm.addInlineState.value!!.blocksConfirm))

        vm.onTimeSelectionChanged(poi(), today, "08:00", "09:00")
        val onToday = vm.addInlineState.value!!
        assertEquals(PoiAddInlineKind.PAST_TIME, onToday.kind)
        assertEquals("past", onToday.text)
        assertFalse(TimeSelectionConfirmRule.canConfirm("08:00", "09:00", false, false, onToday.blocksConfirm))
        assertEquals("08:00-09:00", candidates.last())

        vm.onTimeSelectionChanged(poi(), future, "08:00", "09:00")
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
        assertNull(vm.addInlineState.value!!.text)
        assertTrue(TimeSelectionConfirmRule.canConfirm("08:00", "09:00", false, false, vm.addInlineState.value!!.blocksConfirm))
        assertEquals(listOf("08:00-09:00", "08:00-09:00", "08:00-09:00"), candidates)

        val params = slot<CreateManualPoiSegmentUseCase.Params>()
        coEvery { createUseCase(capture(params)) } returns mockk(relaxed = true)
        vm.onTimeConfirmed(poi(), future, "08:00", "09:00")
        assertEquals(PoiAddDayRules.dayKey(future), params.captured.selectedDate)
        assertEquals("08:00", params.captured.startTime)
        assertEquals("09:00", params.captured.endTime)
    }

    @Test
    fun testFutureStartIsNotPast() {
        val vm = vm()
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:00", "11:00")
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
    }

    @Test
    fun testPickingADayThatHoldsThePlaceShowsDuplicateAndBlocks() {
        val vm = vm(planned = mapOf(PoiAddDayRules.dayKey(futureDayB) to listOf("poi-1")))
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:00", "11:00")
        assertEquals(PoiAddInlineKind.DUPLICATE, kind(vm))
        assertTrue(vm.addInlineState.value!!.blocksConfirm)
    }

    @Test
    fun testSwitchingToAnotherDayClearsTheDuplicate() {
        val vm = vm(planned = mapOf(PoiAddDayRules.dayKey(futureDayB) to listOf("poi-1")))
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:00", "11:00")
        vm.onTimeSelectionChanged(poi(), futureDayC, "10:00", "11:00")
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
        assertTrue(!vm.addInlineState.value!!.blocksConfirm)
    }

    @Test
    fun testDuplicateOnConfirmIsRejectedWithoutWriting() {
        val vm = vm(planned = mapOf(PoiAddDayRules.dayKey(futureDayB) to listOf("poi-1")))
        vm.onTimeConfirmed(poi(), futureDayB, "10:00", "11:00")
        coVerify(exactly = 0) { createUseCase(any()) }
    }

    @Test
    fun testDuplicateOnListingDayDoesNotBlockAnotherDay() {
        val vm = vm(
            listingDay = futureDayA,
            planned = mapOf(PoiAddDayRules.dayKey(futureDayA) to listOf("poi-1"))
        )
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:00", "11:00")
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
    }

    @Test
    fun testConflictIsEvaluatedAgainstTheTargetDaySlots() {
        val keyB = PoiAddDayRules.dayKey(futureDayB)
        val slotB = slot("10:00", "12:00", keyB)
        val vm = vm(listingDay = futureDayA, slots = mapOf(keyB to listOf(slotB)))
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:30", "11:30")
        assertEquals(listOf(slotB), seenDaySlots.last())
        assertEquals(PoiAddInlineKind.CONFLICT, kind(vm))
        assertTrue(!vm.addInlineState.value!!.blocksConfirm)
    }

    @Test
    fun testDayWithoutSlotsHasNoConflictEvenWhenAnotherDayDoes() {
        val keyB = PoiAddDayRules.dayKey(futureDayB)
        val vm = vm(listingDay = futureDayA, slots = mapOf(keyB to listOf(slot("10:00", "12:00", keyB))))
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:30", "11:30")
        vm.onTimeSelectionChanged(poi(), futureDayA, "10:30", "11:30")
        assertTrue(seenDaySlots.last().isEmpty())
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
    }

    @Test
    fun testDuplicateTakesPriorityOverConflict() {
        val keyB = PoiAddDayRules.dayKey(futureDayB)
        val vm = vm(
            planned = mapOf(keyB to listOf("poi-1")),
            slots = mapOf(keyB to listOf(slot("10:00", "12:00", keyB)))
        )
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:30", "11:30")
        assertEquals(PoiAddInlineKind.DUPLICATE, kind(vm))
    }

    @Test
    fun testPastTakesPriorityOverConflict() {
        val keyPast = PoiAddDayRules.dayKey(pastDay)
        val vm = vm(slots = mapOf(keyPast to listOf(slot("10:00", "12:00", keyPast))))
        vm.onTimeSelectionChanged(poi(), pastDay, "10:30", "11:30")
        assertEquals(PoiAddInlineKind.PAST_TIME, kind(vm))
    }

    @Test
    fun testThreeArgOverloadUsesTheListingDay() {
        val vm = vm(
            listingDay = futureDayA,
            planned = mapOf(PoiAddDayRules.dayKey(futureDayA) to listOf("poi-1"))
        )
        vm.onTimeSelectionChanged(poi(), "10:00", "11:00")
        assertEquals(PoiAddInlineKind.DUPLICATE, kind(vm))
    }

    @Test
    fun testResetPublishesNone() {
        val vm = vm(planned = mapOf(PoiAddDayRules.dayKey(futureDayB) to listOf("poi-1")))
        vm.onTimeSelectionChanged(poi(), futureDayB, "10:00", "11:00")
        vm.resetConflictWarning()
        assertEquals(PoiAddInlineState.NONE, vm.addInlineState.value)
    }

    @Test
    fun testAddChainUsesTheTargetDay() {
        val vm = vm(listingDay = futureDayA)
        val params = slot<CreateManualPoiSegmentUseCase.Params>()
        coEvery { createUseCase(capture(params)) } returns mockk(relaxed = true)
        vm.onTimeConfirmed(poi(), futureDayB, "10:00", "11:00")
        assertEquals(PoiAddDayRules.dayKey(futureDayB), params.captured.selectedDate)
        assertEquals(1, params.captured.cityId)
        assertEquals(futureDayB, vm.addedToItinerarySuccess.value?.selectedDate)
    }

    @Test
    fun testAfterAddTheTargetDayIsDuplicateAndTheListingDayIsNot() {
        val vm = vm(listingDay = futureDayA)
        vm.onTimeConfirmed(poi(), futureDayB, "10:00", "11:00")
        vm.onTimeSelectionChanged(poi(), futureDayB, "14:00", "15:00")
        assertEquals(PoiAddInlineKind.DUPLICATE, kind(vm))
        vm.onTimeSelectionChanged(poi(), futureDayA, "14:00", "15:00")
        assertEquals(PoiAddInlineKind.NONE, kind(vm))
    }

    @Test
    fun testAfterAddTheNewSlotCountsForTheTargetDayOnly() {
        val vm = vm(listingDay = futureDayA)
        vm.onTimeConfirmed(poi(), futureDayB, "10:00", "11:00")
        vm.onTimeSelectionChanged(poi("poi-2"), futureDayB, "10:30", "11:30")
        assertEquals(1, seenDaySlots.last().size)
        vm.onTimeSelectionChanged(poi("poi-2"), futureDayA, "10:30", "11:30")
        assertTrue(seenDaySlots.last().isEmpty())
    }

    @Test
    fun testListingDayAndSelectedDayIndexAreUnchangedByAnAddOnAnotherDay() {
        val vm = vm(listingDay = futureDayA)
        vm.onTimeConfirmed(poi(), futureDayC, "10:00", "11:00")
        assertEquals(futureDayA, vm.getSelectedDate())
        assertEquals(0, vm.getSelectedDayIndex())
    }

    @Test
    fun testAddedDayIndexIsTheIndexOfTheTargetDay() {
        val vm = vm(listingDay = futureDayA)
        assertEquals(2, vm.addedDayIndex(futureDayC))
        assertEquals(1, vm.addedDayIndex(futureDayB))
    }

    @Test
    fun testAddedDayIndexFallsBackToTheListingDayIndex() {
        val vm = vm(listingDay = futureDayB)
        assertEquals(1, vm.addedDayIndex(day(2099, 6, 6)))
    }

    @Test
    fun testGetAvailableDaysAndPreselectedIndex() {
        val vm = vm(listingDay = futureDayC)
        assertEquals(2, PoiAddDayRules.indexOfDay(vm.getAvailableDays(), vm.getSelectedDate()))
    }

    @Test
    fun testListingDayAbsentFromTripDaysGivesNoPicker() {
        val vm = vm(listingDay = day(2099, 6, 6))
        assertEquals(-1, PoiAddDayRules.indexOfDay(vm.getAvailableDays(), vm.getSelectedDate()))
    }
}
