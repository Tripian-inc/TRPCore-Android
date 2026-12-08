package com.tripian.trpcore.domain.model

/** Combines the lodging-filtered and the unfiltered address search results. */
object PlaceSearchMerge {

    /**
     * Lodging results first in API order, then unfiltered results whose placeId is not
     * already listed. A failed side contributes nothing; when both fail the unfiltered
     * side's error is thrown.
     */
    fun merge(
        lodging: Result<List<PlaceAutocomplete>>,
        general: Result<List<PlaceAutocomplete>>
    ): List<PlaceAutocomplete> {
        if (lodging.isFailure && general.isFailure) {
            throw general.exceptionOrNull()!!
        }
        val seenPlaceIds = HashSet<String>()
        return (lodging.getOrDefault(emptyList()) + general.getOrDefault(emptyList())).filter { place ->
            val placeId = place.placeId?.toString() ?: return@filter true
            seenPlaceIds.add(placeId)
        }
    }
}
