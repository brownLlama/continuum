package com.brownllama.continuum.fixes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.os.Looper
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.preference.PreferenceManager
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.ANIMAL_FEET_ROWS
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.keyboard.animalFeet
import com.brownllama.continuum.keyboard.drawGrass
import com.brownllama.continuum.keyboard.grassBottom
import com.brownllama.continuum.keyboard.grassHeight
import com.brownllama.continuum.keyboard.grassTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import kotlin.math.roundToInt

/** Pixel grass fills the space under the keys, from the bottom of the screen up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpaceBelowTest {
    private fun keyboard(prefs: Map<String, Any> = emptyMap()) = Keyboard(prefs).also { it.waitReady(); it.focus() }

    private fun Keyboard.px(dp: Int) = dp * context.resources.displayMetrics.density

    /** Draws the grass as a frame would, so its bitmap is built. */
    private fun Keyboard.paintGrass() = view.drawGrass(Canvas(Bitmap.createBitmap(1080, 2000, Bitmap.Config.ARGB_8888)))

    @Test fun `the space below the keyboard is 25 dp by default and at most 50`() {
        assertEquals(25, Prefs.BOTTOM_SPACE_DEFAULT)
        val plain = keyboard()
        assertEquals(25f, plain.view.bottomSpaceDp, 0f)
        val saved = keyboard(mapOf(Prefs.BOTTOM_SPACE to 60))
        assertEquals("a 60 saved by an older version is cut back to the slider's top", 50f, saved.view.bottomSpaceDp, 0f)
    }

    @Test fun `the grass grows from the bottom of the window up to the keys`() {
        val k = keyboard()
        val v = k.view
        assertEquals("it reaches the bottom of the keys", v.keyboardHeight, v.grassTop, 0f)
        assertEquals("it stands on the window's last pixel", v.height.toFloat(), v.overlayH + v.gifHeaderH + v.grassBottom, 0.01f)
        assertEquals((v.grassBottom - v.grassTop).roundToInt(), v.grassHeight)
        // Here Android has no bar under the keys, so the grass is just the space above it.
        assertEquals(k.px(25), v.grassHeight.toFloat(), 1f)
        k.paintGrass()
        assertEquals("drawn across the whole width", 1080, v.grass.imageWidth)
        assertEquals(v.grassHeight, v.grass.imageHeight)
    }

    /** What Android tells the keyboard about the bars under it: the navigation bar and its own buttons, shown or hidden. */
    private fun KeyboardView.barsUnder(navBar: Int, navShown: Boolean = true, buttons: Int = 0, buttonsShown: Boolean = false) {
        val nav = WindowInsets.Type.navigationBars()
        val cap = WindowInsets.Type.captionBar()
        // Dispatched, as Android does: onApplyWindowInsets called directly calls itself again with old-style insets.
        dispatchApplyWindowInsets(
            WindowInsets.Builder()
                .setInsetsIgnoringVisibility(nav, Insets.of(0, 0, 0, navBar))
                .setInsets(nav, if (navShown) Insets.of(0, 0, 0, navBar) else Insets.NONE)
                .setVisible(nav, navShown)
                .setInsetsIgnoringVisibility(cap, Insets.of(0, 0, 0, buttons))
                .setInsets(cap, if (buttonsShown) Insets.of(0, 0, 0, buttons) else Insets.NONE)
                .setVisible(cap, buttonsShown)
                .build(),
        )
    }

    @Test fun `the grass reaches down over Android's navigation bar`() {
        val k = keyboard()
        k.view.barsUnder(navBar = 63)
        k.layoutView()
        assertEquals(k.px(25) + 63, k.view.grassHeight.toFloat(), 1f)
    }

    @Test fun `a full-screen app that hid the navigation bar doesn't lower the keys or the grass`() {
        val k = keyboard()
        k.view.barsUnder(navBar = 63)
        k.layoutView()
        val height = k.view.measuredHeight
        val grass = k.view.grassHeight
        // A video hid the bar, and the keyboard opens (from a message's notification) before it's back.
        k.view.barsUnder(navBar = 63, navShown = false)
        k.layoutView()
        assertEquals("the keys stay where they always are", height, k.view.measuredHeight)
        assertEquals("the grass keeps its height", grass, k.view.grassHeight)
    }

    @Test fun `a keyboard view made again after the screen turns takes the navigation bar's room at once`() {
        val k = keyboard()
        val frames = { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)) }
        // A window that already knows its bars: Android tells a view added to it later nothing until they change.
        val window = Robolectric.buildActivity(Activity::class.java).setup().get()
        val frame = FrameLayout(window)
        window.setContentView(frame)
        frames()
        val nav = WindowInsets.Type.navigationBars()
        val bar = WindowInsets.Builder()
            .setInsets(nav, Insets.of(0, 0, 0, 63))
            .setInsetsIgnoringVisibility(nav, Insets.of(0, 0, 0, 63))
            .setVisible(nav, true)
            .build()
        ReflectionHelpers.setField(window.window.decorView.parent, "mLastWindowInsets", bar)
        // After a turn (a landscape video, then a portrait app) the service is asked for a new view.
        val fresh = k.ime.onCreateInputView() as KeyboardView
        frame.addView(fresh)
        assertEquals("room for the bar as soon as it's on screen", 63, fresh.systemBottom)
        frames()
        assertEquals("and it keeps it", 63, fresh.systemBottom)
    }

    @Test fun `a keyboard window that says nothing of the navigation bar asks the screen for it`() {
        val v = keyboard().view
        // After a full-screen landscape video the keyboard's window can tell it of no bar, though the screen has one.
        v.screenNavigationBar = { 48 }
        v.barsUnder(navBar = 0)
        assertEquals("the screen's bar, so the keys don't sit low", 48, v.systemBottom)
        v.barsUnder(navBar = 63)
        assertEquals("what the window says comes first", 63, v.systemBottom)
        v.screenNavigationBar = { 0 }
        v.barsUnder(navBar = 0)
        assertEquals("no bar anywhere (a phone with buttons): no room", 0, v.systemBottom)
    }

    @Test fun `each time the keyboard opens it looks at the bars again`() {
        val k = keyboard()
        val v = k.view
        // The window told it nothing, and no new insets come: Android's last word may be from before the screen turned.
        v.screenNavigationBar = { 48 }
        v.keyboardShown()
        assertEquals(48, v.systemBottom)
        k.layoutView()
        assertEquals("the grass reaches down over the bar", k.px(25) + 48, v.grassHeight.toFloat(), 1f)
    }

    @Test fun `back from a full-screen app with the keyboard open, it looks again once the switch has settled`() {
        val v = keyboard().view
        val wait = { ms: Long -> shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)) }
        // The keyboard comes up while the switch is still moving, and Android doesn't know of the bar yet.
        v.screenNavigationBar = { 0 }
        v.keyboardShown()
        assertEquals(0, v.systemBottom)
        v.screenNavigationBar = { 48 }
        wait(450)
        assertEquals("room for the bar once the switch is over", 48, v.systemBottom)
        // Closed before the late look: nothing changes while it's away.
        v.screenNavigationBar = { 0 }
        v.barsUnder(navBar = 0)
        v.keyboardShown()
        v.screenNavigationBar = { 48 }
        v.keyboardHidden()
        wait(1500)
        assertEquals(0, v.systemBottom)
    }

    @Test fun `Android's own keyboard buttons take room only while shown`() {
        val v = keyboard().view
        v.barsUnder(navBar = 63, buttons = 140, buttonsShown = true)
        assertEquals(140, v.systemBottom)
        v.barsUnder(navBar = 63, buttons = 140, buttonsShown = false)
        assertEquals("hidden (the setting): only the navigation bar is left", 63, v.systemBottom)
    }

    @Test fun `a higher value is taller grass, and 0 is none`() {
        val tall = keyboard(mapOf(Prefs.BOTTOM_SPACE to 50))
        assertEquals(tall.px(50), tall.view.grassHeight.toFloat(), 1f)
        val none = keyboard(mapOf(Prefs.BOTTOM_SPACE to 0))
        assertEquals(0, none.view.grassHeight)
        none.paintGrass()
        assertEquals("no grass is drawn at 0", 0, none.view.grass.imageHeight)
    }

    @Test fun `moving the slider changes the grass at once`() {
        val k = keyboard()
        k.paintGrass()
        PreferenceManager.getDefaultSharedPreferences(k.context).edit().putInt(Prefs.BOTTOM_SPACE, 40).commit()
        k.idle()
        assertEquals(40f, k.view.bottomSpaceDp, 0f)
        k.layoutView()
        assertEquals(k.px(40), k.view.grassHeight.toFloat(), 1f)
        k.paintGrass()
        assertEquals("redrawn at the new height", k.view.grassHeight, k.view.grass.imageHeight)
    }

    @Test fun `the animals walk on the grass, a few pixels above its bottom`() {
        val v = keyboard().view
        val feet = v.animalFeet()
        assertEquals(v.grassBottom - ANIMAL_FEET_ROWS * v.spritePx, feet, 0.01f)
        assertTrue("their feet are in the grass", feet > v.grassTop && feet < v.grassBottom)
        // On the grass's pixel grid, counted from the bottom of the window.
        val fromBottom = v.height - (v.overlayH + v.gifHeaderH + feet)
        assertEquals(0f, fromBottom % v.spritePx, 0.01f)
    }

    @Test fun `without grass the animals walk along the letter row`() {
        val v = keyboard(mapOf(Prefs.BOTTOM_SPACE to 0)).view
        assertEquals(v.letterRect.bottom - v.dp(4f), v.animalFeet(), 0.01f)
    }

    @Test fun `a tap on the grass still reaches the keys above it`() {
        val k = keyboard(mapOf(Prefs.MODE to "mini"))
        k.layoutView()
        // The middle of the grass, in view pixels (the view starts with the popups' transparent strip).
        k.tap(540f, k.view.overlayH + k.view.grassTop + k.view.grassHeight / 2f)
        assertEquals("mini mode: the grass counts as the letter row", 1, k.text.length)
    }
}
