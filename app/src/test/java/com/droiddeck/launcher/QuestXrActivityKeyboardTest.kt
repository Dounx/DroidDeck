package com.droiddeck.launcher

import android.view.InputDevice
import android.view.KeyEvent
import com.droiddeck.launcher.input.GuestKeys
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class QuestXrActivityKeyboardTest {
    private fun key(code: Int, scan: Int = 0, source: Int = InputDevice.SOURCE_KEYBOARD) =
        KeyEvent(10, 20, KeyEvent.ACTION_DOWN, code, 0, 0, 1, scan, 0, source)

    @Test
    fun physicalKeyboardKeysForwardWhenCompositorIsRunning() {
        val letter = key(KeyEvent.KEYCODE_A, scan = 30)
        assertTrue(QuestXrActivity.shouldForwardKeyboardEvent(letter, GuestKeys.normalizeKeyboardEscape(letter), true))
        assertFalse(QuestXrActivity.shouldForwardKeyboardEvent(letter, GuestKeys.normalizeKeyboardEscape(letter), false))
    }

    @Test
    fun hardwareEscapeForwardsWhileAndroidBackDoesNot() {
        val esc = key(KeyEvent.KEYCODE_BACK, scan = 1)
        assertTrue(QuestXrActivity.shouldForwardKeyboardEvent(esc, GuestKeys.normalizeKeyboardEscape(esc), true))

        val back = key(KeyEvent.KEYCODE_BACK, scan = 158)
        assertFalse(QuestXrActivity.shouldForwardKeyboardEvent(back, GuestKeys.normalizeKeyboardEscape(back), true))
    }

    @Test
    fun systemAndGamepadButtonsAreNotForwardedAsKeyboardKeys() {
        for (code in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_HOME)) {
            val event = key(code)
            assertFalse(QuestXrActivity.shouldForwardKeyboardEvent(event, event, true))
        }
        val gamepad = key(KeyEvent.KEYCODE_BUTTON_A, source = InputDevice.SOURCE_GAMEPAD)
        assertFalse(QuestXrActivity.shouldForwardKeyboardEvent(gamepad, gamepad, true, controllerEvent = true))
    }
}
