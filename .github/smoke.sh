#!/usr/bin/env bash
# Usage: smoke.sh <published.apk> <new.apk>
set -euo pipefail
PKG=com.z1makoff.sport
mkdir -p smoke

shot() { adb exec-out screencap -p > "smoke/$1.png"; }
alive() {
  if ! adb shell pidof "$PKG" > /dev/null; then
    echo "App is not running after: $1"
    adb logcat -d -b crash
    exit 1
  fi
}
# Finds the first element whose text or description contains $1 and prints its centre.
find_xy() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 0
  adb pull /sdcard/ui.xml smoke/ui.xml > /dev/null 2>&1 || return 0
  adb shell rm -f /sdcard/ui.xml
  python3 - "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
for n in ET.parse("smoke/ui.xml").iter("node"):
    if sys.argv[1] in n.get("text", "") or sys.argv[1] in n.get("content-desc", ""):
        a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
        print((a + c) // 2, (b + d) // 2)
        break
PY
}
# A running clock keeps the screen busy and uiautomator may give up, hence the retries.
see() {
  local i
  for i in 1 2 3 4 5; do
    XY=$(find_xy "$1")
    [ -n "$XY" ] && return 0
    sleep 1
  done
  echo "Not on screen: $1"; fail
}
tap() {
  see "$1"
  # shellcheck disable=SC2086
  adb shell input tap $XY
  sleep 3
}
# Reads the whole dump first: with pipefail, "grep -q" closing the pipe early would count as a failure.
resting() {
  local dump
  dump=$(adb shell dumpsys notification --noredact)
  if ! grep -q "Отдых · " <<< "$dump"; then
    echo "No rest countdown: $1"
    grep -E "$PKG|android.title" <<< "$dump" | head -20 || true
    fail
  fi
}
# Leaves a screenshot, and the texts on screen in the log.
fail() {
  shot missing
  find_xy "-" > /dev/null
  grep -oE '(text|content-desc)="[^"]+"' smoke/ui.xml || true
  adb logcat -d -b crash
  exit 1
}

adb install "$1"
adb shell am start -W -n "$PKG/.MainActivity"; sleep 6; alive "old build"
adb install -r "$2"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"; sleep 6; alive "update"
shot home; see "Следующая по очереди"; see "Push A"; see "из 3"

tap "Начать"; shot session
tap "Записать подход"; shot rest; resting "after a set"
adb shell input keyevent BACK; sleep 2
shot home-rest; resting "after leaving"; alive "rest in background"
tap "Идёт тренировка"; shot back; resting "back in the workout"
# Beat the record: three more sets, the last one with two extra reps; the next exercise must open.
tap "Записать подход 2"; tap "Записать подход 3"
see "До рекорда ещё 6 повторов"
tap "Больше повторов"; tap "Записать подход 4"; shot next
see "дальше: Брусья"; see "Записать подход 1"; see "рекорд"
tap "Завершить"; shot finish; see "было 29"; tap "Вернуться"
adb shell input keyevent BACK; sleep 2
tap "Бег"; shot runs; tap "Тело"; shot body
tap "Задать цель"; tap "Сохранить"; see "Набираю"
tap "Еда"; see "Записать еду"; shot food; tap "Селфи"; see "Снять селфи"; shot selfies; alive "tabs"
echo "Smoke test passed"
