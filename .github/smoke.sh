#!/usr/bin/env bash
# Usage: smoke.sh <published.apk> <phone.apk> <new.apk> <debug.apk> <checks.apk>
# phone.apk is the build that is on the owner's phone: updating it must keep every record.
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
# Like see, but scrolls the screen up once when the text is below the fold.
see_below() {
  XY=$(find_xy "$1")
  [ -n "$XY" ] && return 0
  adb shell input swipe 540 1600 540 900 300; sleep 2
  see "$1"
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

launch() { adb shell am start -W -n "$PKG/.MainActivity"; sleep 6; alive "$1"; }
allow() { adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS; }

# 1. Over the last published release: the oldest databases still upgrade.
adb install "$1"; launch "published build"
adb install -r "$3"; launch "update of the published build"
see "Следующая по очереди"
adb uninstall "$PKG"

# 2. Over the build from the phone, with a workout recorded in it.
adb install "$2"; allow; launch "phone build"
tap "Pull Day"; tap "Начать тренировку"; tap "Записать подход"; shot phone-build; tap "Завершить"
adb install -r "$3"; adb logcat -c; launch "update of the phone build"
shot home; see "Следующая по очереди"; see "Leg Day"; see "1 тренировка из 3"; see_below "Push Day"

tap "Push Day"; tap "Начать тренировку"; shot session; see "Подключить пульс"; see "Засечь подход 1"
tap "Завершить"; see "Нет записанных подходов"; tap "Продолжить"
tap "Записать подход 1"; shot rest; resting "after a set"
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 2
shot home-rest; resting "after leaving"; alive "rest in background"
tap "Идёт тренировка"; shot back; resting "back in the workout"
# Beat the record of 29: 6, 6, 6 and then 12; the next exercise must open.
tap "Записать подход 2"; tap "Записать подход 3"
see "До рекорда ещё 12 повторов"
see "Больше повторов"
# shellcheck disable=SC2086
for _ in 1 2 3 4 5 6; do adb shell input tap $XY; sleep 1; done
tap "Записать подход 4"; shot next
see "дальше: Dips"; see "Записать подход 1"; see "рекорд"
tap "Завершить"; shot finish; see "было 29"; tap "Вернуться"
adb shell input keyevent BACK; sleep 2
tap "Бег"; shot runs; tap "Тело"; shot body; see "82 кг"; see "Google Health"
tap "Задать цель"; tap "Сохранить"; see "Набираю"
tap "Еда"; see "Записать еду"; shot food; tap "Селфи"; see "Снять селфи"; shot selfies; alive "tabs"
# The goal and the workout survive a restart.
adb shell am force-stop "$PKG"; launch "restart"; see "Идёт тренировка"; tap "Тело"; see "Набираю"
adb uninstall "$PKG"

# 3. Migrations and backup restore, on temporary databases.
adb install "$4"; adb install "$5"
adb shell am instrument -w "$PKG.test/$PKG.BackupChecks" | tee smoke/checks.txt
grep -q "PASS" smoke/checks.txt
echo "Smoke test passed"
