// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 TQNL and contributors

package dev.countdown.app

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

private val WidgetRevision = longPreferencesKey("revision")

/** Invalidate Glance state as well as requesting rendering; a live Glance session
 * otherwise retains values captured before provideContent. */
suspend fun refreshWidgets(context: Context) {
    val manager = GlanceAppWidgetManager(context)
    manager.getGlanceIds(CountdownWidget::class.java).forEach { id ->
        updateAppWidgetState(context, id) { it[WidgetRevision] = System.nanoTime() }
        CountdownWidget().update(context, id)
    }
}

private data class WidgetData(val selection: WidgetSelection?, val access: Boolean, val event: CalendarEvent?, val failed: Boolean)

private suspend fun widgetData(context: Context, id: Int): WidgetData = withContext(Dispatchers.IO) {
    val selection = WidgetStore(context).read(id)
    val repository = CalendarRepository(context)
    val access = repository.hasAccess()
    val result = runCatching { if (access && selection != null) repository.resolve(selection, id) else null }
    val stillAllowed = access && repository.hasAccess()
    WidgetData(selection, stillAllowed, result.getOrNull()?.takeIf { stillAllowed }, result.isFailure)
}

class CountdownWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initial = widgetData(context, appWidgetId)
        val setup = Intent(context, MainActivity::class.java)
            .setData(Uri.parse("countdown://widget/$appWidgetId"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        provideContent {
        val revision = currentState<Preferences>()[WidgetRevision]
        val data by produceState(initial, revision) { value = widgetData(context, appWidgetId) }
        val (selection, access, event, failed) = data
        val target = if (event == null) setup else Intent(context, EventActivity::class.java)
            .setData(Uri.parse("countdown://event/$appWidgetId"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        val status = when {
            !access -> "Allow calendar access"
            selection == null -> "Select event"
            failed -> "Calendar unavailable"
            event == null -> "Event unavailable"
            else -> null
        }
            val size = LocalSize.current
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val day = event?.let { countdownDayDetail(it.begin, it.allDay, now, zone) }
            val hour = event?.takeIf { selection?.showHours == true }?.let {
                countdownHours(it.begin, it.allDay, now, zone)
            }
            val value = hour?.value ?: day?.value.orEmpty()
            val direction = hour?.direction ?: day?.direction.orEmpty()
            val description = event?.let {
                "${it.title}, ${hour?.description ?: day!!.description}, ${it.dateLabel()}"
            } ?: "$status. Tap to select an event."
            val textLayout = countdownTextLayout(size.width.value, size.height.value,
                context.resources.configuration.fontScale, value.length,
                selection?.showDate == true, direction.isNotEmpty())
            val modifier = GlanceModifier.fillMaxSize()
                .background(ColorProvider(Color(0xFFFAFAFA), Color(0xFF222222)))
                .cornerRadius(16.dp).padding(textLayout.padding.dp)
                .semantics { contentDescription = description }.clickable(actionStartActivity(target))
            Column(modifier, verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (event == null) {
                    Label(status.orEmpty(), 12, 2)
                } else if (textLayout.inline) {
                    val inline = inlineCountdown(value, direction, hour != null, textLayout.countSize,
                        size.width.value - 2 * textLayout.padding, context.resources.configuration.fontScale)
                    Label(inline.first, inline.second, 1, true)
                } else {
                    Label(event.title, textLayout.titleSize, textLayout.titleLines)
                    Label(value, textLayout.countSize, 1, true)
                    if (direction.isNotEmpty()) Label(direction, textLayout.directionSize, 1)
                    if (textLayout.showDate) Label(event.dateLabel(), textLayout.dateSize, 1)
                }
            }
        }
    }
}

@Composable
private fun Label(text: String, size: Int, lines: Int, bold: Boolean = false, left: Boolean = false) {
    Text(text, modifier = GlanceModifier.fillMaxWidth(), maxLines = lines, style = TextStyle(color = ColorProvider(Color(0xFF171717), Color(0xFFF5F5F5)), fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = if (left) TextAlign.Start else TextAlign.Center))
}

class CountdownWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CountdownWidget()
    override fun onEnabled(context: Context) { super.onEnabled(context); scheduleRefresh(context) }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStore(context).remove(it) }
        super.onDeleted(context, appWidgetIds)
    }
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WorkManager.getInstance(context).cancelUniqueWork("countdown-periodic")
        WorkManager.getInstance(context).cancelUniqueWork("countdown-calendar-watch")
    }
}
