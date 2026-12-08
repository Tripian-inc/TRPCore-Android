package com.tripian.trpcore.domain

import android.app.Application
import android.graphics.Typeface
import android.text.style.StyleSpan
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.libraries.places.api.Places
import com.google.android.libraries.places.api.model.AutocompleteSessionToken
import com.google.android.libraries.places.api.model.LocationRestriction
import com.google.android.libraries.places.api.model.RectangularBounds
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsRequest
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsResponse
import com.google.android.libraries.places.api.net.PlacesClient
import com.tripian.one.api.cities.model.City
import com.tripian.trpcore.base.SuspendUseCase
import com.tripian.trpcore.base.TRPCore.Companion.placesApiKey
import com.tripian.trpcore.domain.model.PlaceAutocomplete
import com.tripian.trpcore.domain.model.PlaceSearchBox
import com.tripian.trpcore.domain.model.PlaceSearchMerge
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.nextDown

class SearchAddress @Inject constructor(
    private val app: Application
) : SuspendUseCase<List<PlaceAutocomplete>, SearchAddress.Params>() {

    private var placesClient: PlacesClient? = null

    class Params(val city: City, val search: String)

    override suspend fun execute(params: Params): List<PlaceAutocomplete> {
        val apiKey = placesApiKey
        if (apiKey.isEmpty() || apiKey == "DEFAULT_API_KEY") return emptyList()

        if (!Places.isInitialized()) {
            Places.initialize(app.applicationContext, apiKey)
        }
        if (placesClient == null) {
            placesClient = Places.createClient(app.applicationContext)
        }

        val requests = predictionRequests(searchBox(params.city), params.search, AutocompleteSessionToken.newInstance())

        return coroutineScope {
            val lodging = async { runCatching { findPredictions(requests.lodging) } }
            val general = async { runCatching { findPredictions(requests.general) } }
            PlaceSearchMerge.merge(lodging.await(), general.await())
        }
    }

    private suspend fun findPredictions(request: FindAutocompletePredictionsRequest): List<PlaceAutocomplete> {
        return suspendCancellableCoroutine { cont ->
            placesClient!!.findAutocompletePredictions(request)
                .addOnSuccessListener { response: FindAutocompletePredictionsResponse ->
                    val items = ArrayList<PlaceAutocomplete>()
                    val normal = StyleSpan(Typeface.NORMAL)
                    for (p in response.autocompletePredictions) {
                        items.add(PlaceAutocomplete().apply {
                            placeId = p.placeId
                            area = p.getPrimaryText(normal).toString()
                            address = p.getSecondaryText(normal).toString()
                        })
                    }
                    if (cont.isActive) cont.resume(items)
                }
                .addOnFailureListener { ex ->
                    if (cont.isActive) cont.resumeWithException(ex)
                }
        }
    }

    /** The city's area padded by [PlaceSearchBox.PADDING_KM], or null when the city has neither a boundary nor a center. */
    private fun searchBox(city: City): PlaceSearchBox? =
        PlaceSearchBox.expanded(city.boundary, city.coordinate?.lat, city.coordinate?.lng)

    /** The lodging-only and the unfiltered autocomplete request of one search, sharing a session token. */
    internal class PredictionRequests(
        val lodging: FindAutocompletePredictionsRequest,
        val general: FindAutocompletePredictionsRequest
    )

    internal companion object {
        private const val LODGING_TYPE = "lodging"
        private val LARGEST_LONGITUDE_BELOW_ANTIMERIDIAN = 180.0.nextDown()

        /**
         * Requests for [query] restricted to [box]; the restriction is null when there is no box
         * or it cannot be built, which leaves the search unrestricted.
         */
        internal fun predictionRequests(
            box: PlaceSearchBox?,
            query: String,
            token: AutocompleteSessionToken
        ): PredictionRequests {
            val restriction = restrictionOrNull(box, ::rectangularRestriction)
            val lodging = FindAutocompletePredictionsRequest.builder()
                .setLocationRestriction(restriction)
                .setTypesFilter(listOf(LODGING_TYPE))
                .setSessionToken(token)
                .setQuery(query)
                .build()
            val general = FindAutocompletePredictionsRequest.builder()
                .setLocationRestriction(restriction)
                .setSessionToken(token)
                .setQuery(query)
                .build()
            return PredictionRequests(lodging = lodging, general = general)
        }

        private fun rectangularRestriction(box: PlaceSearchBox): LocationRestriction =
            RectangularBounds.newInstance(latLngBounds(box))

        /**
         * The Places SDK bounds of [box]: south-west corner (south, west), north-east corner (north, east).
         * West > east yields bounds crossing the 180th meridian. An east edge of 180 is kept just below it,
         * because [LatLng] turns 180 into -180 and a box spanning every longitude would collapse to zero width.
         */
        internal fun latLngBounds(box: PlaceSearchBox): LatLngBounds {
            val southWest = box.southWest
            val northEast = box.northEast
            val eastLongitude = min(northEast.longitude, LARGEST_LONGITUDE_BELOW_ANTIMERIDIAN)
            return LatLngBounds(
                LatLng(southWest.latitude, southWest.longitude),
                LatLng(northEast.latitude, eastLongitude)
            )
        }

        /**
         * Builds the restriction for [box], or null when there is no box or [build] fails with a
         * [RuntimeException]. Cancellation and [Error]s propagate.
         */
        internal fun <T : Any> restrictionOrNull(box: PlaceSearchBox?, build: (PlaceSearchBox) -> T): T? {
            if (box == null) return null
            return try {
                build(box)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                null
            }
        }
    }
}
