package com.torayuri.todaytodo

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class Task(
    val id: String,
    var title: String,
    var due: LocalDate? = null,
    /** 期限の時刻（分単位）。null なら日付だけの期限 */
    var dueTime: LocalTime? = null,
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

    fun fmtTime(t: LocalTime): String = "%d:%02d".format(t.hour, t.minute)

    fun fmtDue(date: LocalDate, time: LocalTime?): String =
        if (time == null) fmtDate(date) else "${fmtDate(date)} ${fmtTime(time)}"

    fun fmtLongDate(d: LocalDate): String =
        "${d.year}年${d.monthValue}月${d.dayOfMonth}日(${WEEK[d.dayOfWeek.value - 1]})"

    fun daysLeft(due: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, due)

    /** 時刻つきの期限（時刻なしなら null） */
    fun dueDateTime(task: Task): LocalDateTime? {
        val date = task.due ?: return null
        val time = task.dueTime ?: return null
        return date.atTime(time)
    }

    /** 期限までの残り時間（時刻つきの期限のみ）。マイナスなら超過 */
    fun minutesLeft(task: Task, now: LocalDateTime): Long? =
        dueDateTime(task)?.let { Duration.between(now.withSecond(0).withNano(0), it).toMinutes() }

    fun remainingLabel(task: Task, now: LocalDateTime): String {
        val due = task.due ?: return ""
        val today = now.toLocalDate()
        val minutes = minutesLeft(task, now)
        if (minutes != null && kotlin.math.abs(minutes) < 24 * 60) {
            val m = kotlin.math.abs(minutes)
            val amount = if (m < 60) "${m}分" else "${m / 60}時間"
            return if (minutes < 0) "${amount}超過" else if (minutes == 0L) "今が期限" else "あと$amount"
        }
        val n = daysLeft(due, today)
        return when {
            n < 0 -> "${-n}日超過"
            n == 0L -> "今日まで"
            n == 1L -> "明日まで"
            else -> "あと${n}日"
        }
    }

    fun dueText(task: Task, now: LocalDateTime): String {
        val due = task.due ?: return "期限なし"
        return "〆${fmtDue(due, task.dueTime)}・${remainingLabel(task, now)}"
    }

    fun urgency(task: Task, now: LocalDateTime): Urgency {
        val due = task.due ?: return Urgency.NONE
        val minutes = minutesLeft(task, now)
        val n = daysLeft(due, now.toLocalDate())
        return when {
            (minutes ?: 0) < 0 || n < 0 -> Urgency.OVER
            n == 0L || (minutes != null && minutes < 24 * 60) -> Urgency.TODAY
            n <= 3 -> Urgency.SOON
            else -> Urgency.LEFT
        }
    }

    /** 期限の早い順（時刻なしはその日の最後扱い、期限なしは最後） */
    private val byDue = compareBy<Task>(
        { it.due == null },
        { it.due?.atTime(it.dueTime ?: LocalTime.MAX) },
        { it.createdAt },
    )

    fun isToday(task: Task, today: LocalDate) = !task.done && task.today == today

    /** 前の日に「今日やる」に選んだまま終わっていないもの */
    fun isLeftover(task: Task, today: LocalDate) = !task.done && task.today != null && task.today!! < today

    fun todayTasks(tasks: List<Task>, today: LocalDate) = tasks.filter { isToday(it, today) }.sortedWith(byDue)

    fun upcomingTasks(tasks: List<Task>, today: LocalDate) =
        tasks.filter { !it.done && !isToday(it, today) }.sortedWith(byDue)

    fun activeTasks(tasks: List<Task>) = tasks.filter { !it.done }.sortedWith(byDue)

    fun doneTasks(tasks: List<Task>) = tasks.filter { it.done }.sortedByDescending { it.doneAt ?: 0 }

    /**
     * 表示（残り時間）が次に変わる時刻。ウィジェットをその時刻に更新する。
     * 残り1時間以内は毎分、24時間以内は「期限と同じ分」ごと、それ以外は日付が変わるとき。
     */
    fun nextRefresh(tasks: List<Task>, now: LocalDateTime): LocalDateTime {
        var next = now.toLocalDate().plusDays(1).atStartOfDay()
        val nextMinute = now.withSecond(0).withNano(0).plusMinutes(1)
        for (task in tasks) {
            if (task.done) continue
            val dueAt = dueDateTime(task) ?: continue
            val minutes = minutesLeft(task, now) ?: continue
            val candidate = when {
                kotlin.math.abs(minutes) <= 60 -> nextMinute
                kotlin.math.abs(minutes) < 24 * 60 -> {
                    var t = now.withMinute(dueAt.minute).withSecond(0).withNano(0)
                    if (!t.isAfter(now)) t = t.plusHours(1)
                    t
                }
                else -> continue
            }
            if (candidate.isBefore(next)) next = candidate
        }
        return next
    }

    fun pruneDone(tasks: List<Task>, now: Long = System.currentTimeMillis()): List<Task> {
        val limit = now - DONE_RETENTION_DAYS * 24 * 60 * 60 * 1000
        return tasks.filter { !(it.done && (it.doneAt ?: now) < limit) }
    }
}
