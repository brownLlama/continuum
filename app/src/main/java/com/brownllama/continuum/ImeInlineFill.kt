// Password managers' suggestions (logins, addresses, cards) in the suggestion bar, on Android 11 and later.
package com.brownllama.continuum

import android.annotation.SuppressLint
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import kotlin.math.roundToInt

/** The most suggestions asked for at once. */
private const val MAX_INLINE = 5

/** What the bar has room for, and in what colours, for the password manager to draw its suggestions; null with no keyboard yet. */
@RequiresApi(Build.VERSION_CODES.R)
@SuppressLint("RestrictedApi") // The style builders are the library's public way to do this; lint takes them for internal ones.
internal fun ContinuumIME.inlineRequest(): InlineSuggestionsRequest? {
    val v = view ?: return null
    val d = resources.displayMetrics.density
    fun px(dp: Float) = (dp * d).roundToInt()
    val chip = Icon.createWithResource(this, R.drawable.inline_chip).setTint(v.theme.keyFill)
    val style = InlineSuggestionUi.newStyleBuilder()
        .setSingleIconChipStyle(ViewStyle.Builder().setBackground(chip).setPadding(px(8f), 0, px(8f), 0).build())
        .setChipStyle(ViewStyle.Builder().setBackground(chip).setPadding(px(12f), 0, px(12f), 0).build())
        .setStartIconStyle(ImageViewStyle.Builder().setLayoutMargin(0, 0, 0, 0).build())
        .setTitleStyle(TextViewStyle.Builder().setLayoutMargin(px(6f), 0, px(6f), 0).setTextColor(v.theme.text).setTextSize(14f).build())
        .setSubtitleStyle(TextViewStyle.Builder().setLayoutMargin(0, 0, px(4f), 0).setTextColor(v.theme.dim).setTextSize(12f).build())
        .setEndIconStyle(ImageViewStyle.Builder().setLayoutMargin(0, 0, 0, 0).build())
        .build()
    val styles = UiVersions.newStylesBuilder().addStyle(style).build()
    val h = v.inlineHeight
    val spec = InlinePresentationSpec.Builder(Size(px(48f), h), Size((v.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) * 2 / 3, h))
        .setStyle(styles)
        .build()
    return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(MAX_INLINE).build()
}

/** The password manager's [suggestions] arrived: shown over the bar once all are drawn, unless typing has begun. */
@RequiresApi(Build.VERSION_CODES.R)
internal fun ContinuumIME.showInline(suggestions: List<InlineSuggestion>) {
    val turn = ++inlineTurn
    val v = view ?: return
    if (suggestions.isEmpty() || inlineDismissed) return v.setInlineViews(emptyList())
    val views = arrayOfNulls<View>(suggestions.size)
    var left = suggestions.size
    for ((i, s) in suggestions.withIndex()) {
        s.inflate(this, Size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), mainExecutor) { shown ->
            views[i] = shown
            // Another answer came meanwhile, or the field was left: these are out of date.
            if (--left == 0 && turn == inlineTurn && !inlineDismissed) view?.setInlineViews(views.filterNotNull())
        }
    }
}

/** Typing has begun, or the field was left: the suggestions give the bar back. */
internal fun ContinuumIME.dismissInline() {
    if (inlineDismissed) return
    inlineDismissed = true
    view?.setInlineViews(emptyList())
}

/** Another field: its suggestions may show. */
internal fun ContinuumIME.awaitInline() {
    inlineDismissed = false
    inlineTurn++
    view?.setInlineViews(emptyList())
}
