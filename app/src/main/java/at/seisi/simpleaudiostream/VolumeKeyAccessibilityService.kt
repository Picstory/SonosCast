package at.seisi.simpleaudiostream

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import at.seisi.simpleaudiostream.log.AppLog

/**
 * Last-resort volume-key handling.
 *
 * When a playing app (e.g. Brave) is in the foreground, Android sends the
 * hardware volume keys to that app's stream, so neither the remote media
 * session nor the MediaRouter2 routing session ever sees them. An
 * accessibility service with key-event filtering is the only way for a
 * background app to intercept them.
 *
 * Minimal by design: it reads no window content (see
 * res/xml/accessibility_service_config.xml) and only touches the volume
 * keys, and only while casting. At all other times keys pass through
 * untouched, so the phone volume behaves normally.
 */
class VolumeKeyAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var mirroredToNotification = false

    /**
     * Volume currently shown by the overlay, accumulated locally per key
     * press. Deriving the display from SonosRouteState.volume on every
     * press is unreliable on the lock screen: the shared state is updated
     * via a main-handler post in CastService, and while the keyguard is up
     * that update can lag behind the key presses, so the pill kept showing
     * the same value until unlock. Reset when the overlay hides so the
     * next press starts from the then-current speaker volume again.
     */
    private var displayedVolume: Int? = null
    private val hideOverlay = Runnable { removeOverlay() }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VOLUME_STEP
            KeyEvent.KEYCODE_VOLUME_DOWN -> -VOLUME_STEP
            else -> return false
        }
        // Not casting (or speaker volume unknown): let the phone handle it.
        if (!SonosRouteState.casting || !SonosRouteState.volumeKnown) return false
        val onDelta = SonosRouteState.onVolumeDelta ?: return false
        // Adjust on every ACTION_DOWN, including long-press repeats;
        // consume ACTION_UP as well so the phone volume never moves.
        if (event.action == KeyEvent.ACTION_DOWN) {
            AppLog.i(TAG, "Volume key intercepted, delta $delta")
            // Accumulate from the last displayed value (see displayedVolume);
            // SonosRouteState only seeds the first press of a burst.
            val base = displayedVolume ?: SonosRouteState.volume
            val newVolume = (base + delta).coerceIn(0, 100)
            displayedVolume = newVolume
            onDelta(delta)
            showVolumeOverlay(newVolume)
        }
        return true
    }

    /**
     * Consuming the key also suppresses the system volume panel, so show a
     * small pill at the top of the screen instead. TYPE_ACCESSIBILITY_OVERLAY
     * needs no separate draw-over-apps permission from an accessibility
     * service. The window is not focusable and not touchable, so it never
     * blocks the app underneath.
     */
    private fun showVolumeOverlay(volume: Int) {
        runCatching {
            val wm = getSystemService(WindowManager::class.java)
            // Fresh view instance on every press. Reusing the shown view
            // (even removeView -> addView of the same instance, as in
            // 1.15) left the pill frozen at its first value above the
            // keyguard until unlock; a new surface has nothing stale
            // to reuse.
            overlayView?.let { runCatching { wm.removeView(it) } }
            overlayView = null

            val name = SonosRouteState.speakerName.ifBlank { "Sonos" }
            val label = TextView(this).apply {
                setTextColor(Color.WHITE)
                textSize = 14f
                gravity = Gravity.CENTER
                text = "$name  $volume%"
            }
            val bar = ProgressBar(
                this, null, android.R.attr.progressBarStyleHorizontal,
            ).apply {
                max = 100
                progress = volume
                progressTintList = ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList =
                    ColorStateList.valueOf(Color.argb(90, 255, 255, 255))
                layoutParams = LinearLayout.LayoutParams(dp(220), dp(4)).apply {
                    topMargin = dp(6)
                }
            }
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(10), dp(20), dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.argb(220, 30, 30, 30))
                }
                addView(label)
                addView(bar)
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    // Deprecated for activities, but still honored as a
                    // window flag: ask to be drawn above the keyguard.
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(48)
            }
            wm.addView(container, params)
            overlayView = container

            // Belt and braces for the lock screen: if the overlay still
            // is not redrawn above the keyguard, the public casting
            // notification (which the lock screen does render) mirrors
            // the value. Only while locked; unlocked behavior unchanged.
            val locked = getSystemService(KeyguardManager::class.java)
                ?.isKeyguardLocked == true
            if (locked) {
                mirroredToNotification = true
                SonosRouteState.onVolumeShown?.invoke(volume)
            }

            mainHandler.removeCallbacks(hideOverlay)
            mainHandler.postDelayed(hideOverlay, OVERLAY_TIMEOUT_MS)
        }.onFailure { AppLog.w(TAG, "Volume overlay failed: ${it.message}") }
    }

    private fun removeOverlay() {
        mainHandler.removeCallbacks(hideOverlay)
        overlayView?.let { view ->
            runCatching { getSystemService(WindowManager::class.java).removeView(view) }
        }
        overlayView = null
        displayedVolume = null
        if (mirroredToNotification) {
            mirroredToNotification = false
            SonosRouteState.onVolumeShown?.invoke(null)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onUnbind(intent: Intent?): Boolean {
        removeOverlay()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // We only filter key events; window events are not used.
    }

    override fun onInterrupt() {
        // Nothing to interrupt: no feedback is produced.
    }

    private companion object {
        const val TAG = "VolumeKeyService"
        const val VOLUME_STEP = 2
        const val OVERLAY_TIMEOUT_MS = 1_500L
    }
}
