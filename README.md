# aftercast

優先度つきキューを持つAndroid用ポッドキャストプレイヤー。
ポッドキャストのエピソードを優先順位の高い順に再生し、
聞くエピソードがないときは端末内の音楽（MP3）を再生します。

以前の Google Podcasts のような、シンプルで見通しのよい画面を目指しています。

## 現在の状態

第2段階「購読と再生」です。RSSのURLで購読して保存し、
ホームと番組詳細に実データのエピソード一覧を表示します。
ストリーミング再生、10秒戻る／30秒進む、シーク、再生速度、
再生位置の保存と再開ができます。ライブラリはまだ仮データです。

- 画面デザインと仕様：`design/README.md`
- 開発予定：`PLAN.md`

## ビルド

外部ライブラリは使わず、Android標準機能だけで作ります。
開発環境の道具（JDK、Android SDK、Kotlinコンパイラ）は
`~/workspace/tools/` に置いたものを使います。

```sh
./build.sh
```

`aftercast-step2.apk` がプロジェクト直下に出力されます。
署名鍵 `aftercast.keystore` はプロジェクト直下に置きますが、Gitには入れません
（同じ鍵で上書きインストールするため）。

## ファイルの構成

- `app/src/main/java/com/balloonstat/aftercast/MainActivity.kt`：画面切り替えの本体
- `app/src/main/java/com/balloonstat/aftercast/model/`：番組・エピソードなどの型
- `app/src/main/java/com/balloonstat/aftercast/data/`：RSS取得・解析、SQLite保存、アートワークのキャッシュ
- `app/src/main/java/com/balloonstat/aftercast/player/`：ストリーミング再生（MediaPlayer）
- `app/src/main/java/com/balloonstat/aftercast/ui/`：各画面と共通部品
- `app/src/main/res/`：アイコン、テーマ、文字列
- `design/`：画面デザイン案（HTML試作）
