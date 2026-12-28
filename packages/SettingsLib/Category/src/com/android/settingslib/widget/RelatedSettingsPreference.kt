/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.widget

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceViewHolder
import com.android.settingslib.widget.category.R

/**
 * A card for the end of a page, with links to settings that are elsewhere but are also looked for
 * on that page. Each preference in it is shown as a link with its title. Its preferences are not
 * rows of the list, so what is hidden has to be hidden before the page is shown.
 */
class RelatedSettingsPreference
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) :
    PreferenceGroup(context, attrs), GroupSectionDividerMixin {

    init {
        layoutResource = R.layout.settingslib_related_settings
        isSelectable = false
    }

    /**
     * Called with the next free order when this is added without one. The default order is higher
     * than the one of a [FooterPreference], so that the card is below that too.
     */
    override fun setOrder(order: Int) = super.setOrder(DEFAULT_ORDER)

    // The links are drawn in the card, not as rows of the list.
    override fun isOnSameScreenAsChildren() = false

    @SuppressLint("RestrictedApi")
    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedAbove = false
        holder.isDividerAllowedBelow = false

        val links = holder.findViewById(R.id.related_settings_links) as ViewGroup
        links.removeAllViews()
        val inflater = LayoutInflater.from(context)
        for (i in 0 until preferenceCount) {
            val preference = getPreference(i)
            if (!preference.isVisible) continue
            val link =
                inflater.inflate(R.layout.settingslib_related_settings_link, links, false)
                    as Button
            link.text = preference.title
            link.setOnClickListener { preference.performClick() }
            links.addView(link)
        }
        holder.itemView.layoutParams =
            holder.itemView.layoutParams.apply {
                height = if (links.childCount > 0) WRAP_CONTENT else 0
            }
    }
}
