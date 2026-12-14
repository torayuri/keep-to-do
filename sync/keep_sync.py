"""GitHub Actions から実行され、タスクデータと Google Keep メモを同期する。

1. リポジトリ変数 KEEP_TODO_DATA からタスクデータを読み込む
2. Keep メモでチェックされた項目を「完了」にする
3. Keep メモで直接追加された項目を「今日やるタスク」として取り込む
4. 今日の日付・今日やるタスク・今後のタスク(残り日数つき)でメモを書き直す
5. 結果をリポジトリ変数に書き戻す

必要な環境変数:
  KEEP_EMAIL         Google アカウントのメールアドレス
  KEEP_MASTER_TOKEN  gkeepapi 用マスタートークン (scripts/get_master_token.py で取得)
  GH_PAT             リポジトリ変数を読み書きできる GitHub トークン
  GITHUB_REPOSITORY  owner/repo (Actions では自動で設定される)
  TZ                 タイムゾーン (例: Asia/Tokyo)
"""

from __future__ import annotations

import datetime as dt
import json
import os
import sys
import urllib.error
import urllib.request

import render

VARIABLE_NAME = "KEEP_TODO_DATA"
API = "https://api.github.com"


# ---------------------------------------------------------------- GitHub 変数
class GitHubStore:
    def __init__(self, repo: str, token: str):
        self.repo = repo
        self.token = token

    def _request(self, method: str, path: str, body: dict | None = None):
        req = urllib.request.Request(
            f"{API}/repos/{self.repo}{path}",
            method=method,
            data=json.dumps(body).encode() if body is not None else None,
            headers={
                "Authorization": f"Bearer {self.token}",
                "Accept": "application/vnd.github+json",
                "X-GitHub-Api-Version": "2022-11-28",
                "Content-Type": "application/json",
            },
        )
        with urllib.request.urlopen(req) as res:
            raw = res.read()
            return json.loads(raw) if raw else None

    def load(self) -> tuple[dict, bool]:
        try:
            data = self._request("GET", f"/actions/variables/{VARIABLE_NAME}")
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return empty_state(), False
            raise
        return normalize(json.loads(data["value"])), True

    def save(self, state: dict, exists: bool) -> None:
        state["updatedAt"] = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
        value = json.dumps(state, ensure_ascii=False, separators=(",", ":"))
        body = {"name": VARIABLE_NAME, "value": value}
        if exists:
            self._request("PATCH", f"/actions/variables/{VARIABLE_NAME}", body)
        else:
            self._request("POST", "/actions/variables", body)


def empty_state() -> dict:
    return {"version": 1, "tasks": [], "keep": {"noteId": None, "itemMap": {}}}


def normalize(state: dict) -> dict:
    base = empty_state()
    base.update(state or {})
    base.setdefault("tasks", [])
    keep = base.get("keep") or {}
    keep.setdefault("noteId", None)
    keep.setdefault("itemMap", {})
    base["keep"] = keep
    return base


# ---------------------------------------------------------------- Keep
def get_or_create_note(keep, state: dict):
    import gkeepapi

    note_id = state["keep"].get("noteId")
    note = keep.get(note_id) if note_id else None
    if note is not None and not note.trashed and not note.deleted and isinstance(note, gkeepapi.node.List):
        if note.archived:
            note.archived = False
        return note, False
    note = keep.createList("📅 TODO", [])
    note.pinned = True
    state["keep"]["noteId"] = note.id
    state["keep"]["itemMap"] = {}
    return note, True


def collect_changes(note, item_map: dict, is_new: bool):
    """Keep 側の変更（チェック済み・手入力された項目）を取り出す。"""
    done_ids: set[str] = set()
    added_texts: list[str] = []
    if is_new:
        return done_ids, added_texts
    for item in note.items:
        if item.id in item_map:
            task_id = item_map[item.id]
            if item.checked and task_id:
                done_ids.add(task_id)
        elif not item.checked and item.text.strip():
            # アプリが作っていない項目 = Keep 上で直接追加されたもの
            added_texts.append(item.text.strip())
    return done_ids, added_texts


def rewrite_needed(note, title: str, desired: list[tuple[str, str | None]]) -> bool:
    current = [(i.text, i.checked) for i in note.items]
    wanted = [(text, False) for text, _ in desired]
    return note.title != title or current != wanted


def rewrite_note(note, title: str, desired: list[tuple[str, str | None]]) -> dict:
    note.title = title
    for item in list(note.items):
        item.delete()
    item_map = {}
    sort = 9_000_000_000
    for text, task_id in desired:
        item = note.add(text, False, sort)
        item_map[item.id] = task_id
        sort -= note.SORT_DELTA
    return item_map


# ---------------------------------------------------------------- main
def main() -> int:
    import gkeepapi

    email = os.environ["KEEP_EMAIL"]
    master_token = os.environ["KEEP_MASTER_TOKEN"]
    store = GitHubStore(os.environ["GITHUB_REPOSITORY"], os.environ["GH_PAT"])
    today = dt.date.today()  # TZ 環境変数に従う

    state, exists = store.load()
    original_ids = {t["id"] for t in state["tasks"]}

    keep = gkeepapi.Keep()
    keep.authenticate(email, master_token, device_id=os.environ.get("KEEP_DEVICE_ID") or None)

    note, is_new = get_or_create_note(keep, state)
    done_ids, added_texts = collect_changes(note, state["keep"]["itemMap"], is_new)

    # Keep 側の変更をタスクに反映
    for task in state["tasks"]:
        if task["id"] in done_ids and not task.get("done"):
            render.mark_done(task)
            print(f"完了: {task['title']}")
    for text in added_texts:
        state["tasks"].append(render.new_task(text, today, for_today=True))
        print(f"Keep から追加: {text}")
    state["tasks"] = render.prune_done(state["tasks"])

    title, desired = render.build_view(state["tasks"], today)
    if is_new or done_ids or added_texts or rewrite_needed(note, title, desired):
        state["keep"]["itemMap"] = rewrite_note(note, title, desired)
        print("Keep メモを更新しました")
    else:
        print("Keep メモは最新です")
    keep.sync()

    # 実行中にアプリから変更されていても上書きしないよう、最新データに差分だけ反映して保存
    latest, latest_exists = store.load()
    if latest.get("updatedAt") != state.get("updatedAt"):
        print("実行中にデータが更新されたためマージします")
        by_id = {t["id"]: t for t in latest["tasks"]}
        for task in state["tasks"]:
            cur = by_id.get(task["id"])
            if cur is None:
                if task["id"] not in original_ids:
                    latest["tasks"].append(task)  # Keep から取り込んだもの（アプリで削除されたものは戻さない）
            elif task.get("done") and not cur.get("done"):
                cur["done"], cur["doneAt"] = True, task["doneAt"]
        latest["keep"] = state["keep"]
        state = latest
        exists = latest_exists
    store.save(state, exists)
    return 0


if __name__ == "__main__":
    sys.exit(main())
