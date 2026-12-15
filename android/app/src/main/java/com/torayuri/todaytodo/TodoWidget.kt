package com.torayuri.todaytodo

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** ホーム画面ウィジェット: 今日の日付・今日やるタスク(チェックで完了)・今後のタスク(残り日数) */
class TodoWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAll(context)
        // アプリを開かなくても更新に気づけるよう、ウィジェット更新時にも確認する（6時間に1回まで）
        val pending = goAsync()
        UpdateChecker.check(context, UpdateChecker.WIDGET_INTERVAL_MS) { pending.finish() }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_DONE -> {
                val id = intent.getStringExtra(EXTRA_TASK_ID) ?: return
                TaskStore.update(context) { tasks ->
                    tasks.find { it.id == id }?.let {
                        it.done = true
                        it.doneAt = System.currentTimeMillis()
                    }
                }
            }
            ACTION_REFRESH,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> updateAll(context)
        }
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(refreshIntent(context))
    }

    companion object {
        const val ACTION_DONE = "com.torayuri.todaytodo.DONE"
        const val ACTION_REFRESH = "com.torayuri.todaytodo.REFRESH"
        const val EXTRA_TASK_ID = "task_id"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodoWidget::class.java))
            if (ids.isEmpty()) return
            val today = LocalDate.now()
            val tasks = TaskStore.load(context)
            val todayCount = TaskLogic.todayTasks(tasks, today).size
            val hasUpdate = UpdateChecker.available(context) != null
            val accent = ThemePrefs.accent(context)
            val themed = ThemePrefs.themed(context)

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget)
                views.setInt(R.id.widget_bg, "setColorFilter", themed.getColor(R.color.card))
                views.setInt(R.id.widget_bg, "setImageAlpha", ThemePrefs.widgetAlpha(context))
                views.setInt(R.id.widget_header_bg, "setColorFilter", accent.accent)
                for (v in intArrayOf(R.id.widget_date, R.id.widget_summary, R.id.widget_plus)) {
                    views.setTextColor(v, accent.onAccent)
                }
                views.setTextColor(R.id.widget_empty, themed.getColor(R.color.sub_text))
                views.setTextViewText(R.id.widget_date, TaskLogic.fmtDate(today))
                val summary = if (todayCount > 0) "今日やること ${todayCount}件" else "今日やることは未選択"
                views.setTextViewText(
                    R.id.widget_summary,
                    if (hasUpdate) "🔔 アプリ更新あり\n$summary" else summary,
                )

                val serviceIntent = Intent(context, TodoWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                @Suppress("DEPRECATION")
                views.setRemoteAdapter(R.id.widget_list, serviceIntent)
                views.setEmptyView(R.id.widget_list, R.id.widget_empty)

                // 一覧の行タップ（今日のタスク = 完了にする）
                val template = PendingIntent.getBroadcast(
                    context, 1,
                    Intent(context, TodoWidget::class.java).setAction(ACTION_DONE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                views.setPendingIntentTemplate(R.id.widget_list, template)

                // ヘッダー・空表示のタップでアプリを開く
                val open = PendingIntent.getActivity(
                    context, 2,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(R.id.widget_header, open)
                views.setOnClickPendingIntent(R.id.widget_empty, open)

                manager.updateAppWidget(id, views)
            }
            @Suppress("DEPRECATION")
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
            scheduleNext(context, tasks)
        }

        private fun refreshIntent(context: Context) = PendingIntent.getBroadcast(
            context, 3,
            Intent(context, TodoWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        /** 日付が変わったときや残り時間の表示が変わるときにウィジェットを更新する */
        private fun scheduleNext(context: Context, tasks: List<Task>) {
            val next = TaskLogic.nextRefresh(tasks, LocalDateTime.now())
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 1_000
            // RTC（端末を起こさない）: 画面がついたときに最新の表示になる
            context.getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.RTC, next, refreshIntent(context))
        }
    }
}
