// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 TQNL and contributors

package dev.countdown.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import org.json.JSONObject

data class WidgetSelection(
    val eventId: Long, val begin: Long, val recurring: Boolean, val showDate: Boolean,
    val showHours: Boolean = false, val syncId: String? = null, val uid2445: String? = null,
    val accountName: String? = null
) {
    fun matches(event: CalendarEvent): Boolean = eventId == event.id && (!recurring || begin == event.begin)

    fun resolved(event: CalendarEvent) = copy(
        eventId = event.id, begin = event.begin, recurring = event.recurring,
        // A sync ID belongs to its provider account. Never carry it to another account.
        syncId = event.syncId ?: syncId?.takeIf { event.accountName == null || accountName == event.accountName },
        uid2445 = event.uid2445 ?: uid2445,
        accountName = event.accountName ?: accountName
    )

    fun encode(): String = JSONObject().put("eventId", eventId).put("begin", begin)
        .put("recurring", recurring).put("showDate", showDate).put("showHours", showHours)
        .put("_sync_id", syncId).put("uid2445", uid2445).put("account_name", accountName).toString()

    companion object {
        fun decode(raw: String): WidgetSelection? = runCatching {
            val json = JSONObject(raw)
            fun optional(key: String) = (json.opt(key) as? String)?.takeIf { it.isNotBlank() }
            WidgetSelection(json.getLong("eventId"), json.getLong("begin"), json.getBoolean("recurring"),
                json.optBoolean("showDate", true), json.optBoolean("showHours", false),
                optional("_sync_id"), optional("uid2445"), optional("account_name"))
        }.getOrNull()
    }
}

class WidgetStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("widget-selections", Context.MODE_PRIVATE)

    fun read(id: Int) = preferences.getString(id.toString(), null)?.let(WidgetSelection::decode)

    private fun write(id: Int, selection: WidgetSelection) {
        check(preferences.edit().putString(id.toString(), selection.encode()).commit()) { "Could not save widget" }
    }

    fun save(id: Int, event: CalendarEvent, showDate: Boolean, showHours: Boolean = false) {
        val picked = WidgetSelection(event.id, event.begin, event.recurring, showDate, showHours).resolved(event)
        val current = checkNotNull(CalendarRepository(context).resolve(picked)) { "Event unavailable" }
        synchronized(lock) {
            check(owns(context, id)) { "Widget removed" }
            write(id, picked.resolved(current))
        }
    }

    // Never resurrect a removed widget or overwrite an edit made during a provider query.
    fun repair(id: Int, original: WidgetSelection, event: CalendarEvent) {
        val updated = original.resolved(event)
        if (updated != original) synchronized(lock) {
            if (read(id) == original) write(id, updated)
        }
    }

    fun saveOptions(id: Int, showDate: Boolean, showHours: Boolean) = synchronized(lock) {
        val selected = checkNotNull(read(id)) { "Select an event first" }
        write(id, selected.copy(showDate = showDate, showHours = showHours))
    }

    fun name(id: Int): String = synchronized(lock) {
        preferences.getString("name-$id", null) ?: run {
            var number = preferences.getInt("next-name", 1)
            val used = preferences.all.filterKeys { it.startsWith("name-") }.values.toSet()
            while ("Widget $number" in used) number++
            val name = "Widget $number"
            check(preferences.edit().putString("name-$id", name).putInt("next-name", number + 1).commit())
            name
        }
    }

    fun rename(id: Int, value: String) = synchronized(lock) {
        val name = value.trim()
        require(name.isNotEmpty() && name.length <= 40) { "Use 1–40 characters." }
        require(ids(context).filter { it != id }.none { name(it).equals(name, ignoreCase = true) }) {
            "Another widget already uses this name."
        }
        check(preferences.edit().putString("name-$id", name).commit()) { "Could not rename widget" }
    }

    fun remove(id: Int) = synchronized(lock) {
        preferences.edit().remove(id.toString()).remove("name-$id").apply()
    }

    companion object {
        private val lock = Any()
        fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, CountdownWidgetReceiver::class.java))
        fun owns(context: Context, id: Int) = id in ids(context)
    }
}
