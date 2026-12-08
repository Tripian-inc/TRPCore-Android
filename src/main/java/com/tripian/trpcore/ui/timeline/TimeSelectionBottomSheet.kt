package com.tripian.trpcore.ui.timeline

import android.os.Bundle
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import com.tripian.trpcore.R
import com.tripian.trpcore.base.BaseSimpleBottomSheet
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.databinding.BottomSheetTimeSelectionBinding
import com.tripian.trpcore.ui.timeline.adapter.DayFilterAdapter
import com.tripian.trpcore.ui.timeline.addplan.MaterialTimePickerHelper
import com.tripian.trpcore.ui.timeline.addplan.TimePickerHints
import com.tripian.trpcore.ui.timeline.addplan.showComposeTimePicker
import com.tripian.trpcore.ui.timeline.poilisting.PoiAddDayRules
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.OpeningHours
import com.tripian.trpcore.util.extensions.getSerializableCompat
import java.util.Date

/**
 * Bottom sheet for time range selection (start + end time)
 * Uses ComposeTimePickerDialog for individual time selection
 */
class TimeSelectionBottomSheet : BaseSimpleBottomSheet<BottomSheetTimeSelectionBinding>(
    BottomSheetTimeSelectionBinding::inflate
) {
    private var startTime: String? = null  // Format: "HH:mm"
    private var endTime: String? = null    // Format: "HH:mm"
    // Earliest selectable "HH:mm" for the edited item's day in its city timezone
    // (null = no floor / future day). Blocks moving an activity into the past.
    private var minTime: String? = null
    // Suggested "HH:mm" the start-time picker opens on when [startTime] is null;
    // never a restriction, purely a prefill (see CityTimeZones.defaultStartTime).
    private var defaultStartTime: String? = null
    // Raw POI `hours` string and the day being planned. Both are needed to warn when
    // the selection falls outside that day's opening hours; absent = no warning.
    private var openingHours: String? = null
    private var selectedDay: Date? = null
    private var timeZoneId: String? = null
    private var allowMissingEndTime = false
    private var isEndTimeCleared = false

    private var onTimeSelectedListener: ((startTime: String?, endTime: String?) -> Unit)? = null
    private var onSelectionChangedListener: ((startTime: String?, endTime: String?) -> Unit)? = null
    private var onDaySelectionChangedListener: ((day: Date?, startTime: String?, endTime: String?) -> Unit)? = null
    private var onDayTimeSelectedListener: ((day: Date?, startTime: String?, endTime: String?) -> Unit)? = null
    private var scheduleWarningText: String? = null
    private var isConfirmBlockedByMessage = false
    private var selectableDays: List<Date> = emptyList()
    private var dayTimeZones: Map<String, String> = emptyMap()
    private var dayAdapter: DayFilterAdapter? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        arguments?.let { args ->
            startTime = args.getString(ARG_START_TIME)
            endTime = args.getString(ARG_END_TIME)
            minTime = args.getString(ARG_MIN_TIME)
            defaultStartTime = args.getString(ARG_DEFAULT_START_TIME)
            openingHours = args.getString(ARG_OPENING_HOURS)
            selectedDay = args.getLong(ARG_SELECTED_DAY, 0L).takeIf { it > 0L }?.let { Date(it) }
            timeZoneId = args.getString(ARG_TIME_ZONE_ID)
            allowMissingEndTime = args.getBoolean(ARG_ALLOW_MISSING_END_TIME, false)
            selectableDays = args.getLongArray(ARG_SELECTABLE_DAYS)?.map { Date(it) }.orEmpty()
            dayTimeZones = args.getSerializableCompat<HashMap<String, String>>(ARG_DAY_TIME_ZONES).orEmpty()
        }
        savedInstanceState?.getLong(STATE_SELECTED_DAY, 0L)?.takeIf { it > 0L }?.let { restored ->
            applyDay(Date(restored))
        }

        setupLabels()
        setupDayPicker()
        updateTimeDisplays()
        setupListeners()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (dayAdapter != null) selectedDay?.let { outState.putLong(STATE_SELECTED_DAY, it.time) }
    }

    override fun onDestroyView() {
        dayAdapter = null
        super.onDestroyView()
    }

    /**
     * Shows the "add to day" row when the caller passed the trip days and the planned day
     * is one of them; past days are greyed out and cannot be picked.
     */
    private fun setupDayPicker() {
        val initialIndex = PoiAddDayRules.indexOfDay(selectableDays, selectedDay)
        if (initialIndex < 0) {
            binding.llDayPicker.visibility = View.GONE
            return
        }
        binding.tvAddToDay.text = TRPCore.core.miscRepository
            .getLanguageValueForKey(LanguageConst.ADD_PLAN_ADD_TO_DAY)
        val adapter = DayFilterAdapter(::onDayPicked).apply {
            disablePastDays = true
            timeZoneId = this@TimeSelectionBottomSheet.timeZoneId
            dayTimeZoneResolver = { CityTimeZones.zoneForDay(it, dayTimeZones, null) }
            setDays(selectableDays)
            setSelectedPosition(initialIndex)
        }
        dayAdapter = adapter
        binding.rvDays.apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            this.adapter = adapter
            scrollToPosition(initialIndex)
        }
        binding.llDayPicker.visibility = View.VISIBLE
    }

    /** Moves the selection to the picked day, keeping the chosen start and end times. */
    private fun onDayPicked(position: Int) {
        val day = selectableDays.getOrNull(position) ?: return
        dayAdapter?.setSelectedPosition(position)
        applyDay(day)
        updateTimeDisplays()
    }

    private fun applyDay(day: Date) {
        val times = PoiAddDayRules.dayTimes(day, timeZoneId)
        selectedDay = day
        minTime = times.minTime
        defaultStartTime = times.defaultStartTime
    }

    private fun setupLabels() {
        binding.tvTitle.text = TRPCore.core.miscRepository
            .getLanguageValueForKey(LanguageConst.ADD_PLAN_TIME)

        binding.tvStartTimeLabel.text = TRPCore.core.miscRepository
            .getLanguageValueForKey(LanguageConst.ADD_PLAN_START_TIME)

        binding.tvEndTimeLabel.text = TRPCore.core.miscRepository
            .getLanguageValueForKey(LanguageConst.ADD_PLAN_END_TIME)

        binding.btnConfirm.text = TRPCore.core.miscRepository
            .getLanguageValueForKey(LanguageConst.ADD_PLAN_CONFIRM)
    }

    private fun updateTimeDisplays() {
        val selectText = TRPCore.core.miscRepository
            .getLanguageValueForKey(LanguageConst.ADD_PLAN_SELECT)

        binding.tvStartTime.text = startTime?.let {
            MaterialTimePickerHelper.formatTo12h(it)
        } ?: selectText

        binding.tvStartTime.setTextColor(
            requireContext().getColor(
                if (startTime != null) R.color.trp_text_primary
                else R.color.trp_fgWeak
            )
        )

        binding.tvEndTime.text = endTime?.let {
            MaterialTimePickerHelper.formatEndTimeTo12h(it)
        } ?: selectText

        binding.tvEndTime.setTextColor(
            requireContext().getColor(
                if (endTime != null) R.color.trp_text_primary
                else R.color.trp_fgWeak
            )
        )

        renderConfirmState()

        binding.tvEndTimeCleared.text = TimePickerHints.endTimeClearedText()
        binding.tvEndTimeCleared.visibility = if (isEndTimeCleared) View.VISIBLE else View.GONE

        onSelectionChangedListener?.invoke(startTime, endTime)
        onDaySelectionChangedListener?.invoke(selectedDay, startTime, endTime)
    }

    /** Applies Confirm, the closed notice and the inline message; a blocking message replaces the closed notice. */
    private fun renderConfirmState() {
        val isOutsideOpeningHours = isSelectionOutsideOpeningHours()
        binding.btnConfirm.isEnabled = TimeSelectionConfirmRule.canConfirm(
            startTime = startTime,
            endTime = endTime,
            allowMissingEndTime = allowMissingEndTime,
            isOutsideOpeningHours = isOutsideOpeningHours,
            isBlockedByInlineMessage = isConfirmBlockedByMessage
        )
        updateClosedWarning(isOutsideOpeningHours && !isConfirmBlockedByMessage)
        renderScheduleWarning()
    }

    /** Shows the closed notice in place of a non-blocking schedule warning. */
    private fun renderScheduleWarning() {
        val text = scheduleWarningText?.takeIf {
            isConfirmBlockedByMessage || binding.llClosedWarning.visibility != View.VISIBLE
        }
        binding.tvScheduleWarning.text = text
        binding.llScheduleWarning.visibility = if (text != null) View.VISIBLE else View.GONE
    }

    /** Picker explanation, shown only when the caller passed the city timezone. */
    private fun pickerInfoText(): String? =
        timeZoneId?.let { TimePickerHints.infoText(it, selectedDay, hasTodayFloor = minTime != null) }

    /** True only when the hours are known and the picked span falls outside them. */
    private fun isSelectionOutsideOpeningHours(): Boolean =
        OpeningHours.coversSelection(openingHours, selectedDay, startTime, endTime) == false

    /**
     * Shows the closed notice when the picked span falls outside the POI's opening
     * hours for [selectedDay]; Confirm stays disabled while it is visible. Hidden when
     * the hours are unknown or unparsable, so a missing `hours` string never blocks the user.
     */
    private fun updateClosedWarning(isOutsideOpeningHours: Boolean) {
        if (!isOutsideOpeningHours) {
            binding.llClosedWarning.visibility = View.GONE
            return
        }

        val dayText = OpeningHours.dayText(openingHours, selectedDay)
        val closedLabel = lang(
            LanguageConst.ADD_PLAN_CLOSED_WARNING,
            "This place is closed at the selected time."
        )

        binding.tvClosedWarning.text = if (dayText != null) {
            "$closedLabel\n${lang(LanguageConst.ADD_PLAN_OPEN_HOURS, "Open")}: $dayText"
        } else {
            closedLabel
        }
        binding.llClosedWarning.visibility = View.VISIBLE
    }

    /** Backend value for [key], or [fallback] when it is missing (blank or echoed back). */
    private fun lang(key: String, fallback: String): String =
        TRPCore.core.miscRepository.getLanguageValueForKey(key)
            .let { if (it.isBlank() || it == key) fallback else it }

    private fun setupListeners() {
        binding.ivClose.setOnClickListener { dismiss() }

        binding.llStartTime.setOnClickListener {
            showStartTimePicker()
        }

        binding.llEndTime.setOnClickListener {
            showEndTimePicker()
        }

        binding.btnConfirm.setOnClickListener {
            onTimeSelectedListener?.invoke(startTime, endTime)
            onDayTimeSelectedListener?.invoke(selectedDay, startTime, endTime)
        }
    }

    /**
     * Opens the start-time picker floored at [minTime] (exclusive) so a past
     * start can't be chosen; defaults to the earliest selectable slot.
     */
    private fun showStartTimePicker() {
        showComposeTimePicker(
            initialTime = startTime ?: defaultStartTime,
            minTime = minTime,
            infoText = pickerInfoText(),
            onTimeSelected = { hour, minute ->
                val time24h = MaterialTimePickerHelper.formatTo24h(hour, minute)
                startTime = time24h

                if (endTime != null && !MaterialTimePickerHelper.isEndTimeAfterStartTime(time24h, endTime)) {
                    endTime = null
                    isEndTimeCleared = true
                }

                updateTimeDisplays()
            }
        )
    }

    /**
     * Opens the end-time picker (min = later of start and [minTime]). A stored
     * "23:59" end is the midnight sentinel, so the clock seeds at 00:00.
     */
    private fun showEndTimePicker() {
        val initialTime = when {
            endTime == MaterialTimePickerHelper.END_OF_DAY_24H -> "00:00"
            endTime != null -> endTime
            else -> MaterialTimePickerHelper.addMinutes(startTime, 60) ?: startTime
        }
        showComposeTimePicker(
            initialTime = initialTime,
            minTime = MaterialTimePickerHelper.laterOf(startTime, minTime),
            treatMidnightAsEndOfDay = true,
            infoText = pickerInfoText(),
            invalidTimeText = startTime?.let { TimePickerHints.endTimeMustBeAfterStartText() },
            onTimeSelected = { hour, minute ->
                val time24h = MaterialTimePickerHelper.formatEndTimeTo24h(hour, minute)
                endTime = time24h
                isEndTimeCleared = false
                updateTimeDisplays()
            }
        )
    }

    /**
     * [listener] owns the sheet's lifecycle from here: confirming no longer
     * auto-dismisses, so the caller can show [showInSheetLoadingOverlay] while its
     * (usually async) operation runs and dismiss the sheet itself once it succeeds.
     */
    fun setOnTimeSelectedListener(listener: (startTime: String?, endTime: String?) -> Unit) {
        onTimeSelectedListener = listener
    }

    /** Opt-in: [listener] receives the current selection when the sheet opens and after every pick. */
    fun setOnSelectionChangedListener(listener: (startTime: String?, endTime: String?) -> Unit) {
        onSelectionChangedListener = listener
    }

    /** Inline schedule warning above Confirm; null hides it. */
    fun showScheduleWarning(text: String?) {
        scheduleWarningText = text
        if (view == null) return
        renderScheduleWarning()
    }

    /**
     * Opt-in, day picker only: [listener] receives the picked day with the selection when the
     * sheet opens, after every time pick and after every day change.
     */
    fun setOnDaySelectionChangedListener(listener: (day: Date?, startTime: String?, endTime: String?) -> Unit) {
        onDaySelectionChangedListener = listener
    }

    /** Like [setOnTimeSelectedListener], with the day picked in the sheet. */
    fun setOnDayTimeSelectedListener(listener: (day: Date?, startTime: String?, endTime: String?) -> Unit) {
        onDayTimeSelectedListener = listener
    }

    /** Inline message above Confirm; null hides it, [blocksConfirm] keeps Confirm disabled while shown. */
    fun showInlineMessage(text: String?, blocksConfirm: Boolean) {
        scheduleWarningText = text
        isConfirmBlockedByMessage = text != null && blocksConfirm
        if (view == null) return
        renderConfirmState()
    }

    companion object {
        const val TAG = "TimeSelectionBottomSheet"

        private const val ARG_START_TIME = "start_time"
        private const val ARG_END_TIME = "end_time"
        private const val ARG_MIN_TIME = "min_time"
        private const val ARG_DEFAULT_START_TIME = "default_start_time"
        private const val ARG_OPENING_HOURS = "opening_hours"
        private const val ARG_SELECTED_DAY = "selected_day"
        private const val ARG_TIME_ZONE_ID = "time_zone_id"
        private const val ARG_ALLOW_MISSING_END_TIME = "allow_missing_end_time"
        private const val ARG_SELECTABLE_DAYS = "selectable_days"
        private const val ARG_DAY_TIME_ZONES = "day_time_zones"
        private const val STATE_SELECTED_DAY = "state_selected_day"

        /**
         * [allowMissingEndTime] lets Confirm pass a null end for an item of unknown duration; it is stored with end = start.
         * [selectableDays] turns on the day picker when it contains [selectedDay]; [dayTimeZones] maps
         * "yyyy-MM-dd" to the zone of that day's city.
         */
        fun newInstance(
            startTime: String? = null,
            endTime: String? = null,
            // Earliest selectable "HH:mm" (city-timezone "now" for the item's day).
            minTime: String? = null,
            // Suggested "HH:mm" prefill for the start-time picker when startTime is null.
            defaultStartTime: String? = null,
            // Raw POI `hours`; with [selectedDay] it drives the outside-hours warning.
            openingHours: String? = null,
            selectedDay: Date? = null,
            timeZoneId: String? = null,
            allowMissingEndTime: Boolean = false,
            selectableDays: List<Date>? = null,
            dayTimeZones: Map<String, String> = emptyMap()
        ): TimeSelectionBottomSheet {
            return TimeSelectionBottomSheet().apply {
                arguments = Bundle().apply {
                    startTime?.let { putString(ARG_START_TIME, it) }
                    endTime?.let { putString(ARG_END_TIME, it) }
                    minTime?.let { putString(ARG_MIN_TIME, it) }
                    defaultStartTime?.let { putString(ARG_DEFAULT_START_TIME, it) }
                    openingHours?.let { putString(ARG_OPENING_HOURS, it) }
                    selectedDay?.let { putLong(ARG_SELECTED_DAY, it.time) }
                    timeZoneId?.let { putString(ARG_TIME_ZONE_ID, it) }
                    putBoolean(ARG_ALLOW_MISSING_END_TIME, allowMissingEndTime)
                    selectableDays?.let { days -> putLongArray(ARG_SELECTABLE_DAYS, days.map { it.time }.toLongArray()) }
                    if (dayTimeZones.isNotEmpty()) putSerializable(ARG_DAY_TIME_ZONES, HashMap(dayTimeZones))
                }
            }
        }
    }
}
