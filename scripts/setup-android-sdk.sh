#!/bin/bash
# ビルドに必要な Android SDK を ANDROID_HOME に用意する。何度実行してもよい。
# Mac では `mise run setup`、クラウド環境ではセットアップスクリプトから呼ばれる。
set -euo pipefail
: "${ANDROID_HOME:?ANDROID_HOME を設定してください}"
export ANDROID_HOME

TOOLS_VERSION=17093898
case "$(uname -s)-$(uname -m)" in
  Darwin-arm64) os=mac_arm64 sha1=5b48dd166df0f8c1fd468a2420f1b763df069a9c ;;
  Darwin-x86_64) os=mac_x86_64 sha1=cb496b3939f2e07eb999cf766d5201641c485d2f ;;
  Linux-x86_64) os=linux sha1=004febf4fc1c08a429c3a8bb9811ce5b48c69652 ;;
  *) echo "未対応の環境です: $(uname -sm)" >&2; exit 1 ;;
esac

sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$sdkmanager" ]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  curl -fsSL --retry 3 -o "$tmp/tools.zip" \
    "https://dl.google.com/android/repository/commandlinetools-${os}-${TOOLS_VERSION}_latest.zip"
  echo "$sha1  $tmp/tools.zip" | shasum -a 1 -c -
  unzip -q "$tmp/tools.zip" -d "$tmp"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi

# 入れるパッケージに必要なライセンスにだけ同意する(--licenses だと全部に同意してしまう)。
# yes は sdkmanager が先に終わると SIGPIPE で落ちるので、pipefail の対象から外す
(yes || true) | "$sdkmanager" --install \
  "platform-tools" "platforms;android-37.2" "build-tools;36.0.0" >/dev/null
echo "Android SDK の準備ができました: $ANDROID_HOME"
