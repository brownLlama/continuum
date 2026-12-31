// The seasons and special days on the keyboard: whether anything shows, where it goes, and what touches do to it.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.brownllama.continuum.keyboard.KeyboardView.Panel
import com.brownllama.continuum.prediction.Mode

/** Decides, once each time the keyboard opens, whether something of the season or the day shows: most times, nothing does. */
internal fun KeyboardView.startSeason() {
    if (seasonRolled) return
    // Not in battery saver, with animations off, nor in a password field, as the animals.
    if (!animating || powerSave || !listener.animalMayVisit()) return
    seasonRolled = true
    val settings = seasons
    val show = settings.pick(seasonDate(), seasonRandom) ?: return
    val now = SystemClock.uptimeMillis()
    seasonTried = settings.trying != null
    seasonTaps = 0
    lastTouchAt = now
    fitGround()
    fitStage()
    scenery.start(show, now)
    dressAnimals(show)
    dressScene()
    seasonBack.show(true)
    seasonFront.show(true)
    // A day that belongs to an animal brings it along.
    if (show.effects.any { it in WITH_ANIMALS }) nextAnimalAt = 0L
    if (seasonTried) onSeasonTried()
    invalidate()
}

/** The keyboard is as ever again. */
internal fun KeyboardView.endSeason() {
    if (scenery.show == null) return
    scenery.stop()
    seasonTried = false
    animal.extras = Extras()
    meadow.clearSprouts()
    seasonBack.show(false)
    seasonFront.show(false)
    dressScene()
    invalidate()
}

/** Whether the scenery may be seen: the letters or numbers are up, not a big panel, the night or the bin. */
private val KeyboardView.seasonShows: Boolean
    get() = scenery.show != null && !panel.big && !gifSearching && !cursorMode && forgetWord == null && isShown

/** Whether somebody touched the keyboard lately: later, everything stands still, as the wind does. */
private fun KeyboardView.seasonAwake(now: Long) = animating && !powerSave && now - lastTouchAt < Wind.REST_AFTER_MS

/** A touch: what had come to rest goes on. */
internal fun KeyboardView.wakeSeason() {
    if (scenery.show == null) return
    seasonBack.invalidate()
    seasonFront.invalidate()
}

/** Tells the scenery where everything is. */
private fun KeyboardView.fitStage() {
    val u = spritePx
    val s = scenery.stage
    s.cols = width / u
    s.sky = barH / u
    s.ground = grassTop / u
    s.bottom = grassBottom / u
    s.light = theme.isLight
    val grass = grassHeight > 0
    val base = treeBase()
    s.base = if (grass && base >= grassTop + 2 * u) base / u else 0f
    s.feet = kotlin.math.floor(if (grass) (grassBottom - (animalFeetRows() - 1) * u) / u else s.ground) - 1
    fitMarkers()
    if (tree.present) s.tree.set(tree.homeLeft / u, tree.homeTop / u, tree.homeLeft / u + tree.cols, tree.homeTop / u + tree.rows) else s.tree.setEmpty()
    if (sapling.present) s.pine.set(sapling.left / u, sapling.top / u, sapling.left / u + sapling.cols, sapling.top / u + sapling.rows) else s.pine.setEmpty()
    s.from = (if (sapling.present) s.pine.right else 0f) + STAGE_GAP
    s.to = (if (mushroom.present) mushroom.left / u else if (tree.present) s.tree.left else s.cols) - STAGE_GAP
}

/** Puts the season on the grass, the tree and what stands beside it, as far as it has come. */
private fun KeyboardView.dressScene() {
    val show = scenery.show
    val snow = scenery.snowLevel()
    val leaves = scenery.leafLevel()
    var changed = false
    if (grass.snow != snow || grass.leaves != leaves) {
        grass.snow = snow
        grass.leaves = leaves
        changed = true
    }
    sapling.snow = snow > 0
    mushroom.snow = snow > 0
    changed = when {
        show == null -> tree.wear(Tree.Dress.NONE, 0f)
        Effect.AUTUMN_TREE in show -> tree.wear(Tree.Dress.AUTUMN, AUTUMN_FROM + (1 - AUTUMN_FROM) * show.progress)
        // The blossom is fullest in the middle of spring.
        Effect.BLOSSOM in show -> tree.wear(Tree.Dress.BLOSSOM, 1 - kotlin.math.abs(2 * show.progress - 1) * 0.7f)
        snow > 0 -> tree.wear(Tree.Dress.SNOW, snow / 5f)
        else -> tree.wear(Tree.Dress.NONE, 0f)
    } || changed
    if (!changed) return
    // Not while drawing: the keyboard's next frame.
    post { invalidate() }
}

/** What the season adds to the animals' visits. */
private fun KeyboardView.dressAnimals(show: Show) {
    animal.extras = Extras(
        outfit = { kind ->
            when {
                Effect.BHAI_TIKA in show -> Outfit.SEVEN_COLORS
                Effect.DASHAMI in show -> Outfit.TIKA
                Effect.KUKUR in show && kind.key == "alex" -> Outfit.GARLAND
                Effect.GAI in show && kind.key == "cow" -> Outfit.GARLAND
                Effect.WINTER_FRIENDS in show && kind.key == "schibu" -> Outfit.SCARF
                Effect.SUNGLASSES in show && kind.key == "schimba" -> Outfit.SUNGLASSES
                else -> null
            }
        },
        lamb = Effect.LAMB in show,
        snowflake = Effect.WINTER_FRIENDS in show,
        garland = Effect.NAVAMI in show,
        shade = if (Effect.SUNGLASSES in show && tree.present) (tree.homeLeft / spritePx).toInt() - SHADE_COLS else -1,
        heap = { scenery.heapColumn() },
        onHeap = {
            scenery.scatter()
            wakeSeason()
        },
    )
}

/** The animals that may visit now: the ones picked in the settings, or all, to try out an effect that needs one. */
internal val KeyboardView.guests: List<Species>
    get() = if (seasonTried && scenery.show?.effects.orEmpty().any { it in WITH_ANIMALS }) Species.ALL else animals

/** The animal this day or season is about, if one that may visit is; null for any. */
internal fun KeyboardView.seasonVisitor(): Species? {
    val show = scenery.show ?: return null
    // One of [keys] that may visit.
    fun picked(vararg keys: String) = guests.filter { it.key in keys }.randomOrNull()
    return when {
        Effect.GAI in show -> Species.COW
        Effect.KUKUR in show -> picked("alex")
        Effect.WINTER_FRIENDS in show -> picked("schibu", "alex")
        Effect.LAMB in show -> picked("nibu", "scheepu")
        Effect.SUNGLASSES in show -> picked("schimba")
        else -> null
    }
}

/** Whether [visitor] comes by car (Maha Navami, when they are blessed) or on foot, to be seen; null: as it likes. */
internal fun KeyboardView.seasonDrive(visitor: Species): Boolean? {
    val show = scenery.show ?: return null
    return when {
        visitor.key == "cow" -> false
        Effect.NAVAMI in show && animal.cars.isNotEmpty() && (seasonTried || animal.acts.drive) -> true
        show.effects.any { it in WITH_ANIMALS } && (seasonTried || animal.acts.walks) -> false
        else -> null
    }
}

/** The visiting animal leaves its prints in the snow. */
internal fun KeyboardView.leavePrints() {
    if (!scenery.has(Effect.FOOTPRINTS) || !animal.visiting || grassHeight <= 0) return
    // Under its hind feet, or the car's back wheels.
    val behind = if (animal.inCar) 0 else 7
    val col = if (animal.heading > 0) animal.gridLeft + behind else animal.gridLeft + Species.W - 2 - behind
    if (col in 0 until scenery.stage.cols.toInt()) scenery.track(col, animal.inCar)
}

/** A finger landed: a letter shakes its snow off, the bells ring, and every few letters a flower comes up. */
internal fun KeyboardView.seasonTouched(p: Pointer) {
    if (scenery.show == null) return
    if (p.area == Area.KEY || p.area == Area.LETTERS) scenery.ring()
    if (panel != Panel.LETTERS) return
    val letter = when {
        p.area == Area.KEY && p.key?.kind == Kind.LETTER -> p.key.label[0].lowercaseChar()
        p.area == Area.LETTERS && mode == Mode.MINI -> layout.miniOrder[Math.round(slotAt(p.downX)).coerceIn(0, 25)]
        else -> return
    }
    if (scenery.has(Effect.SNOW_KEYS) && findCap(letter)) scenery.shake(letter - 'a', capRect.centerX() / spritePx, capRect.top / spritePx)
    if (scenery.has(Effect.SPROUTS) && seasonTaps++ % TAPS_PER_FLOWER == 0) {
        if (meadow.sprout(SystemClock.uptimeMillis())) grassLayer.invalidate()
    }
}

/** A swipe by [dx] px: the leaves whirl, the seeds fly. */
internal fun KeyboardView.seasonSwiped(p: Pointer, dx: Float) {
    if (scenery.show == null) return
    scenery.swipe((kbLeft + p.downX) / spritePx, p.downY / spritePx, dx >= 0)
    wakeSeason()
}

/** Finds the top of [letter] as it is drawn: its left end, height and width go to [capRect] (px on the screen); false if it isn't showing. */
private fun KeyboardView.findCap(letter: Char): Boolean {
    val x: Float
    val y: Float
    text.textSize = keyTextSize
    val gliding = switching?.now
    if (gliding != null) {
        val i = 2 * (letter - 'a')
        x = gliding[i]
        y = gliding[i + 1]
        text.textSize = switching!!.size
    } else if (mode == Mode.MINI) {
        val slot = layout.miniOrder.indexOf(letter)
        if (slot < 0) return false
        x = slotCenter(slot)
        y = miniLetterY(layout.row(letter))
    } else {
        val key = keys.firstOrNull { it.kind == Kind.LETTER && it.label[0].lowercaseChar() == letter } ?: return false
        x = key.face.centerX()
        y = key.face.centerY()
    }
    val s = upper(letter.toString())
    text.typeface = regular
    text.getFontMetrics(metrics)
    text.getTextBounds(s, 0, 1, capBounds)
    val left = kbLeft + x - text.measureText(s) / 2 + capBounds.left
    val top = y - (metrics.ascent + metrics.descent) / 2 + capBounds.top
    capRect.set(left, top, left + capBounds.width(), top)
    return true
}

/** The scenery behind the letters; ms until it next changes, or [Scenery.REST]. */
internal fun KeyboardView.drawSeasonBack(c: Canvas): Long {
    if (!seasonShows) return Scenery.REST
    val now = SystemClock.uptimeMillis()
    fitStage()
    val h = grassHeight
    val next = scenery.drawBack(c, now, seasonAwake(now)) { from, to ->
        if (h > 0) {
            grass.drawFront(c, grassBottom - h, from, to, meadow)
            drawFoot(c, (from + 1) * spritePx, (to - 1) * spritePx)
        }
    }
    dressScene()
    return next
}

/** The snow on the letters: it lies on top of each, never over it, so all stay easy to read. */
private fun KeyboardView.drawCaps(c: Canvas) {
    val u = spritePx
    // Its underside is a shade darker, to keep it apart from the letter.
    val top = if (theme.isLight) 0xFFB3CDE6.toInt() else 0xFFF4F8FF.toInt()
    val under = if (theme.isLight) 0xFF8FB2D3.toInt() else 0xFF9DBAD8.toInt()
    for (letter in 'a'..'z') {
        val i = letter - 'a'
        val level = scenery.capLevel(i)
        if (level == 0 || !findCap(letter)) continue
        val from = kotlin.math.floor(capRect.left / u).toInt()
        val to = maxOf(from + 3, kotlin.math.ceil(capRect.right / u).toInt())
        val foot = capRect.top
        pixels.color = under
        c.drawRect(from * u, foot - u, to * u, foot, pixels)
        pixels.color = top
        // Uneven on top, a heap deeper than the first fall, its ends rounded off.
        for (col in from until to) {
            val end = minOf(col - from, to - 1 - col)
            val rows = 1 + level - (if (end == 0) level else if (end == 1) 1 else 0) - if (GrassField.noise(col / 2 + i * 31, 63) < 0.35f) 1 else 0
            if (rows > 0) c.drawRect(col * u, foot - (1 + rows) * u, (col + 1) * u, foot - u, pixels)
        }
    }
}

/** The scenery in front of the letters; ms until it next changes, or [Scenery.REST]. */
internal fun KeyboardView.drawSeasonFront(c: Canvas): Long {
    if (!seasonShows) return Scenery.REST
    val now = SystemClock.uptimeMillis()
    fitStage()
    if (scenery.has(Effect.SNOW_KEYS) && panel == Panel.LETTERS) drawCaps(c)
    return scenery.drawFront(c, now, seasonAwake(now), tree::crownSpot, meadow.flowers)
}

/** The scenery's layers cover the whole keyboard. */
internal fun KeyboardView.placeSeasonLayers() {
    for (layer in listOf(seasonBack, seasonFront)) {
        if (layer.width == width && layer.height == height) continue
        layer.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        layer.layout(0, 0, width, height)
    }
}

/** What needs an animal to be seen. */
private val WITH_ANIMALS = setOf(
    Effect.WINTER_FRIENDS, Effect.LAMB, Effect.SUNGLASSES, Effect.LEAF_PILE, Effect.FOOTPRINTS,
    Effect.KUKUR, Effect.GAI, Effect.BHAI_TIKA, Effect.DASHAMI, Effect.NAVAMI,
)
/** How far things keep from the pine and the mushroom, and Schimba's place from the tree (sprite pixels). */
private const val STAGE_GAP = 6f
private const val SHADE_COLS = 8
/** Scratch for [findCap]: the letter's outline, and where its top is. */
private val capBounds = Rect()
private val capRect = RectF()
/** A flower comes up every so many letters. */
private const val TAPS_PER_FLOWER = 5
/** How far the tree has turned on the first day of autumn. */
private const val AUTUMN_FROM = 0.2f
