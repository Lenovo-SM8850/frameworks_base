/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack

import android.content.res.Resources
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.footer.ui.view.FooterView
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.ExpandableView
import com.android.systemui.statusbar.notification.row.StackScrollerDecorView

/**
 * Places the cards of a pile. It only calculates: the cards come in with the place they have in the
 * list, and leave with the one in the pile. The arrays are kept, so that a frame allocates nothing.
 */
class ColorOsPileMath(private val sizes: Sizes) {
    /** All in pixels. */
    data class Sizes(
        val gap: Float,
        /** How far before its stop the last card gets slower, and starts to get smaller. */
        val slowY: Float,
        val slowScale: Float,
        /** The way over which a waiting card fades with the strip that is left for it. */
        val fade: Float,
        /** A card taller than this is held as if it were [tallHeld], so its header stays. */
        val tall: Float,
        val tallHeld: Float,
        /** What shows of the first and of the second card under the last one. */
        val firstEdge: Float,
        val secondEdge: Float,
    )

    var count = 0
        private set

    /** The top of each card, without its scale. */
    var y = FloatArray(0)
        private set

    var height = FloatArray(0)
        private set

    var scale = FloatArray(0)
        private set

    var alpha = FloatArray(0)
        private set

    var hidden = BooleanArray(0)
        private set

    /** The bottom of the last card that is whole on the lock screen. */
    var wholeBottom = 0f
        private set

    fun clear() {
        count = 0
    }

    fun add(top: Float, cardHeight: Float) {
        if (count == y.size) grow()
        y[count] = top
        height[count] = cardHeight
        scale[count] = 1f
        alpha[count] = 1f
        hidden[count] = false
        count++
    }

    private fun grow() {
        val size = maxOf(16, y.size * 2)
        y = y.copyOf(size)
        height = height.copyOf(size)
        scale = scale.copyOf(size)
        alpha = alpha.copyOf(size)
        hidden = hidden.copyOf(size)
    }

    /** The visible bottom of a card, as it gets smaller towards its middle. */
    fun bottomOf(i: Int): Float = y[i] + height[i] * (1f + scale[i]) / 2f

    /** The visible top of a card. */
    fun topOf(i: Int): Float = y[i] + height[i] * (1f - scale[i]) / 2f

    /**
     * The shade: a card stops at the [bottom] and waits there, smaller, under the card above it.
     * The cards after it are hidden.
     *
     * @param slowsLast whether the last card gets slower before it stops. There has to be something
     *   after it that lets it leave that zone when the list is at its end.
     */
    fun slide(bottom: Float, slowsLast: Boolean) {
        var above = 0f
        var isFull = false
        for (i in 0 until count) {
            val at = y[i]
            val held = if (height[i] > sizes.tall) minOf(sizes.tallHeld, height[i]) else height[i]
            val slows = slowsLast && i == count - 1
            val stop = bottom - held
            val slow = if (slows) stop - sizes.slowY else stop
            val shrinkFrom = if (slows) stop - sizes.slowScale else stop
            if (at > slow) y[i] = mix(slow, stop, part(at - slow, sizes.slowY + held))
            scale[i] =
                mix(1f, SMALL, part(at - shrinkFrom, (sizes.slowScale + held) * SHRINK_REACH))
            alpha[i] = if (i == 0) 1f else part(bottom - above, sizes.fade)
            hidden[i] = isFull
            above = y[i] + height[i]
            isFull = isFull || above >= bottom
        }
    }

    /**
     * The lock screen: the cards that are whole stay where they are, and the next two show an edge
     * each, right under the last whole one. The cards after them are hidden.
     *
     * @return the index of the first card in the pile, or the number of cards if there is none
     */
    fun pile(bottom: Float): Int {
        var first = count
        for (i in 0 until count) {
            if (y[i] + height[i] + edges(count - 1 - i) > bottom + ROUNDING) {
                first = i
                break
            }
        }
        wholeBottom = if (first > 0) y[first - 1] + height[first - 1] else bottom - edges(count)
        var edge = wholeBottom
        for (i in first until count) {
            when (i - first) {
                0 -> edge += sizes.firstEdge
                1 -> edge += sizes.secondEdge
                else -> hidden[i] = true
            }
            scale[i] = if (i == first) FIRST_SCALE else SMALL
            y[i] = edge - height[i] * (1f + scale[i]) / 2f
        }
        return first
    }

    /** The room that the edges of [cards] take. */
    private fun edges(cards: Int): Float =
        when {
            cards <= 0 -> 0f
            cards == 1 -> sizes.firstEdge
            else -> sizes.firstEdge + sizes.secondEdge
        }

    companion object {
        const val SMALL = 0.8f
        const val FIRST_SCALE = 0.9f
        private const val SHRINK_REACH = 1.5f
        /** The height of the stack is a whole number of pixels. */
        private const val ROUNDING = 1f

        private fun mix(from: Float, to: Float, amount: Float) = from + (to - from) * amount

        private fun part(value: Float, whole: Float): Float =
            if (value <= 0f) 0f else if (value >= whole) 1f else value / whole

        /** How strong the mask over a card is of which the part [covered] is under another. */
        @JvmStatic
        fun mask(covered: Float): Float {
            val double = covered.coerceIn(0f, 1f) * 2f
            if (double > 1f) return mix(0.04f, 0.08f, double - 1f)
            val left = 1f - double
            return 0.04f * (1f - left * left * left)
        }

        /** What is left of the content of a card on the lock screen, where the number is on it. */
        @JvmStatic
        fun contentAlpha(covered: Float): Float = 1f - part(covered - 0.1f, 0.25f)
    }
}

/** Puts the notifications into the pile, after the stock algorithm has given each its place. */
class ColorOsPile {
    private var math = ColorOsPileMath(ColorOsPileMath.Sizes(0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f))
    private var gap = 0f
    private var radius = 0f

    /** The way that a pull past an end moves the cards of the shade. */
    val pull = ColorOsPull()

    private val cards = ArrayList<ExpandableView>()
    private var hasScaled = false

    fun updateResources(resources: Resources, gap: Float) {
        val density = resources.displayMetrics.density
        this.gap = gap
        radius = ColorOsPileStyle.cornerRadius(resources).toFloat()
        math =
            ColorOsPileMath(
                ColorOsPileMath.Sizes(
                    gap = gap,
                    slowY = SLOW_Y_DP * density,
                    slowScale = SLOW_SCALE_DP * density,
                    fade = FADE_DP * density,
                    tall = TALL_DP * density,
                    tallHeld = TALL_HELD_DP * density,
                    firstEdge = resources.getDimension(R.dimen.notification_pile_first_edge),
                    secondEdge = resources.getDimension(R.dimen.notification_pile_second_edge),
                )
            )
    }

    /** What the notifications do now, one of the modes in [ColorOsPileStyle]. */
    fun modeFor(ambientState: AmbientState, isOnLockScreen: Boolean): Int =
        when {
            !ColorOsPileStyle.isOn -> ColorOsPileStyle.MODE_OFF
            // Heads-up, pulsing and the always-on display have no list.
            !ambientState.isShadeExpanded ||
                ambientState.isPulsing ||
                ambientState.isPulseExpanding ||
                ambientState.dozeAmount == 1f -> ColorOsPileStyle.MODE_OFF
            isOnLockScreen -> ColorOsPileStyle.MODE_LOCK_SCREEN
            else -> ColorOsPileStyle.MODE_SHADE
        }

    /** Changes the states of the [children] for the [AmbientState.getPileMode] of this pass. */
    fun apply(children: List<ExpandableView>, ambientState: AmbientState, stackTop: Float) {
        val mode = ambientState.pileMode
        if (mode != ColorOsPileStyle.MODE_SHADE) pull.clear()
        if (mode == ColorOsPileStyle.MODE_OFF) {
            if (hasScaled) release(children)
            return
        }
        math.clear()
        cards.clear()
        var hasFooter = false
        for (i in children.indices) {
            val child = children[i]
            child.viewState.inPile = false
            if (child is FooterView) hasFooter = true
            if (!isCard(child)) continue
            if (isOutOfList(child, ambientState)) {
                setScale(child, 1f)
                child.viewState.clipTopAmount = 0
                continue
            }
            cards.add(child)
        }
        pull.setCount(cards.size)
        for (i in cards.indices) {
            val state = cards[i].viewState
            math.add(state.yTranslation + pull.offset(i), state.height.toFloat())
        }
        val bottom = stackTop + ambientState.interpolatedStackHeight
        if (mode == ColorOsPileStyle.MODE_SHADE) {
            math.slide(bottom, hasFooter)
            applyCards()
            placeHeaders(children)
        } else {
            val first = math.pile(bottom)
            applyCards()
            finishLockScreen(children, ambientState, first)
        }
        cards.clear()
    }

    private fun applyCards() {
        for (i in cards.indices) {
            val state = cards[i].viewState
            state.setYTranslation(math.y[i], "ColorOsPile")
            if (math.alpha[i] < 1f) state.setAlpha(state.alpha * math.alpha[i], "ColorOsPile")
            state.inShelf = false
            if (math.hidden[i]) {
                state.hidden = true
                state.headsUpIsVisible = false
            }
            setScale(cards[i], math.scale[i])
            // A tall card must not show above the one it waits under. The round corners of that
            // one need something behind them.
            val over = if (i == 0) 0f else math.bottomOf(i - 1) - radius - math.topOf(i)
            state.clipTopAmount = maxOf(0f, over / math.scale[i]).toInt()
        }
    }

    private fun finishLockScreen(
        children: List<ExpandableView>,
        ambientState: AmbientState,
        first: Int,
    ) {
        var notifications = 0
        for (i in first until cards.size) {
            cards[i].viewState.inPile = true
            if (cards[i] is ExpandableNotificationRow) notifications++
        }
        if (first == 0 && cards.isNotEmpty()) {
            // There is no card above, so nothing else cuts these off.
            for (i in 0 until minOf(2, cards.size)) {
                val over = (math.wholeBottom - math.topOf(i)) / math.scale[i]
                val state = cards[i].viewState
                state.clipTopAmount = maxOf(state.clipTopAmount, over.toInt())
            }
        }
        var card = 0
        for (i in children.indices) {
            val child = children[i]
            if (card < cards.size && child === cards[card]) card++
            else if (child is SectionHeaderView && card >= first) child.viewState.hidden = true
        }
        ambientState.shelf?.setPile(math.wholeBottom + gap, notifications)
    }

    /** A header goes up with the card after it when that waits, and fades under the one before. */
    private fun placeHeaders(children: List<ExpandableView>) {
        var card = 0
        for (i in children.indices) {
            val child = children[i]
            if (card < cards.size && child === cards[card]) {
                card++
                continue
            }
            val state = child.viewState
            val pulled = pull.offset(minOf(card, cards.size - 1))
            if (pulled != 0f && child is StackScrollerDecorView) {
                state.setYTranslation(state.yTranslation + pulled, "ColorOsPile.pull")
            }
            if (child !is SectionHeaderView || card >= cards.size) continue
            val headerHeight = state.height.toFloat()
            val up = math.y[card] - (headerHeight + gap) * HEADER_REACH
            if (up < state.yTranslation) state.setYTranslation(up, "ColorOsPile.header")
            if (card > 0 && headerHeight > 0f) {
                val over = math.bottomOf(card - 1) - state.yTranslation
                val left = (1f - over / headerHeight).coerceIn(0f, 1f)
                if (left < 1f) state.setAlpha(state.alpha * left, "ColorOsPile.header")
            }
            if (math.hidden[card]) state.hidden = true
        }
    }

    /** Gives the cards their own size back, until each has it. */
    private fun release(children: List<ExpandableView>) {
        hasScaled = false
        for (i in children.indices) {
            val state = children[i].viewState
            state.inPile = false
            state.clipTopAmount = 0
            setScale(children[i], 1f)
        }
    }

    private fun setScale(view: ExpandableView, scale: Float) {
        val state = view.viewState
        if (scale != 1f) state.isPileScaled = true else if (!state.isPileScaled) return
        hasScaled = true
        // A glass card also gets a bit smaller while it is swiped.
        val swipeScale = (view as? ExpandableNotificationRow)?.glassSwipeScale ?: 1f
        state.pileScale = scale
        state.scaleX = scale * swipeScale
        state.scaleY = scale * swipeScale
        if (scale == 1f && view.scaleY == swipeScale) state.isPileScaled = false
    }

    companion object {
        private const val SLOW_Y_DP = 40f
        private const val SLOW_SCALE_DP = 30f
        private const val FADE_DP = 12f
        private const val TALL_DP = 134f
        private const val TALL_HELD_DP = 98f
        private const val HEADER_REACH = 0.8f

        /** Whether [view] is a notification or another card, and no header, footer or message. */
        @JvmStatic
        fun isCard(view: ExpandableView): Boolean =
            view !is StackScrollerDecorView

        /** Whether [view] is somewhere else than in the list: a heads-up, or opening its app. */
        @JvmStatic
        fun isOutOfList(view: ExpandableView, ambientState: AmbientState): Boolean =
            view === ambientState.trackedHeadsUpRow ||
                view.isPinned ||
                view.isHeadsUpAnimatingAway ||
                view.isExpandAnimationRunning ||
                view.hasExpandingChild() ||
                (view.mustStayOnScreen() && !view.viewState.headsUpIsVisible)
    }
}
