// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 TQNL and contributors

package dev.countdown.app

data class CountdownTextLayout(val padding: Int, val titleSize: Int, val titleLines: Int,
    val countSize: Int, val directionSize: Int, val dateSize: Int, val showDate: Boolean,
    val inline: Boolean = false)

/** Budget every line including Android font padding before choosing the count size. */
fun countdownTextLayout(width: Float, height: Float, scale: Float, characters: Int,
    requestDate: Boolean, hasDirection: Boolean): CountdownTextLayout {
    val fontScale = scale.coerceAtLeast(1f)
    val w = width / fontScale
    val h = height / fontScale
    val padding = if (h < 150 || w < 110) 6 else 12
    val available = (height - 2 * padding) / fontScale
    val title = if (w < 110) 11 else if (h < 150) 13 else 16
    val titleLines = if (h >= 170) 2 else 1
    val direction = if (h < 150) 11 else 13
    val date = if (h < 150) 10 else 12
    val other = title * titleLines + if (hasDirection) direction else 0
    val showDate = requestDate && w >= 115 && available >= 1.5f * (other + date + 14)
    val remaining = available / 1.5f - other - if (showDate) date else 0
    val widthLimit = ((width - 2 * padding) / fontScale /
        (characters.coerceAtLeast(2) * 0.7f)).toInt()
    val count = minOf(remaining.toInt(), widthLimit, if (h < 150) 28 else 36)
    val inline = count < 10
    return CountdownTextLayout(padding, title, titleLines,
        if (inline) minOf(12, (available / 1.5f).toInt()).coerceAtLeast(1) else count,
        direction, date, showDate && !inline, inline)
}

/** In a single line the direction consumes width too. Keep "ago" unless only a sign fits. */
internal fun inlineCountdown(value: String, direction: String, hours: Boolean, maxSize: Int,
    width: Float, scale: Float): Pair<String, Int> {
    val amount = if (hours || direction.isEmpty()) value else "${value}d"
    val past = direction.endsWith("ago")
    val full = when {
        past -> "$amount ago"
        hours && direction.isNotEmpty() -> "$amount left"
        else -> amount
    }
    fun fit(text: String) = (width / scale.coerceAtLeast(1f) / (0.7f * text.length.coerceAtLeast(1)))
        .toInt().coerceIn(1, maxSize)
    if (fit(full) >= 9) return full to fit(full)
    val compact = (if (past) "−" else "") + amount.replace(" ", "")
    return compact to fit(compact)
}
