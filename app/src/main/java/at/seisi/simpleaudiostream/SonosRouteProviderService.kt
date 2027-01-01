package at.seisi.simpleaudiostream

import android.content.Context
import android.media.MediaRoute2Info
import android.media.MediaRoute2ProviderService
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.media.RoutingSessionInfo
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import at.seisi.simpleaudiostream.log.AppLog
import java.util.concurrent.Executors

/**
 * Publishes our speaker as a MediaRouter2 route with a routing session owned
 * by this package while casting.
 *
 * Why: since Android 13, a remote-playback MediaSession only receives
 * hardware volume keys when MediaSessionRecord.canHandleVolumeKey() passes,
 * which (unless the device sets config_volumeAdjustmentForRemoteGroupSessions)
 * requires the package to own a non-system MediaRouter2 routing session.
 * Without one, volume keys fall back to the phone's music stream whenever
 * another app is in front. With one, the system treats us like a Bluetooth /
 * Cast output and routes the keys (and the volume panel slider) to the
 * speaker volume.
 *
 * All state lives in [SonosRouteState]; [reconcile] is invoked by CastService
 * after each change and makes the published route/session match it.
 */
@RequiresApi(Build.VERSION_CODES.R)
class SonosRouteProviderService : MediaRoute2ProviderService() {

    private var sessionPublished = false
    private var lastPublishedVolume = -1
    private var lastPublishedName: String? = null

    override fun onCreate() {
        super.onCreate()
        AppLog.i(TAG, "Route provider created")
        SonosRouteState.publisher = { reconcile() }
        reconcile()
    }

    override fun onDestroy() {
        SonosRouteState.publisher = null
        sessionPublished = false
        super.onDestroy()
    }

    override fun onDiscoveryPreferenceChanged(preference: RouteDiscoveryPreference) {
        reconcile()
    }

    /** Make published routes/session match [SonosRouteState]. Idempotent. */
    @Synchronized
    private fun reconcile() {
        if (!SonosRouteState.casting) {
            if (sessionPublished) {
                AppLog.i(TAG, "Releasing routing session")
                runCatching { notifySessionReleased(SESSION_ID) }
                sessionPublished = false
                lastPublishedVolume = -1
                lastPublishedName = null
            }
            runCatching { notifyRoutes(emptyList()) }
            return
        }
        val name = SonosRouteState.speakerName.ifEmpty { "Sonos" }
        val volume = SonosRouteState.volume.coerceIn(0, VOLUME_MAX)
        if (sessionPublished && volume == lastPublishedVolume && name == lastPublishedName) return
        runCatching { notifyRoutes(listOf(routeInfo(name, volume))) }
            .onFailure { AppLog.w(TAG, "notifyRoutes failed: ${it.message}") }
        val info = sessionInfo(name, volume)
        if (!sessionPublished) {
            AppLog.i(TAG, "Publishing routing session for $name at volume $volume")
            runCatching { notifySessionCreated(REQUEST_ID_NONE, info) }
                .onSuccess { sessionPublished = true }
                .onFailure { AppLog.w(TAG, "notifySessionCreated failed: ${it.message}") }
        } else {
            runCatching { notifySessionUpdated(info) }
                .onFailure { AppLog.w(TAG, "notifySessionUpdated failed: ${it.message}") }
        }
        lastPublishedVolume = volume
        lastPublishedName = name
    }

    private fun routeInfo(name: String, volume: Int): MediaRoute2Info {
        val builder = MediaRoute2Info.Builder(ROUTE_ID, name)
            .addFeature(MediaRoute2Info.FEATURE_LIVE_AUDIO)
            .setConnectionState(MediaRoute2Info.CONNECTION_STATE_CONNECTED)
            .setClientPackageName(packageName)
            .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
            .setVolumeMax(VOLUME_MAX)
            .setVolume(volume)
        // Builder.setType / TYPE_REMOTE_SPEAKER exist only on API 34+;
        // older versions publish the route without a type.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            builder.setType(MediaRoute2Info.TYPE_REMOTE_SPEAKER)
        }
        return builder.build()
    }

    private fun sessionInfo(name: String, volume: Int): RoutingSessionInfo =
        RoutingSessionInfo.Builder(SESSION_ID, packageName)
            .setName(name)
            .addSelectedRoute(ROUTE_ID)
            .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
            .setVolumeMax(VOLUME_MAX)
            .setVolume(volume)
            .build()

    override fun onCreateSession(
        requestId: Long,
        packageName: String,
        routeId: String,
        sessionHints: Bundle?,
    ) {
        if (SonosRouteState.casting && routeId == ROUTE_ID) {
            val name = SonosRouteState.speakerName.ifEmpty { "Sonos" }
            val volume = SonosRouteState.volume.coerceIn(0, VOLUME_MAX)
            runCatching { notifyRoutes(listOf(routeInfo(name, volume))) }
            notifySessionCreated(requestId, sessionInfo(name, volume))
            sessionPublished = true
            lastPublishedVolume = volume
            lastPublishedName = name
        } else {
            notifyRequestFailed(requestId, REASON_REJECTED)
        }
    }

    override fun onReleaseSession(requestId: Long, sessionId: String) {
        // The system asked to release (e.g. user switched output away).
        // Casting itself is owned by CastService and keeps running; only the
        // routing session goes away.
        AppLog.i(TAG, "Routing session release requested")
        if (sessionId == SESSION_ID) {
            notifySessionReleased(SESSION_ID)
            sessionPublished = false
            lastPublishedVolume = -1
            lastPublishedName = null
        }
    }

    override fun onSelectRoute(requestId: Long, sessionId: String, routeId: String) =
        notifyRequestFailed(requestId, REASON_REJECTED)

    override fun onDeselectRoute(requestId: Long, sessionId: String, routeId: String) =
        notifyRequestFailed(requestId, REASON_REJECTED)

    override fun onTransferToRoute(requestId: Long, sessionId: String, routeId: String) =
        notifyRequestFailed(requestId, REASON_REJECTED)

    override fun onSetRouteVolume(requestId: Long, routeId: String, volume: Int) {
        if (routeId == ROUTE_ID) applySystemVolume(volume)
    }

    override fun onSetSessionVolume(requestId: Long, sessionId: String, volume: Int) {
        if (sessionId == SESSION_ID) applySystemVolume(volume)
    }

    private fun applySystemVolume(volume: Int) {
        val v = volume.coerceIn(0, VOLUME_MAX)
        AppLog.i(TAG, "System set speaker volume to $v")
        // Record before the callback so CastService's sync back into
        // reconcile() sees no change and does not loop.
        lastPublishedVolume = v
        SonosRouteState.volume = v
        SonosRouteState.onVolumeChanged?.invoke(v)
    }

    companion object {
        private const val TAG = "SonosRouteProvider"
        private const val ROUTE_ID = "sonoscast-route"
        private const val SESSION_ID = "sonoscast-session"
        private const val VOLUME_MAX = 100
    }
}

/**
 * Registers a route-discovery preference so the system binds
 * [SonosRouteProviderService]. Without a registered preference the provider
 * is never bound and no routing session can be published.
 */
@RequiresApi(Build.VERSION_CODES.R)
object RouteSessionClient {
    private val executor = Executors.newSingleThreadExecutor()
    private var callback: MediaRouter2.RouteCallback? = null

    @Synchronized
    fun register(context: Context) {
        if (callback != null) return
        val cb = object : MediaRouter2.RouteCallback() {}
        callback = cb
        runCatching {
            MediaRouter2.getInstance(context).registerRouteCallback(
                executor,
                cb,
                RouteDiscoveryPreference.Builder(
                    listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO),
                    false,
                ).build(),
            )
        }.onFailure {
            AppLog.w("SonosRouteProvider", "registerRouteCallback failed: ${it.message}")
            callback = null
        }
    }

    @Synchronized
    fun unregister(context: Context) {
        val cb = callback ?: return
        callback = null
        runCatching { MediaRouter2.getInstance(context).unregisterRouteCallback(cb) }
    }
}
