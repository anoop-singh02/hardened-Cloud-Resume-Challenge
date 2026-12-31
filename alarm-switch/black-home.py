#!/usr/bin/env python3
"""Only for now: why did the home screen stay black once, after Android had started it again?

black-home.py <with or without the widget> <how often Home is pressed> <"test" or "any" time between> <folder of the app>
"""

import importlib.util
import pathlib
import random
import sys
import time

spec = importlib.util.spec_from_file_location("phone_test", pathlib.Path(__file__).with_name("phone-test.py"))
t = importlib.util.module_from_spec(spec)
spec.loader.exec_module(t)

LAUNCHER = "com.android.launcher3"
HOME = "input keyevent KEYCODE_HOME"
MINUTES = 15


def black():
    """Whether everything between the status bar and the buttons is black."""
    raw = t.adb("exec-out", "screencap", raw=True)
    width, height = int.from_bytes(raw[0:4], "little"), int.from_bytes(raw[4:8], "little")
    head = len(raw) - width * height * 4
    for y in range(height // 12, height * 11 // 12, 40):
        for x in range(20, width - 20, 40):
            at = head + (y * width + x) * 4
            if max(raw[at:at + 3]) > 12:
                return False
    return True


def evidence(name):
    print(f"=== {name}, {t.shell('date +%T')}", flush=True)
    t.shot(name)
    pid = t.shell(f"pidof {LAUNCHER}")
    print("The home screen's process:", pid, "| on top:", t.on_top(), flush=True)
    t.shell(f"kill -3 {pid}")
    time.sleep(3)
    commands = {
        "What its threads do": r"f=$(ls -t /data/anr/* | head -1); grep -vE '^  (native:|\|)' $f | cut -c1-170 | grep -v '^$' | head -420",
        "Windows": "dumpsys window windows | grep -E -A28 'Window #.*(Launcher|app.alarmswitch|Splash|Wallpaper)' | grep -E 'Window #|mDrawState|mHasSurface|isVisible|isReadyForDisplay|mViewVisibility|mAttrs=|Surface:' | cut -c1-220 | head -60",
        "Activities": "dumpsys activity activities | grep -E 'Hist|mVisible|state=|reportedDrawn|allDrawn|transition' | cut -c1-200 | head -60",
        "Its log": f"logcat -d --pid={pid} | cut -c1-260 | tail -150",
        "Transitions": "logcat -d | grep -E ' (Transition\\w*|WindowManager\\w*|ActivityTaskManager|ActivityManager|ShellTransitions) *:|ANR in' | cut -c1-240 | tail -90",
    }
    for what, command in commands.items():
        print(f"--- {what}\n{t.shell(command)}", flush=True)


def turn_the_alarms(off, first):
    if t.rings()[:1] == [first + t.DAY] if off else t.rings()[:1] == [first]:
        return
    t.click_the_tile()
    t.until("the alarms to change", lambda: t.rings()[:1] == [first + t.DAY if off else first])


def main():
    widget, presses, pause, folder = sys.argv[1] == "with", int(sys.argv[2]), sys.argv[3], pathlib.Path(sys.argv[4])
    t.prepare()
    first = t.set_the_alarms(folder / "alarm-switch.apk")
    t.shell("cmd uimode night no")
    if widget:
        t.add_the_widget()
    t.add_the_tile()
    end = time.monotonic() + MINUTES * 60
    tries = stuck = 0
    longest = 0
    try:
        while time.monotonic() < end and stuck < 4:
            tries += 1
            if widget:
                t.go_home("Alarm switch")
                t.tap("Alarms for tomorrow")
                t.until("the switch to be off", lambda: t.rings()[:1] == [first + t.DAY])
                t.until("the widget to say so", lambda: t.find("Off tomorrow"))
            else:
                t.shell(HOME)
                t.until("the home screen", lambda: t.find("Phone"), 60)
                turn_the_alarms(True, first)
            t.shell(f"am start -W -n {t.APP}/.ui.MainActivity")
            time.sleep(2)
            turn_the_alarms(False, first)
            t.shell("logcat -c")
            t.shell(f"kill -9 $(pidof {LAUNCHER})")
            time.sleep(3)
            t.shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; {HOME}")
            between = 2
            if presses == 2:
                if pause == "test":
                    # As the test had it when the screen stayed black.
                    time.sleep(2)
                    t.find("Alarm switch")
                else:
                    between = random.uniform(0, 6)
                    time.sleep(between)
                t.shell(HOME)
            time.sleep(1)
            began = time.monotonic()
            dark = black()
            while dark and time.monotonic() - began < 25:
                time.sleep(1)
                dark = black()
            if not dark:
                longest = max(longest, time.monotonic() - began)
                continue
            stuck += 1
            print(f"Try {tries}: black for 25 seconds, {between:.1f} s between the presses", flush=True)
            evidence(f"{tries}-black")
            for what, how in (("a swipe", "input swipe 950 1500 150 1500 250"), ("Home again", HOME), ("opening the app and Home", f"am start -W -n {t.APP}/.ui.MainActivity; sleep 2; {HOME}"),
                              ("starting it again", f"kill -9 $(pidof {LAUNCHER})")):
                t.shell(how)
                time.sleep(6)
                dark = black()
                print(f"    after {what}: {'black' if dark else 'not black any more'}", flush=True)
                if not dark:
                    break
    finally:
        print(f"RESULT {sys.argv[1]} the widget, Home pressed {presses} time(s), pause {pause}: {tries} tries, {stuck} times black, "
              f"else there after at most {longest:.0f} s", flush=True)


if __name__ == "__main__":
    main()
