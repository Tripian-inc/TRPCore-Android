package com.tripian.trpcore.ui.timeline

import com.tripian.trpcore.ui.timeline.addplan.MaterialTimePickerHelper

/** Confirm rule of [TimeSelectionBottomSheet]. */
internal object TimeSelectionConfirmRule {

    /**
     * True when a start is picked, the selection is not outside opening hours and either an
     * end after the start is picked or the end may stay empty ([allowMissingEndTime]).
     * [isBlockedByInlineMessage] is true while the sheet shows a message that forbids the add.
     */
    fun canConfirm(
        startTime: String?,
        endTime: String?,
        allowMissingEndTime: Boolean,
        isOutsideOpeningHours: Boolean,
        isBlockedByInlineMessage: Boolean = false
    ): Boolean {
        if (startTime == null || isOutsideOpeningHours || isBlockedByInlineMessage) return false
        if (endTime == null) return allowMissingEndTime
        return MaterialTimePickerHelper.isEndTimeAfterStartTime(startTime, endTime)
    }
}
