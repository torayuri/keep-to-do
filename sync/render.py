"""タスクデータから Keep メモに書き込む内容を組み立てる（Keep に依存しない純粋なロジック）。"""

from __future__ import annotations

import datetime as dt
import uuid

WEEKDAYS = "月火水木金土日"
SEPARATOR_TEXT = "━━━ 今後のタスク ━━━"
NO_TODAY_TEXT = "（今日やるタスクは未選択）"
MAX_UPCOMING = 30
DONE_RETENTION_DAYS = 30


def parse_date(value: str | None) -> dt.date | None:
    if not value:
        return None
    try:
        return dt.date.fromisoformat(value[:10])
    except ValueError:
        return None


def fmt_date(d: dt.date) -> str:
    return f"{d.month}/{d.day}({WEEKDAYS[d.weekday()]})"


def remaining_label(due: dt.date, today: dt.date) -> str:
    days = (due - today).days
    if days < 0:
        return f"⚠️{-days}日超過"
    if days == 0:
        return "🔥今日まで"
    if days == 1:
        return "明日まで"
    return f"あと{days}日"


def due_text(task: dict, today: dt.date) -> str:
    due = parse_date(task.get("due"))
    if due is None:
        return "期限なし"
    return f"〆{fmt_date(due)} {remaining_label(due, today)}"


def _due_sort_key(task: dict):
    due = parse_date(task.get("due"))
    return (due is None, due or dt.date.max, task.get("createdAt") or "")


def is_today_task(task: dict, today: dt.date) -> bool:
    return not task.get("done") and task.get("today") == today.isoformat()


def build_view(tasks: list[dict], today: dt.date) -> tuple[str, list[tuple[str, str | None]]]:
    """Keep メモのタイトルと、(表示テキスト, タスクID or None) のリストを返す。"""
    title = f"📅 {today.year}/{fmt_date(today)} のTODO"

    active = [t for t in tasks if not t.get("done")]
    today_tasks = sorted((t for t in active if is_today_task(t, today)), key=_due_sort_key)
    upcoming = sorted((t for t in active if not is_today_task(t, today)), key=_due_sort_key)

    items: list[tuple[str, str | None]] = []
    if today_tasks:
        for t in today_tasks:
            suffix = f"（{due_text(t, today)}）" if t.get("due") else ""
            items.append((f"{t['title']}{suffix}", t["id"]))
    else:
        items.append((NO_TODAY_TEXT, None))

    if upcoming:
        items.append((SEPARATOR_TEXT, None))
        for t in upcoming[:MAX_UPCOMING]:
            items.append((f"{t['title']} ─ {due_text(t, today)}", t["id"]))
        if len(upcoming) > MAX_UPCOMING:
            items.append((f"…ほか{len(upcoming) - MAX_UPCOMING}件", None))

    return title, items


def new_task(title: str, today: dt.date, *, for_today: bool = False) -> dict:
    now = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
    return {
        "id": uuid.uuid4().hex[:12],
        "title": title.strip(),
        "due": None,
        "today": today.isoformat() if for_today else None,
        "done": False,
        "doneAt": None,
        "createdAt": now,
    }


def mark_done(task: dict) -> None:
    task["done"] = True
    task["doneAt"] = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")


def prune_done(tasks: list[dict], now: dt.datetime | None = None) -> list[dict]:
    """完了から一定期間たったタスクを削除する（変数のサイズ上限対策）。"""
    now = now or dt.datetime.now(dt.timezone.utc)
    limit = now - dt.timedelta(days=DONE_RETENTION_DAYS)
    kept = []
    for t in tasks:
        if t.get("done") and t.get("doneAt"):
            try:
                if dt.datetime.fromisoformat(t["doneAt"]) < limit:
                    continue
            except ValueError:
                pass
        kept.append(t)
    return kept
