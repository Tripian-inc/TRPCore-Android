package com.tripian.trpcore.ui.timeline

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelineProfile

private val snapshotGson: Gson = GsonBuilder()
    .serializeNulls()
    .serializeSpecialFloatingPointValues()
    .create()

/**
 * Copy of this timeline whose trip profile, segments included, is deep-copied through the
 * API client's Gson field mapping; `@Transient` fields in it are reset. Plans and city are
 * shared with this timeline, so only the profile is independent of it.
 */
internal fun Timeline.withDetachedProfile(): Timeline {
    val source = this
    return Timeline().apply {
        id = source.id
        tripHash = source.tripHash
        tripType = source.tripType
        city = source.city
        plans = source.plans
        tripProfile = source.tripProfile?.let {
            snapshotGson.fromJson(snapshotGson.toJson(it), TimelineProfile::class.java)
        }
    }
}
