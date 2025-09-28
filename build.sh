#!/bin/bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"

cd "$ROOT_DIR"

if [ ! -x ./gradlew ]; then
  chmod +x ./gradlew
fi

MODE="${1:-debug}"
if [[ "$MODE" == "-h" || "$MODE" == "--help" ]]; then
  echo "用法: ./build.sh [debug|release|bundle|fast]"
  echo "  debug  : 清理 + Lint + 单测 + assembleDebug (默认)"
  echo "  release: 清理 + assembleRelease"
  echo "  bundle : 清理 + bundleRelease 生成 AAB"
  echo "  fast   : 快速 assembleRelease，跳过 clean/lint/test"
  exit 0
fi

case "$MODE" in
  fast)
    # 使用 release 签名进行快速构建（跳过 clean/lint/test）
    ./gradlew assembleRelease
    APK_PATH="app/build/outputs/apk/release/app-release.apk"
    ;;
  release)
    ./gradlew clean assembleRelease
    APK_PATH="app/build/outputs/apk/release/app-release.apk"
    ;;
  bundle)
    ./gradlew clean bundleRelease
    APK_PATH="app/build/outputs/bundle/release/app-release.aab"
    ;;
  *)
    ./gradlew clean lintDebug testDebugUnitTest assembleDebug
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
    ;;
esac

PACKAGE_NAME="com.xy.autoclick"
MAIN_ACTIVITY="com.xy.autoclick.MainActivity"

if [ -f "$APK_PATH" ]; then
  if [ "$MODE" = "bundle" ]; then
    echo "已生成 AAB: $APK_PATH"
  else
    if adb get-state 1>/dev/null 2>&1; then
      adb install -r "$APK_PATH"
      adb shell am start -n "$PACKAGE_NAME/$MAIN_ACTIVITY"
    else
      echo "未检测到已连接设备，仅完成本地构建。"
    fi
  fi
else
  echo "构建产物未生成: $APK_PATH"
fi

