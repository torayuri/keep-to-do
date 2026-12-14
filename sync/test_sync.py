"""Keep には接続せず、表示内容の組み立てと同期ロジックを確認するテスト。

実行: cd sync && python -m unittest -v
"""

import datetime as dt
import unittest

import keep_sync
import render

TODAY = dt.date(2026, 12, 14)  # 月曜日


def task(id_, title, due=None, today=None, done=False):
    return {"id": id_, "title": title, "due": due, "today": today, "done": done,
            "doneAt": None, "createdAt": "2026-12-01T00:00:00+00:00"}


class FakeItem:
    _n = 0

    def __init__(self, text, checked=False):
        FakeItem._n += 1
        self.id = f"item{FakeItem._n}"
        self.text, self.checked, self.deleted = text, checked, False

    def delete(self):
        self.deleted = True


class FakeNote:
    SORT_DELTA = 10000

    def __init__(self, title="", items=()):
        self.title = title
        self._items = list(items)

    @property
    def items(self):
        return [i for i in self._items if not i.deleted]

    def add(self, text, checked=False, sort=None):
        item = FakeItem(text, checked)
        self._items.append(item)
        return item


class RenderTest(unittest.TestCase):
    def test_remaining_labels(self):
        f = lambda d: render.remaining_label(dt.date.fromisoformat(d), TODAY)
        self.assertEqual(f("2026-12-20"), "あと6日")
        self.assertEqual(f("2026-12-15"), "明日まで")
        self.assertEqual(f("2026-12-14"), "🔥今日まで")
        self.assertEqual(f("2026-12-12"), "⚠️2日超過")

    def test_build_view(self):
        tasks = [
            task("a", "レポート提出", due="2026-12-20"),
            task("b", "買い物", today="2026-12-14"),
            task("c", "年賀状", due="2026-12-25", today="2026-12-14"),
            task("d", "掃除", today="2026-12-13"),  # 昨日選んだもの → 今後へ
            task("e", "完了済み", done=True),
        ]
        title, items = render.build_view(tasks, TODAY)
        self.assertEqual(title, "📅 2026/12/14(月) のTODO")
        self.assertEqual(items, [
            ("年賀状（〆12/25(金) あと11日）", "c"),
            ("買い物", "b"),
            (render.SEPARATOR_TEXT, None),
            ("レポート提出 ─ 〆12/20(日) あと6日", "a"),
            ("掃除 ─ 期限なし", "d"),
        ])

    def test_build_view_without_today(self):
        _, items = render.build_view([task("a", "A", due="2026-12-20")], TODAY)
        self.assertEqual(items[0], (render.NO_TODAY_TEXT, None))

    def test_prune_done(self):
        old = task("a", "old", done=True); old["doneAt"] = "2026-10-01T00:00:00Z"
        new = task("b", "new", done=True); new["doneAt"] = "2026-12-10T00:00:00Z"
        now = dt.datetime(2026, 12, 14, tzinfo=dt.timezone.utc)
        self.assertEqual([t["id"] for t in render.prune_done([old, new], now)], ["b"])


class SyncTest(unittest.TestCase):
    def test_collect_and_rewrite(self):
        note = FakeNote()
        tasks = [task("a", "A", today="2026-12-14"), task("b", "B", due="2026-12-20")]
        title, desired = render.build_view(tasks, TODAY)
        item_map = keep_sync.rewrite_note(note, title, desired)
        self.assertFalse(keep_sync.rewrite_needed(note, title, desired))

        # Keep 上で A をチェックし、「牛乳」を手入力した
        note.items[0].checked = True
        note.add("牛乳")
        done, added = keep_sync.collect_changes(note, item_map, is_new=False)
        self.assertEqual(done, {"a"})
        self.assertEqual(added, ["牛乳"])
        self.assertTrue(keep_sync.rewrite_needed(note, title, desired))

    def test_checked_separator_is_ignored(self):
        note = FakeNote()
        title, desired = render.build_view([task("b", "B", due="2026-12-20")], TODAY)
        item_map = keep_sync.rewrite_note(note, title, desired)
        for i in note.items:
            if i.text == render.SEPARATOR_TEXT:
                i.checked = True
        done, added = keep_sync.collect_changes(note, item_map, is_new=False)
        self.assertEqual((done, added), (set(), []))


if __name__ == "__main__":
    unittest.main()
