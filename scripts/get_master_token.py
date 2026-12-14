"""gkeepapi 用の Google マスタートークンを取得する（自分の PC で 1 回だけ実行）。

手順:
  1. PC のブラウザで https://accounts.google.com/EmbeddedSetup を開いてログインする
     （「同意する」を押したあと画面が止まっても OK）
  2. 開発者ツール > Application(アプリケーション) > Cookies で
     「oauth_token」の値（oauth2_4/ で始まる）をコピーする
  3. pip install gpsoauth を実行してから、このスクリプトを実行する:
       python scripts/get_master_token.py
  4. 表示された aas_et/ で始まる文字列を GitHub の Secret「KEEP_MASTER_TOKEN」に登録する

※ マスタートークンは Google アカウントのパスワード相当です。絶対に人に見せたり
   コミットしたりしないでください。
"""

import getpass
import secrets

import gpsoauth

email = input("Google アカウントのメールアドレス: ").strip()
oauth_token = getpass.getpass("oauth_token の値 (入力は表示されません): ").strip()
android_id = secrets.token_hex(8)

res = gpsoauth.exchange_token(email, oauth_token, android_id)
token = res.get("Token")
if not token:
    raise SystemExit(f"取得に失敗しました: {res}")
print("\nマスタートークン (Secret KEEP_MASTER_TOKEN に登録):\n")
print(token)
