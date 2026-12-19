# aftercast

優先度つきキューを持つAndroid用ポッドキャストプレイヤーです。
ポッドキャストのエピソードを優先順位の高い順に再生し、
聞くエピソードがないときは端末内の音楽（MP3・m4a）を再生します。

以前の Google Podcasts のような、シンプルで見通しのよい画面を目指しています。
個人用に作っているアプリで、公開配布はしていません。

## 主な機能

- **優先度つきキュー**：番組ごとに優先順位（最優先／通常／低め）を付けられます。
  待ちのエピソードは優先順位の高い順、同じ中ではキューに入れた順に再生し、
  最後まで聞いたら待ちの先頭へ自動で進みます。
  フィード更新で新しく見つかった新着は自動で待ちに入ります。
- **ライブラリ再生**：フォルダを選ぶと、その直下のMP3とm4aをファイル名順に表示します。
  ポッドキャストの待ちがなくなると、現在のファイルを最初から再生し、
  上から順にループ再生します。ライブラリ再生中に新着が来たら、
  今のファイルの終了後に切り替えます。
- **購読**：RSSのURLを入れて購読します。購読リンク
  `aftercast://subscribe?url=<URLエンコードしたRSSのURL>` や `feed://` リンク、
  他のアプリからのテキスト共有でも番組を開けます。
  番組名での検索とOPMLインポートはありません。
- **ダウンロード**：エピソードを手動でダウンロードでき、
  新着はWi-Fi接続時に自動でダウンロードされます（オン／オフできます）。
  ダウンロード済みのものは端末内のファイルから再生し、
  最後まで聞いて再生済みになるとファイルは自動で消えます。
- **バックグラウンド再生と車載操作**：画面を閉じても再生が続き、通知から操作できます。
  Bluetooth音声機器に接続したら自動で再生を始めます（現在のエピソードは
  その位置から、ライブラリは最初から）。切断したら一時停止して位置を記憶します。
  車のナビやハンドルからは、再生／一時停止、停止、次へ（30秒進む）、
  前へ（10秒戻る）を操作できます。
- **再生操作**：10秒戻る／30秒進む、シーク、再生速度（1.0×／1.25×／1.5×／2.0×）、
  スリープタイマー（15分／30分／45分／60分／エピソード終了時）があります。
  停止位置は再生待機中と現在のエピソードである間だけ保持します。
- **ホームの絞り込み**：タイトルをタップして「ホーム（全件）／新着／ダウンロード／キュー」に
  絞り込めます。下スワイプでフィードを更新でき、
  「再生済みを除く」で再生済みエピソードを一覧から除けます。
- **説明文の表示**：番組とエピソードの説明文は、段落や字下げ、リンクを保って表示します。

詳しい仕様は `design/README.md`、開発の経緯は `PLAN.md` にまとめています。

## 入手と更新

APKは固定名 `aftercast.apk` で渡し、ダウンロードフォルダに置いた後、
ホームのメニューの「アプリの更新」から更新します。
更新が終わったらAPKは削除されます。

## ビルド

外部ライブラリは使わず、Android標準機能だけで作ります。
開発環境の道具（JDK、Android SDK、Kotlinコンパイラ）は
`~/workspace/tools/` に置いたものを使います。

```sh
./build.sh
```

配布名を固定した `aftercast.apk` がプロジェクト直下に出力されます。
署名鍵 `aftercast.keystore` はプロジェクト直下に置きますが、Gitには入れません
（同じ鍵で上書きインストールするため）。

## ファイルの構成

- `app/src/main/java/com/balloonstat/aftercast/MainActivity.kt`：画面切り替えの本体
- `app/src/main/java/com/balloonstat/aftercast/model/`：番組・エピソードなどの型
- `app/src/main/java/com/balloonstat/aftercast/data/`：RSS取得・解析、SQLite保存、アートワークのキャッシュ
- `app/src/main/java/com/balloonstat/aftercast/player/`：エピソードとライブラリファイルの再生（MediaPlayer）
- `app/src/main/java/com/balloonstat/aftercast/playback/`：バックグラウンド再生のサービス、通知、メディアセッション、オーディオフォーカス、Bluetooth機器の接続監視と判定
- `app/src/main/java/com/balloonstat/aftercast/queue/`：優先度つきキューの順序と新規エピソードの扱いの判定
- `app/src/main/java/com/balloonstat/aftercast/library/`：ライブラリのフォルダ読み取りと、次に再生するものの判定
- `app/src/main/java/com/balloonstat/aftercast/link/`：購読リンクと共有文章の解釈
- `app/src/main/java/com/balloonstat/aftercast/home/`：ホームの絞り込みと下スワイプ更新の判定
- `app/src/main/java/com/balloonstat/aftercast/download/`：エピソードのダウンロード本体、保存場所、進み具合の通知と判定
- `app/src/main/java/com/balloonstat/aftercast/update/`：ダウンロードフォルダのAPKからのアプリ更新と判定
- `app/src/main/java/com/balloonstat/aftercast/ui/`：各画面と共通部品
- `app/src/main/res/`：アイコン、テーマ、文字列
- `design/`：画面デザインと仕様の記録

## ライセンス

[MITライセンス](LICENSE)です。
