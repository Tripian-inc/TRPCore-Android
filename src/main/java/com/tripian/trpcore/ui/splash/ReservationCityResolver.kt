package com.tripian.trpcore.ui.splash

/**
 * Picks the city a host reservation is placed in.
 *
 * The product's city wins when it is in the local city list. When the product has no city,
 * the reservation's zone city is used as is. When the product's city is missing from the
 * local list, the zone city is used only if it is in the list; otherwise the product's city
 * is kept without a city record. When the placement needs the zone and its lookup fails
 * transiently, or the product has a city but no local city list is available, the
 * reservation is unresolved for this open.
 */
internal object ReservationCityResolver {

    /**
     * @property cityId the chosen city id; null when neither the product nor the zone has one,
     *   or when [unresolved].
     * @property city the chosen city's local record; null when it is not in the local list.
     * @property unresolved true when the placement cannot be decided this open: the zone lookup it
     *   depends on failed transiently, or the product's city cannot be checked against a city list.
     */
    data class Resolution<C : Any>(val cityId: Int?, val city: C?, val unresolved: Boolean = false)

    /**
     * @param productCityId the looked-up product's city id; null or 0 when it has none.
     * @param cityListLoaded false when no local city list is available; a product city is then
     *   unresolved and the zone is not asked.
     * @param findCity looks a city id up in the local city list.
     * @param zoneCity looks the reservation's zone city up; called only when needed.
     */
    suspend fun <C : Any> resolve(
        productCityId: Int?,
        cityListLoaded: Boolean,
        findCity: (Int) -> C?,
        zoneCity: suspend () -> ZoneCityLookup
    ): Resolution<C> {
        val productCity = productCityId?.takeIf { it != 0 }
            ?: return when (val zone = zoneCity()) {
                is ZoneCityLookup.Resolved -> Resolution(zone.cityId, findCity(zone.cityId))
                ZoneCityLookup.NoMatch -> Resolution(null, null)
                ZoneCityLookup.TransientFailure -> Resolution(null, null, unresolved = true)
            }
        findCity(productCity)?.let { return Resolution(productCity, it) }
        if (!cityListLoaded) return Resolution(null, null, unresolved = true)
        return when (val zone = zoneCity()) {
            is ZoneCityLookup.Resolved -> findCity(zone.cityId)
                ?.let { Resolution(zone.cityId, it) }
                ?: Resolution(productCity, null)
            ZoneCityLookup.NoMatch -> Resolution(productCity, null)
            ZoneCityLookup.TransientFailure -> Resolution(null, null, unresolved = true)
        }
    }
}
