# Keep ToDo

スマホのホーム画面に置いた **Google Keep のメモウィジェット** に、毎朝その日の TODO を表示するためのアプリです。

- アプリで「何を・いつまでに」やるかを登録
- アプリで ☆ を押して「今日やるタスク」を選ぶ
- Keep のメモが自動で書き換わる（毎朝 5:00 と、アプリで変更したとき）

Keep メモはこんな表示になります（全部チェックボックス付き）：

```
📅 2026/12/14(月) のTODO
☐ 年賀状を書く（〆12/25(金) あと11日）     ← 今日やるタスク
☐ 買い物
☐ ━━━ 今後のタスク ━━━
☐ 請求書 ─ 〆12/12(土) ⚠️2日超過
☐ レポート提出 ─ 〆12/20(日) あと6日
☐ 掃除 ─ 期限なし
```

- Keep 上でチェックを入れると、次の同期（1時間ごと / アプリで変更したとき）でそのタスクが **完了** になりメモから消えます
- Keep 上で直接項目を追加すると、「今日やるタスク」としてアプリに取り込まれます
- 前日に選んだまま終わらなかったタスクは、翌朝「今後のタスク」に戻り、アプリでは「前回やり残し」と表示されます

## しくみ

```
 スマホのアプリ (GitHub Pages)
   │ タスクを保存 (GitHub API)
   ▼
 リポジトリの Actions 変数 KEEP_TODO_DATA   ← タスクデータ（公開リポジトリでも外からは見えません）
   │
   ▼
 GitHub Actions「Keep 同期」 (毎朝5時 + 1時間ごと + アプリから起動)
   │ gkeepapi
   ▼
 Google Keep のメモ  →  ホーム画面のウィジェット
```

| パス | 内容 |
| --- | --- |
| `app/` | タスク管理アプリ（HTML/JS だけの Web アプリ。ホーム画面に追加して使えます） |
| `sync/keep_sync.py` | Keep と同期するスクリプト（Actions から実行） |
| `sync/render.py` | メモに書く内容（日付・残り日数など）を作る処理 |
| `scripts/get_master_token.py` | Keep にログインするためのトークン取得用（初回だけ自分の PC で実行） |
| `.github/workflows/` | 同期・アプリ公開・テストのワークフロー |

> ⚠️ Google Keep には個人アカウント向けの公式 API がないため、非公式ライブラリ [gkeepapi](https://github.com/kiwiz/gkeepapi) を使っています。Google 側の仕様変更で動かなくなる可能性があります。

## セットアップ

### 1. main ブランチに入れる

スケジュール実行とアプリ公開は main ブランチのワークフローだけが動きます。このブランチを main にマージしてください。

### 2. Keep 用のマスタートークンを取得（自分の PC で 1 回だけ）

1. PC のブラウザで <https://accounts.google.com/EmbeddedSetup> を開き、Keep を使っている Google アカウントでログイン
2. 「同意する」を押したあと、開発者ツール（F12）→ Application → Cookies → `accounts.google.com` の **`oauth_token`** の値（`oauth2_4/...`）をコピー
3. ターミナルで実行：
   ```sh
   pip install gpsoauth
   python scripts/get_master_token.py
   ```
4. 表示された `aas_et/...` がマスタートークンです

> マスタートークンは Google アカウントのパスワードと同じくらい大事なものです。Secret 以外の場所に貼らないでください。

### 3. GitHub のトークンを作る

<https://github.com/settings/personal-access-tokens/new>（Fine-grained token）で作成：

- Repository access: **Only select repositories** → `keep-to-do`
- Repository permissions:
  - **Actions**: Read and write（Keep 同期の起動用）
  - **Variables**: Read and write（タスクデータの保存用）
- 有効期限は好みで（切れたら作り直して下の 2 か所を更新）

### 4. Secrets を登録

リポジトリの Settings → Secrets and variables → Actions → **New repository secret**：

| 名前 | 値 |
| --- | --- |
| `KEEP_EMAIL` | Google アカウントのメールアドレス |
| `KEEP_MASTER_TOKEN` | 手順 2 のマスタートークン |
| `GH_PAT` | 手順 3 の GitHub トークン |

### 5. アプリを公開

Settings → Pages → Build and deployment の Source を **GitHub Actions** にして、Actions タブから「アプリを GitHub Pages に公開」を実行。

`https://<ユーザー名>.github.io/keep-to-do/` でアプリが開けます。

### 6. スマホで使い始める

1. スマホの Chrome で上の URL を開く → メニューから **ホーム画面に追加**
2. 右上の ⚙️ で、リポジトリ（自動入力）と手順 3 のトークンを入力して保存
3. タスクを追加して「Keep に反映」を押す
4. 1 分ほどで Keep に「📅 ○○ のTODO」というメモができて固定表示されます
5. ホーム画面に **Keep のメモウィジェット** を置き、そのメモを選ぶ

## 補足

- 同期のタイミング: 毎朝 5:00（JST）に日付を更新し、7〜23 時は 1 時間ごとに Keep のチェックを取り込みます。GitHub のスケジュール実行は混雑時に数分〜十数分遅れることがあります。すぐ反映したいときはアプリの「Keep に反映」を押してください。
- 時刻を変えたいときは `.github/workflows/keep-sync.yml` の `cron`（UTC 表記。JST−9 時間）を編集します。
- 完了したタスクは 30 日たつと自動で削除されます。
- アプリで作ったメモを Keep で削除・アーカイブしても、次の同期で作り直されます。
- 同期が失敗する場合は Actions タブのログを確認してください。`BadAuthentication` などログインのエラーなら、手順 2 からトークンを取り直してください。

## テスト

```sh
cd sync && python -m unittest -v
```
