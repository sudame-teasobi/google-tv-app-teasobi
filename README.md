# google-tv-app-teasobi

Nebula Capsule 3(Google TV)で動かして遊ぶためのデモアプリです。Kotlin と Compose for TV で書いています。

開発の流れは「クラウドで開発 → push → Mac で pull してビルド → 実機にインストール」です。

## Mac でビルドして実機に入れる

必要なのは [mise](https://mise.jdx.dev/) だけです。JDK と Android SDK のバージョンはリポジトリで管理し、Android SDK は `.android-sdk/` に入ります。シェル全体の設定は変わりません。

初回だけ:

```sh
mise trust
mise install      # JDK
mise run setup    # Android SDK(android-sdk-license に同意したものとして進みます)
```

以降は、実機に adb でつないだ状態で次を実行します。

```sh
git pull
mise run deploy
```

- テストは `mise run test`、Lint は `mise run lint` です。
- ビルドだけなら `mise run build` です。APK は `app/build/outputs/apk/debug/app-debug.apk` にできます。
- 複数の機器がつながっているときは、`ANDROID_SERIAL=<IP>:<ポート> mise run deploy` のように入れ先を指定します。

## クラウドでビルドする

環境側で `dl.google.com` への通信を許可し、環境変数 `ANDROID_HOME` を設定して `scripts/setup-android-sdk.sh` を実行しておきます。あとは `./gradlew assembleDebug` でビルドできます。
