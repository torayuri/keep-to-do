package com.torayuri.todaytodo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TaskLogicTest {
    private val today = LocalDate.of(2026, 12, 14) // 月曜日
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun remainingLabel() {
        assertEquals("あと6日", TaskLogic.remainingLabel(d("2026-12-20"), today))
        assertEquals("明日まで", TaskLogic.remainingLabel(d("2026-12-15"), today))
        assertEquals("今日まで", TaskLogic.remainingLabel(d("2026-12-14"), today))
        assertEquals("2日超過", TaskLogic.remainingLabel(d("2026-12-12"), today))
        assertEquals("あと18日", TaskLogic.remainingLabel(d("2027-01-01"), today))
    }

    @Test
    fun dueText() {
        assertEquals("〆12/20(日)・あと6日", TaskLogic.dueText(Task("a", "A", due = d("2026-12-20")), today))
        assertEquals("期限なし", TaskLogic.dueText(Task("a", "A"), today))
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
        )
        assertEquals(listOf("c", "b"), TaskLogic.todayTasks(tasks, today).map { it.id })
        assertEquals(listOf("a", "d"), TaskLogic.upcomingTasks(tasks, today).map { it.id })
        assertTrue(TaskLogic.isLeftover(tasks[3], today))
    }

    @Test
    fun urgency() {
        assertEquals(Urgency.OVER, TaskLogic.urgency(Task("a", "A", due = d("2026-12-13")), today))
        assertEquals(Urgency.TODAY, TaskLogic.urgency(Task("a", "A", due = today), today))
        assertEquals(Urgency.SOON, TaskLogic.urgency(Task("a", "A", due = d("2026-12-17")), today))
        assertEquals(Urgency.LEFT, TaskLogic.urgency(Task("a", "A", due = d("2026-12-18")), today))
    }

    @Test
    fun parseVersionCode() {
        assertEquals(12L, UpdateChecker.parseVersionCode("v1.0.12"))
        assertEquals(null, UpdateChecker.parseVersionCode("latest"))
    }

    @Test
    fun pruneDone() {
        val now = 100L * 24 * 60 * 60 * 1000
        val old = Task("a", "old", done = true, doneAt = now - 31L * 24 * 60 * 60 * 1000)
        val recent = Task("b", "new", done = true, doneAt = now - 1000)
        assertEquals(listOf("b"), TaskLogic.pruneDone(listOf(old, recent), now).map { it.id })
    }
}
