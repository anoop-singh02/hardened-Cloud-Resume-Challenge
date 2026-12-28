#!/usr/bin/env python3
"""Tries everything that could silence the rest of a morning after its first alarm was stopped.

It never stops at a problem. It says for each attempt how many of the morning's alarms are left.
"""

import importlib.util
import pathlib
import re
import sys
import time

spec = importlib.util.spec_from_file_location("phone", pathlib.Path(__file__).with_name("phone-test.py"))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
shell = p.shell
TAPS = "am broadcast --include-stopped-packages -n app.alarmswitch/.TapReceiver -a app.alarmswitch."


def result(name, day):
    """[day] is the moment of the morning's first alarm."""
    rest = [ring for ring in p.rings() if day < ring < day + p.DAY / 2]
    print(f"RESULT {name}: {len(rest)} of the 24 later alarms are left", flush=True)


def attempt(name, work):
    print(f"\n== {name}", flush=True)
    try:
        work(name)
    except SystemExit:
        print(f"RESULT {name}: the attempt itself failed", flush=True)
    except Exception as problem:
        print(f"RESULT {name}: {problem!r}", flush=True)


def ring(weekday, asleep=True):
    shell(TAPS + "STOP")
    shell(TAPS + "SWITCH_ON")
    if asleep:
        shell("input keyevent KEYCODE_SLEEP")
    else:
        shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME")
        time.sleep(3)
    first = p.travel(weekday, 5, 59, 45) + 15
    p.until("the first alarm", p.sounding, 60)
    if asleep:
        p.until("the alarm screen", lambda: "RingActivity" in p.on_top(), 30)
    time.sleep(3)
    return first


def spot(node, down=0.5):
    left, top, right, bottom = p.edges(node)
    return (left + right) // 2, int(top + (bottom - top) * down)


def real_five_minutes(name):
    day = ring(0)
    p.tap("Stop")
    time.sleep(1)
    shell("input keyevent KEYCODE_SLEEP")
    shell("dumpsys battery unplug; dumpsys deviceidle enable; dumpsys deviceidle force-idle")
    result(name, day)
    print("    dozing:", shell("dumpsys deviceidle get deep"), "| app:", shell("dumpsys activity processes | grep -E 'isFrozen|curProcState' | head -0; pidof app.alarmswitch"))
    while p.now() < day + 300:
        time.sleep(5)
    time.sleep(12)
    print("    five minutes later, on top:", p.on_top())
    print("    playing:", p.players(), "held back:", p.silenced(), "volume:", p.alarm_volume(), "| screen:", shell("dumpsys power | grep mWakefulness="))
    p.shot("why-1-five-minutes-later")
    print(shell("logcat -d | grep -iE 'alarmswitch' | grep -vE ' (AppOps|artd|adbd) *:' | tail -40"))
    shell("dumpsys battery reset; dumpsys deviceidle unforce")


def second_touch_on_the_alarm_screen(name):
    day = ring(1)
    x, y = spot(p.find("Stop"), 0.75)
    shell(f"input tap {x} {y}")
    time.sleep(1.5)
    p.shot("why-2-after-stop")
    shell(f"input swipe {x} {y} {x} {y} 1200")
    time.sleep(2)
    p.shot("why-2-second-touch")
    result(name, day)


def long_press_on_stop(name):
    day = ring(2)
    x, y = spot(p.find("Stop"), 0.75)
    shell(f"input swipe {x} {y} {x} {y} 2500")
    time.sleep(2)
    p.shot("why-3-long-stop")
    result(name, day)


def widget_button():
    return next((node for node in p.nodes() if node.get("resource-id", "").endswith("app.alarmswitch:id/stop")), None)


def second_tap_on_the_widget(name):
    day = ring(3, asleep=False)
    p.shot("why-4-ringing-on-the-home-screen")
    x, y = spot(p.until("Stop on the widget", widget_button))
    shell(f"input tap {x} {y}")
    time.sleep(1.5)
    shell(f"input tap {x} {y}")
    time.sleep(4)
    p.shot("why-4-tapped-twice")
    result(name, day)


def second_tap_on_the_tile(name):
    tile = "app.alarmswitch/.SwitchTile"
    shell(f"cmd statusbar add-tile {tile}")
    day = ring(4, asleep=False)
    shell("cmd statusbar expand-settings")
    time.sleep(4)
    shell(f"cmd statusbar click-tile {tile}")
    time.sleep(1.5)
    shell(f"cmd statusbar click-tile {tile}")
    time.sleep(4)
    result(name, day)
    shell("cmd statusbar collapse")


def to_the_widget():
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME")
    for _ in range(4):
        time.sleep(3)
        if p.find("Alarms for tomorrow") is not None:
            return
        shell("input swipe 950 1500 150 1500 250")
    p.fail("the widget on the home screen")


def home_screen_starts_again(name, how):
    """The widget was off when the home screen was last seen. Then the app switched everything on."""
    shell(TAPS + "STOP")
    shell(TAPS + "SWITCH_ON")
    evening = p.travel(6, 21, 0)
    first = evening + 9 * 3600
    to_the_widget()
    p.tap("Alarms for tomorrow")
    p.until("off", lambda: p.rings()[0] != first)
    time.sleep(3)
    shell("am start -W -n app.alarmswitch/.ui.MainActivity")
    time.sleep(3)
    shell(TAPS + "SWITCH_ON")
    p.until("on again", lambda: p.rings()[0] == first)
    how()
    time.sleep(5)
    print("    before going home:", len([ring for ring in p.rings() if ring < first + p.DAY / 2]), "alarms tomorrow")
    shell("input keyevent KEYCODE_HOME")
    time.sleep(12)
    p.shot("why-6-home-screen-started-again")
    print(f"RESULT {name}: tomorrow is {'still on' if p.rings()[:1] == [first] else 'OFF, and nobody touched it'}", flush=True)


def main():
    p.prepare()
    p.set_the_alarms(pathlib.Path(sys.argv[1]) / "alarm-switch.apk")
    p.tap("Add widget", scroll=True)
    p.tap("Add to home screen|Add automatically|Add")
    shell("input keyevent KEYCODE_HOME")
    p.until("the widget on the home screen", lambda: p.find("Alarms for tomorrow"))
    launcher = re.search(r"\{\S+ \S+ ([\w.]+)/", p.on_top()).group(1)
    print("home screen:", launcher, flush=True)

    part = sys.argv[2]
    if part == "time":
        attempt("real five minutes, phone asleep", real_five_minutes)
    if part == "touch":
        attempt("second touch where Stop was, alarm screen", second_touch_on_the_alarm_screen)
        attempt("long press on Stop", long_press_on_stop)
        attempt("second tap where Stop was, widget", second_tap_on_the_widget)
        attempt("second tap on the tile", second_tap_on_the_tile)
    if part == "home":
        attempt("home screen starts again, dark theme", lambda name: home_screen_starts_again(name, lambda: shell("cmd uimode night yes")))
        attempt("home screen starts again, light theme", lambda name: home_screen_starts_again(name, lambda: shell("cmd uimode night no")))
        attempt("home screen starts again, killed", lambda name: home_screen_starts_again(name, lambda: shell(f"kill -9 $(pidof {launcher})")))
        attempt("home screen starts again, larger text", lambda name: home_screen_starts_again(name, lambda: shell("settings put system font_scale 1.15")))
    print(shell("logcat -d -b crash -t 60"))


if __name__ == "__main__":
    main()
