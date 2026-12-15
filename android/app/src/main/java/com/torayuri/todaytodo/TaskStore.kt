package com.torayuri.todaytodo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** タスクを端末内 (SharedPreferences) に保存する。保存するとウィジェットも更新される。 */
object TaskStore {
    private const val PREFS = "tasks"
    private const val KEY = "tasks_json"

    fun load(context: Context): MutableList<Task> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableListOf()
        return try {
            val arr = JSONArray(json)
            MutableList(arr.length()) { fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, tasks: List<Task>) {
        val arr = JSONArray()
        TaskLogic.pruneDone(tasks).forEach { arr.put(toJson(it)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        TodoWidget.updateAll(context)
    }

    fun update(context: Context, block: (MutableList<Task>) -> Unit) {
        val tasks = load(context)
        block(tasks)
        save(context, tasks)
    }

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    private fun toJson(t: Task) = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("due", t.due?.toString() ?: JSONObject.NULL)
        put("dueTime", t.dueTime?.toString() ?: JSONObject.NULL)
        put("today", t.today?.toString() ?: JSONObject.NULL)
        put("done", t.done)
        put("doneAt", t.doneAt ?: JSONObject.NULL)
        put("createdAt", t.createdAt)
    }

    private fun fromJson(o: JSONObject) = Task(
        id = o.getString("id"),
        title = o.getString("title"),
        due = o.optDate("due"),
        dueTime = if (o.isNull("dueTime")) null else runCatching { LocalTime.parse(o.getString("dueTime")) }.getOrNull(),
        today = o.optDate("today"),
        done = o.optBoolean("done"),
        doneAt = if (o.isNull("doneAt")) null else o.optLong("doneAt"),
        createdAt = o.optLong("createdAt"),
    )

    private fun JSONObject.optDate(key: String): LocalDate? =
        if (isNull(key)) null else runCatching { LocalDate.parse(getString(key)) }.getOrNull()
}
