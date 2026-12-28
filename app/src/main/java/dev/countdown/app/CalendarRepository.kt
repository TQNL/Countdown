// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 TQNL and contributors

package dev.countdown.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

data class DeviceCalendar(val id: Long, val name: String)

data class CalendarEvent(
    val id: Long,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val recurring: Boolean,
    val title: String,
    val calendarId: Long,
    val calendarName: String,
    val syncId: String? = null,
    val uid2445: String? = null,
    val accountName: String? = null,
    val originalInstance: Long? = null
) : java.io.Serializable {
    fun date() = Instant.ofEpochMilli(begin)
        .atZone(if (allDay) ZoneOffset.UTC else ZoneId.systemDefault()).toLocalDate()
    fun dateLabel(): String = date().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    fun timeLabel(): String = if (allDay) "All day" else Instant.ofEpochMilli(begin)
        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
}

class CalendarRepository(private val context: Context) {
    fun hasAccess() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(): List<DeviceCalendar> {
        val result = mutableListOf<DeviceCalendar>()
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
            arrayOf("_id", "calendar_displayName"), null, null, "calendar_displayName ASC")?.use { cursor ->
            while (cursor.moveToNext()) result += DeviceCalendar(cursor.getLong(0), cursor.getString(1).orEmpty())
        }
        return result
    }

    /** Bounded range and result count keep a large synced calendar usable on older phones. */
    fun events(from: Long, to: Long, search: String = "", calendarId: Long? = null): List<CalendarEvent> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val selection = mutableListOf("deleted = 0", "(eventStatus IS NULL OR eventStatus != 2)")
        val args = mutableListOf<String>()
        if (search.isNotBlank()) {
            selection += "title LIKE ? ESCAPE '\\'"
            args += "%${search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")}%"
        }
        if (calendarId != null) { selection += "calendar_id = ?"; args += calendarId.toString() }
        val result = mutableListOf<CalendarEvent>()
        context.contentResolver.query(uri, arrayOf("event_id", "begin", "end", "allDay", "rrule", "title",
            "calendar_id", "calendar_displayName", "rdate"), selection.joinToString(" AND "), args.toTypedArray(), "begin ASC, title ASC")?.use { c ->
            while (c.moveToNext() && result.size < 2001) result += CalendarEvent(
                c.getLong(0), c.getLong(1), c.getLong(2), c.getInt(3) == 1,
                !c.getString(4).isNullOrEmpty() || !c.getString(8).isNullOrEmpty(), c.getString(5).orEmpty().ifBlank { "Untitled event" },
                c.getLong(6), c.getString(7).orEmpty()
            )
        }
        return result
    }

    fun resolve(selection: WidgetSelection, widgetId: Int? = null): CalendarEvent? {
        val event = resolveEvent(selection,
            byId = { queryEvents("_id = ?", listOf(it.toString())).firstOrNull() },
            byIdentity = { where, args -> queryEvents(where, args) },
            instance = ::occurrence
        ) ?: return null
        if (widgetId != null) WidgetStore(context).repair(widgetId, selection, event)
        return event
    }

    private fun queryEvents(where: String, args: List<String>): List<CalendarEvent> {
        val projection = arrayOf("_id", "dtstart", "dtend", "allDay", "title", "calendar_id",
            "calendar_displayName", "rrule", "rdate", "_sync_id", "uid2445", "account_name",
            "originalInstanceTime")
        val cursor = checkNotNull(context.contentResolver.query(CalendarContract.Events.CONTENT_URI,
            projection, "$ACTIVE AND ($where)", args.toTypedArray(), "_id ASC"))
        return cursor.use { c ->
            fun optional(i: Int) = c.getString(i)?.takeIf { it.isNotBlank() }
            buildList {
                while (c.moveToNext()) add(CalendarEvent(
                    c.getLong(0), c.getLong(1), c.getLong(2), c.getInt(3) == 1,
                    optional(7) != null || optional(8) != null, optional(4) ?: "Untitled event",
                    c.getLong(5), c.getString(6).orEmpty(), optional(9), optional(10), optional(11),
                    if (c.isNull(12)) null else c.getLong(12)
                ))
            }
        }
    }

    private fun occurrence(event: CalendarEvent, begin: Long): CalendarEvent? {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, begin + 1)
        }.build()
        val cursor = checkNotNull(context.contentResolver.query(uri, arrayOf("end", "allDay", "title"),
            "event_id = ? AND begin = ? AND $ACTIVE", arrayOf(event.id.toString(), begin.toString()), null))
        return cursor.use { c ->
            if (!c.moveToFirst()) null else event.copy(begin = begin, end = c.getLong(0),
                allDay = c.getInt(1) == 1, title = c.getString(2).orEmpty().ifBlank { "Untitled event" })
        }
    }
}

private const val ACTIVE = "deleted = 0 AND (eventStatus IS NULL OR eventStatus != 2)"

/** Keep provider queries lazy. A recycled row ID is a miss if its identity no longer matches. */
internal fun resolveEvent(
    selection: WidgetSelection,
    byId: (Long) -> CalendarEvent?,
    byIdentity: (String, List<String>) -> List<CalendarEvent>,
    instance: (CalendarEvent, Long) -> CalendarEvent?
): CalendarEvent? = with(selection) {
    fun CalendarEvent.syncMatches() = syncId != null && syncId == selection.syncId
    fun CalendarEvent.uidMatches() = uid2445 != null && uid2445 == selection.uid2445
    // Exceptions can share a UID with every occurrence in a series.
    fun CalendarEvent.matchesIdentity() = syncMatches() ||
        (uidMatches() && (originalInstance == null || begin == selection.begin))
    fun CalendarEvent.resolveTime(): CalendarEvent? = when {
        recurring -> instance(this, selection.begin)
        selection.recurring -> null
        else -> this
    }

    val direct = byId(eventId)
    if (direct != null && (accountName == null || accountName == direct.accountName) &&
        (syncId == null && uid2445 == null || direct.matchesIdentity())) {
        direct.resolveTime()?.let { return it }
    }

    val keys = listOfNotNull(syncId?.let { "_sync_id" to it }, uid2445?.let { "uid2445" to it })
    if (keys.isEmpty()) return null
    val candidates = byIdentity(keys.joinToString(" OR ") { "${it.first} = ?" }, keys.map { it.second })
        .filter { it.matchesIdentity() && (it.id != direct?.id || accountName != direct.accountName) }
        .sortedWith(compareByDescending<CalendarEvent> { accountName != null && it.accountName == accountName }
            .thenByDescending { it.syncMatches() && it.uidMatches() }
            .thenByDescending { it.syncMatches() }
            .thenByDescending { it.begin == begin })
    candidates.firstNotNullOfOrNull { it.resolveTime() }
}
