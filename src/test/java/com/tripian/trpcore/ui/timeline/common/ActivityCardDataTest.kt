package com.tripian.trpcore.ui.timeline.common

import com.tripian.one.api.tour.model.TourProduct
import com.tripian.trpcore.domain.model.itinerary.ItineraryCoordinate
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityPrice
import com.tripian.trpcore.domain.model.itinerary.SegmentFavoriteItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityCardDataTest {

    private fun tour(currency: String?) = TourProduct().also {
        it.id = "t1"
        it.price = 10.0
        it.currency = currency
    }

    private fun favorite(price: SegmentActivityPrice?) = SegmentFavoriteItem(
        activityId = "f1",
        title = "Fav",
        cityName = "City",
        coordinate = ItineraryCoordinate(1.0, 2.0),
        price = price
    )

    @Test
    fun tourWithoutCurrencyYieldsEmptyString() = assertEquals("", ActivityCardData.fromTourProduct(tour(null)).currency)

    @Test
    fun tourKeepsItsCurrency() = assertEquals("USD", ActivityCardData.fromTourProduct(tour("USD")).currency)

    @Test
    fun favoriteWithoutPriceYieldsEmptyString() = assertEquals("", ActivityCardData.fromFavorite(favorite(null)).currency)

    @Test
    fun favoriteKeepsItsCurrency() =
        assertEquals("GBP", ActivityCardData.fromFavorite(favorite(SegmentActivityPrice("GBP", 5.0))).currency)
}
