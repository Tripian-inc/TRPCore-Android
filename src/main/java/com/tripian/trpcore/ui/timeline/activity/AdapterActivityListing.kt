package com.tripian.trpcore.ui.timeline.activity

import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import com.tripian.one.api.tour.model.TourProduct
import com.tripian.trpcore.ui.timeline.common.ActivityCardData
import com.tripian.trpcore.ui.timeline.common.ActivityCardViewHolder

/**
 * AdapterActivityListing
 * RecyclerView adapter for activity/tour listing
 * Uses the shared ActivityCardViewHolder
 */
class AdapterActivityListing(
    private val getLanguage: (String) -> String,
    private val onAddClicked: (TourProduct) -> Unit,
    private val onItemClicked: ((TourProduct) -> Unit)? = null,
    private val isAdded: (TourProduct) -> Boolean = { false },
    private val addedLabel: () -> String = { "" }
) : ListAdapter<TourProduct, ActivityCardViewHolder>(ActivityDiffCallback()) {

    /** Re-binds the visible rows so the "Added" badge reflects the latest plan. */
    fun refreshAddedState() {
        notifyItemRangeChanged(0, itemCount)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ActivityCardViewHolder {
        return ActivityCardViewHolder.create(
            parent = parent,
            getLanguage = getLanguage,
            onAddClicked = { cardData ->
                currentList.find { it.id == cardData.id || it.productId == cardData.id }
                    ?.let { onAddClicked(it) }
            },
            onItemClicked = onItemClicked?.let { callback ->
                { cardData ->
                    currentList.find { it.id == cardData.id || it.productId == cardData.id }
                        ?.let { callback(it) }
                }
            }
        )
    }

    override fun onBindViewHolder(holder: ActivityCardViewHolder, position: Int) {
        val tour = getItem(position)
        holder.bind(ActivityCardData.fromTourProduct(tour))
        holder.bindAddedState(isAdded(tour), addedLabel())
    }

    class ActivityDiffCallback : DiffUtil.ItemCallback<TourProduct>() {
        override fun areItemsTheSame(oldItem: TourProduct, newItem: TourProduct): Boolean {
            return oldItem.productId == newItem.productId
        }

        override fun areContentsTheSame(oldItem: TourProduct, newItem: TourProduct): Boolean {
            return oldItem.productId == newItem.productId &&
                    oldItem.title == newItem.title &&
                    oldItem.price == newItem.price &&
                    oldItem.rating == newItem.rating
        }
    }
}
