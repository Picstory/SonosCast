package at.seisi.simpleaudiostream

import android.accessibilityservice.AccessibilityService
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
    private var overlayLabel: TextView? = null
    private var overlayBar: ProgressBar? = null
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
            // onDelta is posted to CastService's main handler, so the new
            // volume is not in SonosRouteState yet; compute it for display.
            val newVolume = (SonosRouteState.volume + delta).coerceIn(0, 100)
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
            val label = overlayLabel
            val bar = overlayBar
            if (overlayView == null || label == null || bar == null) {
                val newLabel = TextView(this).apply {
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    gravity = Gravity.CENTER
                }
                val newBar = ProgressBar(
                    this, null, android.R.attr.progressBarStyleHorizontal,
                ).apply {
                    max = 100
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
                    addView(newLabel)
                    addView(newBar)
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(48)
                }
                getSystemService(WindowManager::class.java).addView(container, params)
                overlayView = container
                overlayLabel = newLabel
                overlayBar = newBar
            }
            val name = SonosRouteState.speakerName.ifBlank { "Sonos" }
            overlayLabel?.text = "$name  $volume%"
            overlayBar?.progress = volume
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
        overlayLabel = null
        overlayBar = null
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
