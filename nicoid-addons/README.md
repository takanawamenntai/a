# nicoid Re 追加専用パッチ

公式の nicoid Re と組み合わせる、nicoid 6.49 用の追加パッチです。追加版のバージョンは `2.6.4-addons.1` です。
検証対象は公式 2.6.4、Morphe Patcher 2.9.1 です。

登録URLは次のとおりです。

https://raw.githubusercontent.com/takanawamenntai/a/main/nicoid-comments.json

## 適用する項目

公式ソースの「nicoid Re」と、この追加ソースの必要な項目を選択します。
両方の追加機能を使うと選択数は3です。

| ソース | パッチ項目 |
| --- | --- |
| 公式 nicoid Re Patches | nicoid Re |
| nicoid Re Add-on Patches | コメント一覧の折り返し・繰り返し省略 |
| nicoid Re Add-on Patches | Android標準PiPの自動開始 |

元のnicoid 6.49 APKに適用してください。前版の一体型カスタムソースは無効にします。

## コメント一覧

「設定 → コメント → コメント一覧の表示」で変更します。

- 自動折り返しは初期ONで、通常のコメントを全文表示します。
- 繰り返しの省略は初期ON。同じ文字・語句の繰り返しを、単語登録なしで判定します。空白と改行を除き、先頭または末尾から90%以上が繰り返しなら1行表示にします。
- 判定回数は初期3回。3、4、5、6、8、10回から選べます。
- 正規表現は1行につき1式。いずれかに部分一致すると1行表示になります。`^` と `$` も利用できます。
- 省略した行をタップすると全文が開き、現在の一覧データが残る間はスクロール後も展開状態を保持します。

## 標準PiP

「アプリ切替時の動作」で「Android標準のピクチャー イン ピクチャー」を選択します。
再生中にホームへ戻ると標準PiPへ移行します。AndroidのPiP許可が必要です。

## ビルド

`src` にアプリ側の追加コード、`patches` にMorphe側の追加処理、`tests` に表示判定の試験を保存しています。
既存UiDialogsのコンパイル時宣言は `stubs` にあり、実装は公式パッチのものを使います。

Python 3、Java 21、Android API 31以上のandroid.jar、ECJ 3.40.0、Kotlin compiler 2.4.21、D8 9.4.28、Morphe Desktop 2.8.0（Patcher 2.9.1）を使用します。

```sh
python3 build.py nicoid-addons.mpp \
  --android-jar /path/to/android.jar \
  --java-home /path/to/jdk-21 \
  --ecj /path/to/ecj-3.40.0.jar \
  --r8 /path/to/r8-9.4.28.jar \
  --compiler-classpath '/path/to/kotlin-compiler-jars/*' \
  --patcher-jar /path/to/morphe-desktop-2.8.0-all.jar
```

公式ソースは https://github.com/chikuwadon/nicoid-re-patches です。
ライセンスはGPLv3です。
