// The system's bars under the keyboard: its buttons and the navigation bar colour.
package com.brownllama.continuum

import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.brownllama.continuum.theme.KeyboardTheme

/** The system draws its IME switcher and hide-keyboard buttons in a bar under the keys. */
internal fun ContinuumIME.showSystemButtons(show: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
    val c = window?.window?.insetsController ?: return
    if (show) c.show(WindowInsets.Type.captionBar()) else c.hide(WindowInsets.Type.captionBar())
}

/** Matches the navigation bar area under the keyboard (and its button colours) to the theme. */
internal fun ContinuumIME.styleNavigationBar(theme: KeyboardTheme) {
    val w = window?.window ?: return
    @Suppress("DEPRECATION")
    w.navigationBarColor = theme.background
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        w.insetsController?.setSystemBarsAppearance(
            if (theme.isLight) WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }
}
