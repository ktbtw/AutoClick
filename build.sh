#!/bin/bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"

cd "$ROOT_DIR"

if [ ! -x ./gradlew ]; then
  chmod +x ./gradlew
fi

if [ "${1:-}" = "fast" ]; then
  ./gradlew --no-daemon assembleDebug
else
  ./gradlew --no-daemon clean lintDebug testDebugUnitTest assembleDebug
fi

APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
PACKAGE_NAME="com.xy.autoclick"
MAIN_ACTIVITY="com.xy.autoclick.MainActivity"

if [ -f "$APK_PATH" ]; then
  if adb get-state 1>/dev/null 2>&1; then
    adb install -r "$APK_PATH"
    adb shell am start -n "$PACKAGE_NAME/$MAIN_ACTIVITY"
  else
    echo "未检测到已连接设备，仅完成本地构建。"
  fi
else
  echo "APK 未生成，跳过安装与启动"
fi

