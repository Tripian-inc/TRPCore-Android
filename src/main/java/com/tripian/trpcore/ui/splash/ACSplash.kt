package com.tripian.trpcore.ui.splash

import android.content.Intent
import android.os.Bundle
import com.tripian.trpcore.base.BaseActivity
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.databinding.AcSplashBinding
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.ui.createtrip.ACCitySelection
import com.tripian.trpcore.ui.createtrip.ACMyTrips
import com.tripian.trpcore.util.TRPPerf
import com.tripian.trpcore.util.extensions.observe

/**
 * SDK entry Activity for host apps (e.g. the Nexus Capacitor bridge starts this
 * via an Intent with booking/reservation extras). It performs a light login
 * (no email/password) through [ACSplashVM], builds an itinerary from the
 * reservations, then hands off to the SDK timeline via startWithItinerary.
 *
 * When there are no reservations and the host allows it
 * ([com.tripian.trpcore.base.host.HostStrategy.createsTimelineFromScratchOnEmpty]),
 * it opens the native create-trip flow ([ACCitySelection]) instead of erroring.
 *
 * On the timeline hand-off the splash and its loader stay on screen until the timeline
 * window covers them, and the splash finishes once it is stopped, or once it comes back to
 * the front because the timeline closed before covering it.
 */
class ACSplash : BaseActivity<AcSplashBinding, ACSplashVM>() {

    private var finishOnStop = false

    private val appLanguage: String
        get() = intent.getStringExtra("language") ?: "en"

    override fun getViewBinding(): AcSplashBinding =
        AcSplashBinding.inflate(layoutInflater)

    override fun onCreate(savedInstanceState: Bundle?) {
        TRPPerf.mark(TRPPerf.SPLASH_CREATED)
        finishOnStop = savedInstanceState?.getBoolean(STATE_FINISH_ON_STOP) ?: false
        TRPCore.core.prepareSplashOpening(appLanguage, newOpening = savedInstanceState == null)
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        if (finishOnStop) finish()
    }

    override fun onStop() {
        super.onStop()
        if (finishOnStop) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_FINISH_ON_STOP, finishOnStop)
    }

    override fun setListeners() {}

    override fun setReceivers() {
        observe(viewModel.onItineraryReady) { itinerary ->
            TRPPerf.mark(TRPPerf.ITINERARY_READY)
            if (itinerary == null) {
                finish()
                return@observe
            }
            startTimeline(itinerary)
            finishWhenCovered()
        }
        observe(viewModel.onShowMyTrips) {
            startActivity(
                ACMyTrips.newIntent(
                    context = this,
                    language = intent.getStringExtra("language") ?: "en",
                    currency = intent.getStringExtra("currency") ?: "EUR",
                    uniqueId = intent.getStringExtra("uniqueId"),
                    canBack = intent.getBooleanExtra("canBack", true)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            finish()
        }
        observe(viewModel.onShowCreateTrip) {
            startActivity(
                ACCitySelection.newIntent(
                    context = this,
                    language = intent.getStringExtra("language") ?: "en",
                    currency = intent.getStringExtra("currency") ?: "EUR",
                    uniqueId = intent.getStringExtra("uniqueId"),
                    canBack = intent.getBooleanExtra("canBack", true)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun finishWhenCovered() {
        overridePendingTransition(0, 0)
        finishOnStop = true
    }

    private fun startTimeline(itinerary: ItineraryWithActivities) {
        // tripHash (if any) travels on itinerary.tripianHash, so the SDK decides
        // fetch vs create; language/currency come from the host app.
        val currency = intent.getStringExtra("currency") ?: "EUR"
        TRPCore.core.startWithItinerary(
            context = this,
            itinerary = itinerary,
            appLanguage = appLanguage,
            appCurrency = currency
        )
    }

    private companion object {
        const val STATE_FINISH_ON_STOP = "trp_splash_finish_on_stop"
    }
}
