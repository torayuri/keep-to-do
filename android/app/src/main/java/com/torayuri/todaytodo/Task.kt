package com.torayuri.todaytodo

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Task(
    val id: String,
    var title: String,
    var due: LocalDate? = null,
    /** 「今日やる」に選んだ日。今日の日付と一致するときだけ今日のタスクになる */
    var today: LocalDate? = null,
    var done: Boolean = false,
    var doneAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

enum class Urgency { NONE, LEFT, SOON, TODAY, OVER }

/** 日付まわりと並び順のロジック（Android に依存しないのでユニットテストできる） */
object TaskLogic {
    private const val WEEK = "月火水木金土日"
    private const val DONE_RETENTION_DAYS = 30L

    fun fmtDate(d: LocalDate): String = "${d.monthValue}/${d.dayOfMonth}(${WEEK[d.dayOfWeek.value - 1]})"

    fun fmtLongDate(d: LocalDate): String =
        "${d.year}年${d.monthValue}月${d.dayOfMonth}日(${WEEK[d.dayOfWeek.value - 1]})"

    fun daysLeft(due: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, due)

    fun remainingLabel(due: LocalDate, today: LocalDate): String {
        val n = daysLeft(due, today)
        return when {
            n < 0 -> "${-n}日超過"
            n == 0L -> "今日まで"
            n == 1L -> "明日まで"
            else -> "あと${n}日"
        }
    }

    fun dueText(task: Task, today: LocalDate): String {
        val due = task.due ?: return "期限なし"
        return "〆${fmtDate(due)}・${remainingLabel(due, today)}"
    }

    fun urgency(task: Task, today: LocalDate): Urgency {
        val due = task.due ?: return Urgency.NONE
        val n = daysLeft(due, today)
        return when {
            n < 0 -> Urgency.OVER
            n == 0L -> Urgency.TODAY
            n <= 3 -> Urgency.SOON
            else -> Urgency.LEFT
        }
    }

    private val byDue = compareBy<Task>({ it.due == null }, { it.due }, { it.createdAt })

    fun isToday(task: Task, today: LocalDate) = !task.done && task.today == today

    /** 前の日に「今日やる」に選んだまま終わっていないもの */
    fun isLeftover(task: Task, today: LocalDate) = !task.done && task.today != null && task.today!! < today

    fun todayTasks(tasks: List<Task>, today: LocalDate) = tasks.filter { isToday(it, today) }.sortedWith(byDue)

    fun upcomingTasks(tasks: List<Task>, today: LocalDate) =
        tasks.filter { !it.done && !isToday(it, today) }.sortedWith(byDue)

    fun activeTasks(tasks: List<Task>) = tasks.filter { !it.done }.sortedWith(byDue)

    fun doneTasks(tasks: List<Task>) = tasks.filter { it.done }.sortedByDescending { it.doneAt ?: 0 }

    fun pruneDone(tasks: List<Task>, now: Long = System.currentTimeMillis()): List<Task> {
        val limit = now - DONE_RETENTION_DAYS * 24 * 60 * 60 * 1000
        return tasks.filter { !(it.done && (it.doneAt ?: now) < limit) }
    }
}
