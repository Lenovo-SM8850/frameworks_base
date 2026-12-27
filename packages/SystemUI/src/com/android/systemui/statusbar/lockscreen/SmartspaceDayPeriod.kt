/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.lockscreen

import android.appwidget.AppWidgetHostView
import android.text.NoCopySpan
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import java.text.DateFormatSymbols
import java.util.Locale

/** Corrects the times of smartspace cards that have AM or PM last in every language. */
object SmartspaceDayPeriod {
    /** Corrects the cards that [smartspace] shows from now on. */
    fun watch(smartspace: View) {
        val views = (smartspace as? ViewGroup)?.descendants ?: return
        // A page is attached with its content, before it is measured.
        views.filterIsInstance<RecyclerView>().toList().forEach { pages ->
            pages.addOnChildAttachStateChangeListener(
                object : RecyclerView.OnChildAttachStateChangeListener {
                    override fun onChildViewAttachedToWindow(view: View) = correct(view)

                    override fun onChildViewDetachedFromWindow(view: View) {}
                }
            )
        }
        // A page that is already shown can get new content.
        smartspace.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            (view as ViewGroup).descendants.forEach(::correct)
        }
    }

    /** Corrects [card] if an app has drawn it. The times of our own cards are right. */
    private fun correct(card: View) {
        if (card !is AppWidgetHostView) return
        val locale = card.resources.configuration.locales[0]
        card.descendants.filterIsInstance<TextView>().forEach { view ->
            val text = view.text
            val fixed = fix(text.toString(), locale)
            if (!fixed.contentEquals(text)) styleLike(text, fixed)?.let { view.text = it }
        }
    }

    /** Returns [fixed] with the style of [text], or null if only parts of that have a style. */
    @VisibleForTesting
    fun styleLike(text: CharSequence, fixed: String): CharSequence? {
        if (text !is Spanned) return fixed
        val spans = text.getSpans(0, text.length, Any::class.java).filter { it !is NoCopySpan }
        if (spans.any { text.getSpanStart(it) > 0 || text.getSpanEnd(it) < text.length }) {
            return null
        }
        return SpannableString(fixed).apply {
            spans.forEach { setSpan(it, 0, length, text.getSpanFlags(it)) }
        }
    }

    /** Returns [text] with AM and PM before the times, if [locale] writes them there. */
    @VisibleForTesting
    fun fix(text: String, locale: Locale): String {
        if (':' !in text) return text
        val pattern = DateFormat.getBestDateTimePattern(locale, "hma").replace(QUOTED, "")
        val periodIndex = pattern.indexOfFirst { it in "abB" }
        val hourIndex = pattern.indexOfFirst { it in "hK" }
        if (periodIndex < 0 || hourIndex < periodIndex) return text
        val periods =
            DateFormatSymbols.getInstance(locale)
                .amPmStrings
                .filter { it.isNotEmpty() }
                .joinToString("|") { Regex.escape(it) }
        if (periods.isEmpty()) return text
        val space = if (pattern[hourIndex - 1].isLetter()) "" else " "
        // Not the start of a word, such as in the title of an event.
        val time = Regex("""(?<!\d)0?($HOUR)$SPACES($periods)$WORD_END""")
        if (!time.containsMatchIn(text)) return text
        // One AM or PM for both ends of a range belongs before the start.
        val range = Regex("""(?<!\d)0?($HOUR)\s*([-–])\s*0?($HOUR)$SPACES($periods)$WORD_END""")
        return range
            .replace(text) {
                val (start, dash, end, period) = it.destructured
                "$period$space$start $dash $end"
            }
            .let { ranges ->
                time.replace(ranges) { it.groupValues[2] + space + it.groupValues[1] }
            }
            .replace(Regex("""(\d)\s*([-–])\s*(?=(?:$periods)$space$HOUR)"""), "$1 $2 ")
    }

    private val QUOTED = Regex("'[^']*'")
    private const val HOUR = """\d{1,2}:\d{2}"""
    private const val WORD_END = """(?![\p{L}\p{N}_])"""
    private const val SPACES = """[\s\u00A0\u202F]*"""
}
