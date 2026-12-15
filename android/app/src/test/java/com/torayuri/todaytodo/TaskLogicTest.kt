package com.torayuri.todaytodo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class TaskLogicTest {
    private val today = LocalDate.of(2026, 12, 14) // 月曜日
    private val now = today.atTime(10, 15, 30)
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalTime.parse(s)
    private fun task(due: String? = null, time: String? = null) =
        Task("x", "X", due = due?.let(::d), dueTime = time?.let(::t))

    @Test
    fun remainingLabelByDate() {
        assertEquals("あと6日", TaskLogic.remainingLabel(task("2026-12-20"), now))
        assertEquals("明日まで", TaskLogic.remainingLabel(task("2026-12-15"), now))
        assertEquals("今日まで", TaskLogic.remainingLabel(task("2026-12-14"), now))
        assertEquals("2日超過", TaskLogic.remainingLabel(task("2026-12-12"), now))
        assertEquals("あと18日", TaskLogic.remainingLabel(task("2027-01-01"), now))
    }

    @Test
    fun remainingLabelWithTime() {
        assertEquals("あと45分", TaskLogic.remainingLabel(task("2026-12-14", "11:00"), now))
        assertEquals("あと5時間", TaskLogic.remainingLabel(task("2026-12-14", "15:30"), now))
        assertEquals("あと23時間", TaskLogic.remainingLabel(task("2026-12-15", "09:30"), now))
        assertEquals("明日まで", TaskLogic.remainingLabel(task("2026-12-15", "10:30"), now))
        assertEquals("15分超過", TaskLogic.remainingLabel(task("2026-12-14", "10:00"), now))
        assertEquals("2時間超過", TaskLogic.remainingLabel(task("2026-12-14", "08:00"), now))
        assertEquals("今が期限", TaskLogic.remainingLabel(task("2026-12-14", "10:15"), now))
    }

    @Test
    fun dueText() {
        assertEquals("〆12/20(日)・あと6日", TaskLogic.dueText(task("2026-12-20"), now))
        assertEquals("〆12/14(月) 15:30・あと5時間", TaskLogic.dueText(task("2026-12-14", "15:30"), now))
        assertEquals("〆12/20(日) 9:05・あと6日", TaskLogic.dueText(task("2026-12-20", "09:05"), now))
        assertEquals("期限なし", TaskLogic.dueText(task(), now))
        assertEquals("2026年12月14日(月)", TaskLogic.fmtLongDate(today))
    }

    @Test
    fun todayAndUpcoming() {
        val tasks = listOf(
            Task("a", "レポート", due = d("2026-12-20"), createdAt = 1),
            Task("b", "買い物", today = today, createdAt = 2),
            Task("c", "年賀状", due = d("2026-12-25"), today = today, createdAt = 3),
            Task("d", "掃除", today = d("2026-12-13"), createdAt = 4),
            Task("e", "完了", today = today, done = true, createdAt = 5),
            Task("f", "会議資料", due = d("2026-12-20"), dueTime = t("09:00"), createdAt = 6),
        )
        assertEquals(listOf("c", "b"), TaskLogic.todayTasks(tasks, today).map { it.id })
        // 同じ日なら時刻つきが先（時刻なしはその日の終わり扱い）
        assertEquals(listOf("f", "a", "d"), TaskLogic.upcomingTasks(tasks, today).map { it.id })
        assertTrue(TaskLogic.isLeftover(tasks[3], today))
    }

    @Test
    fun urgency() {
        assertEquals(Urgency.OVER, TaskLogic.urgency(task("2026-12-13"), now))
        assertEquals(Urgency.OVER, TaskLogic.urgency(task("2026-12-14", "10:00"), now))
        assertEquals(Urgency.TODAY, TaskLogic.urgency(task("2026-12-14"), now))
        assertEquals(Urgency.TODAY, TaskLogic.urgency(task("2026-12-15", "08:00"), now))
        assertEquals(Urgency.SOON, TaskLogic.urgency(task("2026-12-17"), now))
        assertEquals(Urgency.LEFT, TaskLogic.urgency(task("2026-12-18"), now))
        assertEquals(Urgency.NONE, TaskLogic.urgency(task(), now))
    }

    @Test
    fun nextRefresh() {
        val midnight = d("2026-12-15").atStartOfDay()
        assertEquals(midnight, TaskLogic.nextRefresh(listOf(task("2026-12-20", "09:00")), now))
        // 残り1時間以内 → 次の分
        assertEquals(today.atTime(10, 16), TaskLogic.nextRefresh(listOf(task("2026-12-14", "11:00")), now))
        // 24時間以内 → 期限と同じ「分」(15:40 なら毎時40分)
        assertEquals(today.atTime(10, 40), TaskLogic.nextRefresh(listOf(task("2026-12-14", "15:40")), now))
        assertEquals(today.atTime(11, 10), TaskLogic.nextRefresh(listOf(task("2026-12-14", "18:10")), now))
        // 完了済みは無視
        val done = task("2026-12-14", "11:00").apply { this.done = true }
        assertEquals(midnight, TaskLogic.nextRefresh(listOf(done), now))
    }

    @Test
    fun parseVersionCode() {
        assertEquals(12L, UpdateChecker.parseVersionCode("v1.0.12"))
        assertEquals(null, UpdateChecker.parseVersionCode("latest"))
    }

    @Test
    fun pruneDone() {
        val n = 100L * 24 * 60 * 60 * 1000
        val old = Task("a", "old", done = true, doneAt = n - 31L * 24 * 60 * 60 * 1000)
        val recent = Task("b", "new", done = true, doneAt = n - 1000)
        assertEquals(listOf("b"), TaskLogic.pruneDone(listOf(old, recent), n).map { it.id })
    }
}
