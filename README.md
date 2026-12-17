# aftercast

優先度つきキューを持つAndroid用ポッドキャストプレイヤー。
ポッドキャストのエピソードを優先順位の高い順に再生し、
聞くエピソードがないときは端末内の音楽（MP3）を再生します。

以前の Google Podcasts のような、シンプルで見通しのよい画面を目指しています。

## 現在の状態

第1段階「画面の骨組み」です。ホーム／購読／ライブラリの3タブ、
番組詳細、再生画面、ミニプレイヤーを仮データで表示します。
実際の再生・RSS取得・保存はまだ入っていません。

- 画面デザインと仕様：`design/README.md`
- 開発予定：`PLAN.md`

## ビルド

外部ライブラリは使わず、Android標準機能だけで作ります。
開発環境の道具（JDK、Android SDK、Kotlinコンパイラ）は
`~/workspace/tools/` に置いたものを使います。

```sh
./build.sh
```

`aftercast-step1.apk` がプロジェクト直下に出力されます。
署名鍵 `aftercast.keystore` はプロジェクト直下に置きますが、Gitには入れません
（同じ鍵で上書きインストールするため）。

## ファイルの構成

- `app/src/main/java/com/balloonstat/aftercast/MainActivity.kt`：画面切り替えの本体
- `app/src/main/java/com/balloonstat/aftercast/model/`：番組・エピソードなどの型
- `app/src/main/java/com/balloonstat/aftercast/data/`：仮データ
- `app/src/main/java/com/balloonstat/aftercast/ui/`：各画面と共通部品
- `app/src/main/res/`：アイコン、テーマ、文字列
- `design/`：画面デザイン案（HTML試作）
