package com.tripian.trpcore.ui.timeline.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.RecyclerView
import com.tripian.trpcore.R
import com.tripian.trpcore.databinding.ItemDayFilterBinding
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.extensions.appLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * DayFilterAdapter
 * Adapter for horizontal day selector
 * Format: 3 rows - Day letter, Day number, Month abbreviation
 */
class DayFilterAdapter(
    private val onDaySelected: (Int) -> Unit
) : RecyclerView.Adapter<DayFilterAdapter.DayViewHolder>() {

    private var days: List<Date> = emptyList()
    private var selectedPosition: Int = 0

    /**
     * When true, past days render muted and tap events are swallowed —
     * used by the AddPlan flow to prevent picking a day in the past.
     */
    var disablePastDays: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    /**
     * IANA timezone of the selected city (e.g. "Europe/Madrid"). When set, the
     * "past day" check is evaluated against this city's clock instead of the
     * device clock — so the earliest selectable day matches the city's today.
     * Null falls back to the device timezone.
     */
    var timeZoneId: String? = null
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    /**
     * IANA timezone of the city each day belongs to, for trips spanning several
     * cities. Takes precedence over [timeZoneId]; a null result falls back to it.
     */
    var dayTimeZoneResolver: ((Date) -> String?)? = null
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    /**
     * Subset of days (in "yyyy-MM-dd" form) that are available for selection.
     * Days outside this set render muted and swallow taps. `null` means "no
     * availability filter" — every day stays selectable (default behavior).
     * Used by Activity Time Selection to disable days with no schedule slots.
     */
    var availableDateStrings: Set<String>? = null
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    /**
     * Optional listener for every tap that is not on a disabled past day, invoked
     * before [onDaySelected] with whether the day is selectable. Lets a screen react
     * to taps on unavailable days (which are never selected) and on the selected day.
     */
    var onDayTapped: ((position: Int, isSelectable: Boolean) -> Unit)? = null

    private val isoDateFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun setDays(newDays: List<Date>) {
        days = newDays
        notifyDataSetChanged()
    }

    fun setSelectedPosition(position: Int) {
        val oldPosition = selectedPosition
        selectedPosition = position
        notifyItemChanged(oldPosition)
        notifyItemChanged(selectedPosition)
    }

    /** Returns the Date at [position] or null if the index is out of range. */
    fun dayAt(position: Int): Date? = days.getOrNull(position)

    /** True when the day at [position] is before the current day of its city's clock. */
    fun isPastDayAt(position: Int): Boolean = dayAt(position)?.let(::isPastDay) ?: false

    private fun isPastDay(date: Date): Boolean {
        val zone: String? = dayTimeZoneResolver?.invoke(date) ?: timeZoneId
        return CityTimeZones.isDayInPast(date, zone)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val binding = ItemDayFilterBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DayViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        holder.bind(days[position], position, position == selectedPosition)
    }

    override fun getItemCount(): Int = days.size

    inner class DayViewHolder(
        private val binding: ItemDayFilterBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        /**
         * Past/unavailable days dim only their text and keep the muted "unselected"
         * typography even when selected, so the selection border stays at full opacity.
         */
        fun bind(date: Date, position: Int, isSelected: Boolean) {
            val locale = Locale.forLanguageTag(appLanguage)

            val dayLetterFormat = SimpleDateFormat("EEEEE", locale)
            binding.tvDayLetter.text = dayLetterFormat.format(date).uppercase(locale)

            val dayNumberFormat = SimpleDateFormat("d", locale)
            binding.tvDayNumber.text = dayNumberFormat.format(date)

            val monthFormat = SimpleDateFormat("MMM", locale)
            binding.tvMonth.text = monthFormat.format(date).lowercase(locale)

            val context = binding.root.context
            val isPast = isPastDay(date)
            val isPastDisabled = disablePastDays && isPast
            val isUnavailable = availableDateStrings?.let { isoDateFormatter.format(date) !in it } ?: false
            val isDisabled = isPastDisabled || isUnavailable

            if (isSelected) {
                binding.llDayContainer.setBackgroundResource(R.drawable.trp_bg_day_filter_selected)
            } else {
                binding.llDayContainer.setBackgroundResource(R.drawable.trp_bg_day_filter_unselected)
            }

            val applyActiveText = isSelected && !isPast && !isUnavailable

            if (applyActiveText) {
                val fgColor = ContextCompat.getColor(context, R.color.trp_text_primary)
                binding.tvDayLetter.setTextColor(fgColor)
                binding.tvDayNumber.setTextColor(fgColor)
                binding.tvMonth.setTextColor(fgColor)
                ResourcesCompat.getFont(context, R.font.bold)?.let {
                    binding.tvDayNumber.typeface = it
                }
            } else {
                val fgWeakColor = ContextCompat.getColor(context, R.color.trp_fgWeak)
                val fgColor = ContextCompat.getColor(context, R.color.trp_text_primary)
                binding.tvDayLetter.setTextColor(fgWeakColor)
                binding.tvDayNumber.setTextColor(fgColor)
                binding.tvMonth.setTextColor(fgColor)
                ResourcesCompat.getFont(context, R.font.medium)?.let {
                    binding.tvDayNumber.typeface = it
                }
            }

            val textAlpha = if (isPast || isUnavailable) 0.4f else 1.0f
            binding.tvDayLetter.alpha = textAlpha
            binding.tvDayNumber.alpha = textAlpha
            binding.tvMonth.alpha = textAlpha
            binding.llDayContainer.alpha = 1.0f
            binding.llDayContainer.isEnabled = !isDisabled || (!isPastDisabled && onDayTapped != null)

            binding.llDayContainer.setOnClickListener {
                if (!isPastDisabled) onDayTapped?.invoke(position, !isDisabled)
                if (isDisabled) return@setOnClickListener
                if (position != selectedPosition) {
                    onDaySelected(position)
                }
            }
        }
    }
}
