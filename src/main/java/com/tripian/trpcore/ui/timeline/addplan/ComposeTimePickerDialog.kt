package com.tripian.trpcore.ui.timeline.addplan

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerColors
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import com.tripian.trpcore.R
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.util.LanguageConst

/**
 * Compose-based Time Picker Dialog
 * Displayed in center of screen (not bottom sheet) with custom buttons
 * @param minHour Minimum selectable hour (24h format, optional)
 * @param minMinute Minimum selectable minute (optional, used with minHour)
 * @param treatMidnightAsEndOfDay Treats a midnight (00:00) selection as the end
 * of the day (1440 minutes) for the min-time validation
 * @param infoText Optional explanation shown above the picker; hidden when null
 * @param invalidTimeText Optional message shown while the selection is not after the minimum
 */
class ComposeTimePickerDialog(
    private val initialHour: Int = 10,
    private val initialMinute: Int = 0,
    private val minHour: Int? = null,
    private val minMinute: Int? = null,
    private val treatMidnightAsEndOfDay: Boolean = false,
    private val cancelText: String,
    private val selectText: String,
    private val onTimeSelected: (hour: Int, minute: Int) -> Unit,
    private val onDismiss: () -> Unit = {},
    private val infoText: String? = null,
    private val invalidTimeText: String? = null
) : DialogFragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setContent {
                TimePickerDialogContent(
                    initialHour = initialHour,
                    initialMinute = initialMinute,
                    minHour = minHour,
                    minMinute = minMinute,
                    treatMidnightAsEndOfDay = treatMidnightAsEndOfDay,
                    cancelText = cancelText,
                    selectText = selectText,
                    infoText = infoText,
                    invalidTimeText = invalidTimeText,
                    onConfirm = { hour, minute ->
                        onTimeSelected(hour, minute)
                        dismiss()
                    },
                    onCancel = {
                        onDismiss()
                        dismiss()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialogContent(
    initialHour: Int,
    initialMinute: Int,
    minHour: Int?,
    minMinute: Int?,
    treatMidnightAsEndOfDay: Boolean = false,
    cancelText: String,
    selectText: String,
    infoText: String? = null,
    invalidTimeText: String? = null,
    onConfirm: (Int, Int) -> Unit,
    onCancel: () -> Unit
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = false
    )

    val isTimeValid = if (minHour != null && minMinute != null) {
        val selectedTotalMinutes =
            if (treatMidnightAsEndOfDay && timePickerState.hour == 0 && timePickerState.minute == 0) {
                24 * 60
            } else {
                timePickerState.hour * 60 + timePickerState.minute
            }
        val minTotalMinutes = minHour * 60 + minMinute
        selectedTotalMinutes > minTotalMinutes
    } else {
        true
    }

    val mediumFont = FontFamily(
        Font(R.font.medium, FontWeight.Medium)
    )
    val lightFont = FontFamily(
        Font(R.font.light, FontWeight.Light)
    )

    val backgroundColor = colorResource(id = android.R.color.white)
    val textPrimary = colorResource(id = R.color.trp_text_primary)
    val primary = colorResource(id = R.color.trp_primary)
    val bgCloudy = colorResource(id = R.color.trp_bgCloudy)
    val periodSelectedBg = colorResource(id = R.color.trp_date_range_bg)
    val lineWeak = colorResource(id = R.color.trp_bgDisabled)
    val fgWeak = colorResource(id = R.color.trp_fgWeak)
    val warningText = colorResource(id = R.color.trp_warning_text)

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = backgroundColor,
            modifier = Modifier
                .wrapContentWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!infoText.isNullOrBlank()) {
                    Text(
                        text = infoText,
                        color = fgWeak,
                        fontSize = 12.sp,
                        fontFamily = lightFont,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                MaterialTheme(
                    colorScheme = MaterialTheme.colorScheme.copy(
                        primary = textPrimary,
                        onPrimary = Color.White,
                        onSurface = textPrimary,
                        primaryContainer = bgCloudy,
                        onPrimaryContainer = textPrimary,
                        surface = backgroundColor,
                        secondaryContainer = bgCloudy
                    )
                ) {
                    TimePicker(
                        state = timePickerState,
                        modifier = Modifier.padding(vertical = 16.dp),
                        colors = TimePickerColors(
                            clockDialColor = bgCloudy,
                            selectorColor = textPrimary,
                            containerColor = bgCloudy,
                            periodSelectorBorderColor = lineWeak,
                            clockDialSelectedContentColor = Color.White,
                            clockDialUnselectedContentColor = textPrimary,
                            periodSelectorSelectedContainerColor = periodSelectedBg,
                            periodSelectorUnselectedContainerColor = Color.White,
                            periodSelectorSelectedContentColor = textPrimary,
                            periodSelectorUnselectedContentColor = textPrimary,
                            timeSelectorSelectedContainerColor = bgCloudy,
                            timeSelectorUnselectedContainerColor = Color.White,
                            timeSelectorSelectedContentColor = textPrimary,
                            timeSelectorUnselectedContentColor = textPrimary
                        )
                    )
                }

                if (!isTimeValid && !invalidTimeText.isNullOrBlank()) {
                    Text(
                        text = invalidTimeText,
                        color = warningText,
                        fontSize = 12.sp,
                        fontFamily = lightFont,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(
                            text = cancelText,
                            color = primary,
                            fontSize = 16.sp,
                            fontFamily = mediumFont,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Button(
                        onClick = {
                            onConfirm(timePickerState.hour, timePickerState.minute)
                        },
                        enabled = isTimeValid,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primary,
                            contentColor = Color.White,
                            disabledContainerColor = colorResource(id = R.color.trp_bgDisabled),
                            disabledContentColor = colorResource(id = R.color.trp_fgWeak)
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(
                            text = selectText,
                            fontSize = 16.sp,
                            fontFamily = mediumFont,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Helper function to show the dialog from Fragment
 * @param initialTime Initial time in HH:mm format (24h)
 * @param minTime Minimum selectable time in HH:mm format (24h, optional)
 * @param infoText Optional explanation shown above the picker (off by default)
 * @param invalidTimeText Optional message shown while the selection is not after [minTime]
 * @param onTimeSelected Callback with selected hour and minute
 */
fun Fragment.showComposeTimePicker(
    initialTime: String? = null,
    minTime: String? = null,
    treatMidnightAsEndOfDay: Boolean = false,
    infoText: String? = null,
    invalidTimeText: String? = null,
    onTimeSelected: (hour: Int, minute: Int) -> Unit
) {
    val (hour, minute) = if (initialTime != null) {
        MaterialTimePickerHelper.parseTime24h(initialTime)
    } else {
        Pair(10, 0)
    }

    val minHourValue: Int?
    val minMinuteValue: Int?
    if (minTime != null) {
        val (h, m) = MaterialTimePickerHelper.parseTime24h(minTime)
        minHourValue = h
        minMinuteValue = m
    } else {
        minHourValue = null
        minMinuteValue = null
    }

    val cancelText = TRPCore.core.miscRepository.getLanguageValueForKey(LanguageConst.ADD_PLAN_CANCEL)
    val selectText = TRPCore.core.miscRepository.getLanguageValueForKey(LanguageConst.ADD_PLAN_SELECT)

    val dialog = ComposeTimePickerDialog(
        initialHour = hour,
        initialMinute = minute,
        minHour = minHourValue,
        minMinute = minMinuteValue,
        treatMidnightAsEndOfDay = treatMidnightAsEndOfDay,
        cancelText = cancelText,
        selectText = selectText,
        onTimeSelected = onTimeSelected,
        infoText = infoText,
        invalidTimeText = invalidTimeText
    )

    dialog.show(childFragmentManager, "compose_time_picker")
}
