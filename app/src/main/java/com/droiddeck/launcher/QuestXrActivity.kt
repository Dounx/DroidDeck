package com.droiddeck.launcher

import android.app.NativeActivity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.Surface
import android.widget.Toast
import com.droiddeck.launcher.gpu.SteamVr
import com.droiddeck.launcher.input.GuestKeys
import com.droiddeck.launcher.input.PadBridge
import com.droiddeck.launcher.session.SessionService
import com.droiddeck.launcher.session.SessionState
import com.droiddeck.launcher.session.xr.XrLayerSource
import com.droiddeck.launcher.session.xr.XrPanels
import com.droiddeck.launcher.wayland.CompositorHost
import com.droiddeck.launcher.wayland.WaylandCompositor

class QuestXrActivity : NativeActivity(), XrLayerSource {
    private var steamVrStarted = false
    @Volatile private var closing = false
    @Volatile private var steamVrStatus = SteamVr.Status.UNAVAILABLE
    private var sessionId: String? = null
    private val heldGuestKeys = linkedSetOf<Int>()
    override fun onCreate(savedInstanceState: Bundle?) {
        // NativeActivity opens the library itself, but the layer host's JNI methods resolve only
        // through a System.loadLibrary.
        System.loadLibrary("droiddeckxr")
        sessionId = SessionState.sessionId
        SessionService.setXrActivityVisible(this, true)
        super.onCreate(savedInstanceState)
    }

    fun onXrActive(active: Boolean) {
        XrPanels.setDrawing(active)
        if (active) {
            check(CompositorHost.isStarted) { "DroidDeck compositor is not running" }
            SessionService.resume(this)
            WaylandCompositor.nativeSetCardboard(false, 1, 0.064f, 3f, 4f, 0f, 0f, 90f, 0f, 0f, false, 0f)
            WaylandCompositor.nativeSetFrameGenArmed(false, 0, 0)
            WaylandCompositor.nativeSetZeroCopy(false)
            CompositorHost.attachXr()
            WaylandCompositor.nativeVsync(System.nanoTime())
            check(WaylandCompositor.nativeWaitSurface(3000)) { "XR frame GPU handshake timed out" }
        }
        SessionService.setXrActivityVisible(this, active)
        if (active) startSteamVr()
    }

    private fun startSteamVr() {
        if (!steamVrStarted) {
            steamVrStarted = true
            Thread({
                try {
                    val started = synchronized(steamVrLock) {
                        if (closing || !sessionAlive()) false else {
                            steamVrOwner = this
                            SteamVr.run(this, "start")
                        }
                    }
                    if (!started) {
                        if (!closing) leaveXr("SteamVR start failed", sessionAlive())
                        return@Thread
                    }
                    val watch = QuestSteamVrWatch(SystemClock.elapsedRealtime())
                    while (!closing) {
                        if (!sessionAlive()) {
                            leaveXr("Steam session ended", false)
                            break
                        }
                        val pausedBefore = guestPaused()
                        val status = SteamVr.status(this)
                        val paused = pausedBefore || guestPaused()
                        if (!paused) steamVrStatus = status
                        if (watch.stopped(SystemClock.elapsedRealtime(), status, paused)) {
                            leaveXr("SteamVR stopped or did not finish starting", true)
                            break
                        }
                        Thread.sleep(1000)
                    }
                } finally {
                    synchronized(steamVrLock) {
                        if (steamVrOwner === this) {
                            if (sessionAlive()) SteamVr.run(this, "stop")
                            steamVrOwner = null
                        }
                    }
                }
            }, "quest-steamvr-start").start()
        }
    }

    private fun guestPaused() = SessionState.suspending || SessionState.suspended || SessionState.resuming

    private fun sessionAlive() = SessionState.running && !SessionState.stopRequested &&
        sessionId != null && SessionState.sessionId == sessionId

    private fun leaveXr(reason: String, failed: Boolean) {
        Log.w("DroidDeckXR", reason)
        closing = true
        runOnUiThread {
            if (failed) Toast.makeText(this, R.string.cardboard_steamvr_failed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    fun onXrFrame(frameTimeNanos: Long) {
        WaylandCompositor.nativeVsync(frameTimeNanos)
    }

    fun onXrStatus(): Int = steamVrStatus.ordinal

    fun onXrHostBuffers(state: java.nio.ByteBuffer, control: java.nio.ByteBuffer) {
        runOnUiThread { if (!closing) XrPanels.attach(this, state, control) }
    }

    fun onXrHostFrame() = XrPanels.frame()

    override val context: android.content.Context get() = this
    override fun createLayer(width: Int, height: Int) = nativeCreateLayer(width, height)
    override fun layerSurface(id: Int) = nativeLayerSurface(id)
    override fun destroyLayer(id: Int) = nativeDestroyLayer(id)
    override fun setOrbImage(image: android.graphics.Bitmap) = nativeSetOrbImage(image)
    override fun leave() {
        closing = true
        finish()
    }

    private external fun nativeCreateLayer(width: Int, height: Int): Int
    private external fun nativeLayerSurface(id: Int): Surface?
    private external fun nativeDestroyLayer(id: Int)
    private external fun nativeSetOrbImage(image: android.graphics.Bitmap)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val normalized = GuestKeys.normalizeKeyboardEscape(event)
        if (shouldForwardKeyboardEvent(event, normalized, CompositorHost.isStarted)) {
            if (normalized.action == KeyEvent.ACTION_DOWN && normalized.repeatCount > 0) return true
            if (GuestKeys.send(normalized) { code, down ->
                    if (down) heldGuestKeys.add(code) else heldGuestKeys.remove(code)
                    WaylandCompositor.nativeSendKey(code, if (down) 1 else 0)
                }) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun releaseHeldGuestKeys() {
        if (heldGuestKeys.isEmpty()) return
        val keys = heldGuestKeys.toList()
        heldGuestKeys.clear()
        if (CompositorHost.isStarted) {
            for (code in keys) WaylandCompositor.nativeSendKey(code, 0)
        }
    }

    override fun onPause() {
        releaseHeldGuestKeys()
        super.onPause()
    }

    override fun onDestroy() {
        releaseHeldGuestKeys()
        closing = true
        XrPanels.detach()
        SessionService.setXrActivityVisible(this, false)
        super.onDestroy()
    }

    override fun onStop() {
        SessionService.setXrActivityVisible(this, false)
        super.onStop()
    }

    companion object {
        internal fun shouldForwardKeyboardEvent(
            event: KeyEvent,
            normalized: KeyEvent,
            compositorStarted: Boolean,
            controllerEvent: Boolean = PadBridge.isControllerKeyEvent(normalized),
        ): Boolean {
            if (!compositorStarted || controllerEvent) return false
            val systemKey = normalized.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                normalized.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                normalized.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE ||
                normalized.keyCode == KeyEvent.KEYCODE_POWER ||
                normalized.keyCode == KeyEvent.KEYCODE_HOME
            if (systemKey) return false
            val keyboardKey = normalized.keyCode != KeyEvent.KEYCODE_BACK ||
                GuestKeys.isKeyboardEscape(event.keyCode, event.scanCode)
            return keyboardKey
        }

        private val steamVrLock = Any()
        private var steamVrOwner: QuestXrActivity? = null
    }
}
