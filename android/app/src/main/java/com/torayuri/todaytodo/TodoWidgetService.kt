package com.torayuri.todaytodo

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.time.LocalDate
import java.time.LocalDateTime

class TodoWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)
}

private sealed class Row {
    data class Header(val text: String) : Row()
    data class TodayTask(val task: Task) : Row()
    data class Upcoming(val task: Task) : Row()
    data class Note(val text: String) : Row()
}

private class Factory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var rows: List<Row> = emptyList()
    private var now: LocalDateTime = LocalDateTime.now()
    private val today: LocalDate get() = now.toLocalDate()
    /** ライト/ダーク設定を反映した色を取るための Context */
    private var themed: Context = context

    override fun onCreate() {}
    override fun onDestroy() {}

    override fun onDataSetChanged() {
        now = LocalDateTime.now()
        themed = ThemePrefs.themed(context)
        val tasks = TaskStore.load(context)
        val todays = TaskLogic.todayTasks(tasks, today)
        val upcoming = TaskLogic.upcomingTasks(tasks, today)
        rows = buildList {
            add(Row.Header("☑ 今日やること"))
            if (todays.isEmpty()) add(Row.Note("アプリの ☆ で今日やることを選べます"))
            todays.forEach { add(Row.TodayTask(it)) }
            if (upcoming.isNotEmpty()) {
                add(Row.Header("📋 今後のタスク"))
                upcoming.forEach { add(Row.Upcoming(it)) }
            }
        }
    }

    override fun getCount() = rows.size
    override fun getViewTypeCount() = 3
    override fun getItemId(position: Int) = position.toLong()
    override fun hasStableIds() = false
    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews {
        val pkg = context.packageName
        return when (val row = rows.getOrNull(position)) {
            is Row.Header -> RemoteViews(pkg, R.layout.widget_row_header).apply {
                setTextViewText(R.id.row_text, row.text)
                setTextColor(R.id.row_text, themed.getColor(R.color.text))
            }
            is Row.Note -> RemoteViews(pkg, R.layout.widget_row_header).apply {
                setTextViewText(R.id.row_text, row.text)
                setTextColor(R.id.row_text, themed.getColor(R.color.sub_text))
            }
            is Row.TodayTask -> taskRow(row.task, checkable = true)
            is Row.Upcoming -> taskRow(row.task, checkable = false)
            null -> RemoteViews(pkg, R.layout.widget_row_header)
        }
    }

    private fun taskRow(task: Task, checkable: Boolean): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_row_task).apply {
            setTextViewText(R.id.row_check, if (checkable) "☐" else "・")
            setTextColor(R.id.row_check, themed.getColor(R.color.text))
            setTextColor(R.id.row_title, themed.getColor(R.color.text))
            setTextViewText(R.id.row_title, task.title)
            setTextViewText(R.id.row_due, TaskLogic.dueText(task, now))
            setTextColor(R.id.row_due, themed.getColor(urgencyColor(TaskLogic.urgency(task, now))))
            // 行のビューは使い回されるので、今後のタスクにも「何もしない」タップを必ず設定する
            val fillIn = if (checkable) Intent().putExtra(TodoWidget.EXTRA_TASK_ID, task.id) else Intent()
            setOnClickFillInIntent(R.id.row_root, fillIn)
        }
}

fun urgencyColor(u: Urgency): Int = when (u) {
    Urgency.OVER -> R.color.urgent_over
    Urgency.TODAY -> R.color.urgent_today
    Urgency.SOON -> R.color.urgent_soon
    Urgency.LEFT -> R.color.urgent_left
    Urgency.NONE -> R.color.sub_text
}
