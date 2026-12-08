package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.base.BaseViewModel
import com.tripian.trpcore.util.dialog.DGActionListener

/**
 * Shows the "Time overlap" dialog of a manual add with [message], the inline card's text.
 * [onAddAnyway] runs for "Add anyway"; [onClosed] runs for "Change Time" and for any other
 * way the dialog goes away, including after "Add anyway".
 */
internal fun BaseViewModel.showAddPlanConflictDialog(
    message: String,
    onAddAnyway: () -> Unit,
    onClosed: () -> Unit
) {
    val labels = AddPlanConflictMessage.dialogLabels(::getLanguageForKey)
    showDialog(
        title = labels.title,
        contentText = message,
        positiveBtn = labels.addAnyway,
        negativeBtn = labels.changeTime,
        positive = object : DGActionListener {
            override fun onClicked(o: Any?) = onAddAnyway()
        },
        negative = object : DGActionListener {
            override fun onClicked(o: Any?) = onClosed()
        },
        dismissed = object : DGActionListener {
            override fun onClicked(o: Any?) = onClosed()
        }
    )
}
