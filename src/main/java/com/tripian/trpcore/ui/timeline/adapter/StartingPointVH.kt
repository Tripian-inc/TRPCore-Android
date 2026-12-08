package com.tripian.trpcore.ui.timeline.adapter

import androidx.recyclerview.widget.RecyclerView
import com.tripian.trpcore.databinding.ItemTimelineStartingPointBinding
import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem

/**
 * StartingPointVH
 * Single-row starting point of the flat timeline (accommodation or city centre),
 * drawn as an outlined pill.
 */
class StartingPointVH(
    private val binding: ItemTimelineStartingPointBinding
) : RecyclerView.ViewHolder(binding.root) {

    fun bind(item: TimelineDisplayItem.StartingPoint) {
        binding.tvStartingPointName.text = item.name
        binding.startingPointContainer.post { StartingPointPill.applyTo(binding.startingPointContainer) }
    }
}
