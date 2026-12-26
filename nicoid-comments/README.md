# nicoid Re コメント一覧と標準PiP

nicoid Re 1.10.4 のカスタムPiP版を基にした、nicoid 6.49 用のMorpheパッチです。
バージョンは `1.10.4-local-pip.2` です。

## 導入

Morphe Managerのソース追加から、以下のメタデータURLを登録してください。

https://raw.githubusercontent.com/takanawamenntai/a/main/nicoid-comments.json

このソースの「nicoid Re」だけを選択し、nicoid 6.49の元APKへ適用します。
公式ソースや前のPiP版との同時適用は避け、選択パッチ数を1にします。

## コメント一覧の設定

設定の「コメント」内に「コメント一覧の表示」が追加されます。

- 「コメントを自動で折り返す」は初期ON。通常のコメントは初めから全文を表示します。
- 「繰り返しコメントを1行表示」は初期ON。同じ文字・語句の繰り返しを、単語登録なしで検出します。空白と改行を除き、先頭または末尾から90%以上が繰り返しになっている場合に省略します。
- 「繰り返しの判定回数」は初期3回。3、4、5、6、8、10回から選べます。
- 「1行表示にする正規表現」は1行につき1式。いずれかに部分一致したコメントを省略します。必要に応じて `^` と `$` で範囲を指定できます。初期状態は未登録です。

省略されたコメントはタップで全文表示になります。同じコメントをスクロールで再表示しても、表示中の一覧データが保持されている間は展開状態が保持されます。ダブルタップによる再生位置への移動も利用できます。

標準PiPは「アプリ切替時の動作」で選択できます。

## ソースと再ビルド

`src` が今回の実装、`tests` が判定の試験、`stubs` はコンパイル時だけ使う既存API宣言です。
`baseline` に前版の固定MPPを、`prior-pip` に前回のPiP追加ソースと再構築スクリプトを保存しています。
ベースの公開ソースは以下です。

https://github.com/chikuwadon/nicoid-re-patches/tree/50f445f0e945e870e0051dd3ab9476f24b4485b2

元の公開MPPは以下です。

https://github.com/chikuwadon/nicoid-re-patches/releases/tag/v1.10.4

Python 3、Java 21、API 31以上のandroid.jar、ECJ 3.40.0、D8 9.4.28、Smali/Baksmali 2.5.2とそのランタイム依存を用意し、次のコマンドで再ビルドできます。

```sh
python3 build.py baseline/nicoid-Re-1.10.4-local-pip.1.mpp nicoid-comments.mpp \
  --android-jar /path/to/android.jar \
  --java-home /path/to/jdk-21 \
  --ecj /path/to/ecj-3.40.0.jar \
  --r8 /path/to/r8-9.4.28.jar \
  --smali-classpath '/path/to/smali-jars/*'
```

ライセンスはGPLv3です。元の著作者はchikuwadonです。
