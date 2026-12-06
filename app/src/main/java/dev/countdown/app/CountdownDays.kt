// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 TQNL and contributors

package dev.countdown.app

import java.time.Instant
import java.time.ZoneId

data class DayCountdown(val days: Long, val past: Boolean = false, val now: Boolean = false) {
    val underDay: Boolean get() = days == 0L && !now
    val value: String get() = if (now) "Now" else if (underDay) "<1" else days.toString()
    val direction: String get() = if (now) "" else
        "${if (days <= 1L) "day" else "days"} ${if (past) "ago" else "left"}"
    val compact: String get() = if (now) "Now" else
        "${if (underDay) "<1" else days}d${if (past) " ago" else ""}"
    val description: String get() = if (now) "Now" else
        "${if (underDay) "Less than 1" else days} $direction"
}

/** Complete 24-hour days to the same start instant as hours mode. Never round up. */
fun countdownDayDetail(beginMillis: Long, allDay: Boolean, now: Instant, zone: ZoneId): DayCountdown {
    val duration = java.time.Duration.between(now, countdownTarget(beginMillis, allDay, zone))
    return DayCountdown(duration.abs().toDays(), duration.isNegative, duration.isZero)
}
