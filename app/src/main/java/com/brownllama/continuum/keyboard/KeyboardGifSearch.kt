// The GIF search keyboard: opening and closing the search under its header.
package com.brownllama.continuum.keyboard

import com.brownllama.continuum.keyboard.KeyboardView.Panel

/** A clip or GIF was pasted: back to the letters, out of the GIF search too. */
internal fun KeyboardView.leavePicker() {
    closeGifSearch()
    showPanel(Panel.LETTERS)
}

/** The search field was tapped: the keyboard. */
internal fun KeyboardView.openGifSearch() {
    if (gifSearching) return
    markPanelChange()
    gifSearching = true
    panel = Panel.LETTERS
    gifScroll = 0f
    gridScroller.forceFinished(true)
    requestLayout()
    relayout()
    listener.onGifSearchOpen()
}
