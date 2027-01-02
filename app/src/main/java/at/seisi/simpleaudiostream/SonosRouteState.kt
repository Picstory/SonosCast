package at.seisi.simpleaudiostream

/**
 * Shared state between [CastService] and [SonosRouteProviderService].
 *
 * Kept in its own file with no API 30+ types so CastService can touch it on
 * API 29, where MediaRouter2 does not exist and the provider service class
 * must never be loaded. The provider registers [publisher] when the system
 * binds it; CastService invokes it after every state change and the provider
 * reconciles routes/session with the state (publish, update, or release).
 */
object SonosRouteState {
    @Volatile var casting: Boolean = false
    @Volatile var speakerName: String = ""
    @Volatile var volume: Int = 0

    /** Called (on a binder thread) when the system volume panel sets the volume. */
    @Volatile var onVolumeChanged: ((Int) -> Unit)? = null

    /** True when the speaker volume is known and can be adjusted relatively. */
    @Volatile var volumeKnown: Boolean = false

    /**
     * Called by VolumeKeyAccessibilityService with a relative delta (+2/-2)
     * when it intercepts a hardware volume key while casting.
     */
    @Volatile var onVolumeDelta: ((Int) -> Unit)? = null

    /**
     * Called by VolumeKeyAccessibilityService while the keyguard is locked
     * with the volume being shown, and with null when the overlay hides.
     * The accessibility overlay's contents are not redrawn above the
     * keyguard on some devices, so CastService mirrors the value into its
     * public notification, which the lock screen does show.
     */
    @Volatile var onVolumeShown: ((Int?) -> Unit)? = null

    /** Set by the provider service while bound; null on API 29 / not bound yet. */
    @Volatile var publisher: (() -> Unit)? = null
}
