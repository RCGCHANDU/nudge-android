package com.nudge.reminders.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.nudge.reminders.MainActivity
import com.nudge.reminders.R
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.UrgencyLevel
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class NudgeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateWidgets(context.applicationContext, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        updateWidgets(context.applicationContext, appWidgetManager, intArrayOf(appWidgetId))
    }

    companion object {
        private const val REQUEST_CODE_OPEN_APP = 7100
        private const val REQUEST_CODE_VOICE = 7101
        private const val REQUEST_CODE_ADD = 7102
        private const val REQUEST_CODE_ROW_BASE = 7110

        private val ROW_IDS = intArrayOf(
            R.id.widget_row_1,
            R.id.widget_row_2,
            R.id.widget_row_3
        )
        private val TITLE_IDS = intArrayOf(
            R.id.widget_item_title_1,
            R.id.widget_item_title_2,
            R.id.widget_item_title_3
        )
        private val META_IDS = intArrayOf(
            R.id.widget_item_meta_1,
            R.id.widget_item_meta_2,
            R.id.widget_item_meta_3
        )

        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
        private val DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a")

        fun requestUpdate(context: Context) {
            try {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val component = ComponentName(appContext, NudgeWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                updateWidgets(appContext, manager, ids)
            } catch (_: Exception) {
                // Never throw from widget refresh hooks.
            }
        }

        private fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            if (appWidgetIds.isEmpty()) return
            try {
                val views = buildRemoteViews(context)
                for (widgetId in appWidgetIds) {
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } catch (_: Exception) {
                // Ignore transient AppWidgetService / Direct Boot errors.
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val activeReminders = ReminderRepository.getInstance(context)
                .getAll()
                .filter { !it.isCompleted }
            val topReminders = activeReminders.take(3)

            val nowMillis = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val todayCount = activeReminders.count { reminder ->
                !Instant.ofEpochMilli(reminder.triggerAtMillis).atZone(zone).toLocalDate().isAfter(today)
            }

            val subtitle = when {
                activeReminders.isEmpty() -> context.getString(R.string.widget_subtitle_clear)
                todayCount > 0 -> "$todayCount today"
                activeReminders.size == 1 -> "1 upcoming"
                else -> "${activeReminders.size} upcoming"
            }

            val views = RemoteViews(context.packageName, R.layout.widget_nudge)
            views.setTextViewText(R.id.widget_subtitle, subtitle)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_APP,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header_text, openAppPending)
            views.setOnClickPendingIntent(R.id.widget_empty_text, openAppPending)

            val voiceIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_START_VOICE_CAPTURE, true)
            }
            val voicePending = PendingIntent.getActivity(
                context,
                REQUEST_CODE_VOICE,
                voiceIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_voice, voicePending)

            val addIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_FOCUS_QUICK_CAPTURE, true)
            }
            val addPending = PendingIntent.getActivity(
                context,
                REQUEST_CODE_ADD,
                addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_add, addPending)

            if (topReminders.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
                for (rowId in ROW_IDS) {
                    views.setViewVisibility(rowId, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_empty_text, View.GONE)
                for (index in ROW_IDS.indices) {
                    if (index < topReminders.size) {
                        val reminder = topReminders[index]
                        views.setViewVisibility(ROW_IDS[index], View.VISIBLE)
                        views.setTextViewText(TITLE_IDS[index], reminder.title)
                        views.setTextViewText(
                            META_IDS[index],
                            formatReminderMeta(reminder, nowMillis, zone)
                        )
                        val detailIntent = Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            putExtra(MainActivity.EXTRA_OPEN_BREAKDOWN_ID, reminder.id)
                        }
                        val detailPending = PendingIntent.getActivity(
                            context,
                            REQUEST_CODE_ROW_BASE + index,
                            detailIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        views.setOnClickPendingIntent(ROW_IDS[index], detailPending)
                    } else {
                        views.setViewVisibility(ROW_IDS[index], View.GONE)
                    }
                }
            }

            return views
        }

        private fun formatReminderMeta(
            reminder: Reminder,
            nowMillis: Long,
            zone: ZoneId
        ): String {
            val dt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(reminder.triggerAtMillis), zone)
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val timeText = dt.format(TIME_FORMATTER)
            val dateTimeLabel = when (dt.toLocalDate()) {
                today -> "Today · $timeText"
                today.plusDays(1) -> "Tomorrow · $timeText"
                today.minusDays(1) -> "Yesterday · $timeText"
                else -> dt.format(DATE_TIME_FORMATTER)
            }
            return buildString {
                append(dateTimeLabel)
                if (reminder.urgency == UrgencyLevel.URGENT) {
                    append(" · Urgent")
                }
                if (reminder.streakCount > 0) {
                    append(" · ${reminder.streakCount} in a row")
                }
            }
        }
    }
}
