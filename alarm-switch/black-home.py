#!/usr/bin/env python3
"""Only for now: why did the home screen stay black once, after Android had started it again?

black-home.py <with or without the widget> <seconds before Home, or "any"> <folder of the app>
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
MINUTES = 22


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
    widget, pause, folder = sys.argv[1] == "with", sys.argv[2], pathlib.Path(sys.argv[3])
    t.prepare()
    first = t.set_the_alarms(folder / "alarm-switch.apk")
    t.shell("cmd uimode night no")
    if widget:
        t.add_the_widget()
    t.add_the_tile()
    sign = "Alarm switch" if widget else "Phone"
    end = time.monotonic() + MINUTES * 60
    tries = late = stuck = 0
    while time.monotonic() < end and stuck < 5:
        tries += 1
        t.shell(HOME)
        t.until(f"the {sign} on the home screen", lambda: t.find(sign), 60)
        if widget:
            t.tap("Alarms for tomorrow")
            t.until("the switch to be off", lambda: t.rings()[:1] == [first + t.DAY])
            t.until("the widget to say so", lambda: t.find("Off tomorrow"))
        else:
            turn_the_alarms(True, first)
        t.shell(f"am start -W -n {t.APP}/.ui.MainActivity")
        time.sleep(2)
        turn_the_alarms(False, first)
        t.shell("logcat -c")
        t.shell(f"kill -9 $(pidof {LAUNCHER})")
        wait = random.uniform(0.3, 5) if pause == "any" else float(pause)
        time.sleep(wait)
        t.shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; {HOME}")
        time.sleep(2)
        if t.find(sign) is not None:
            continue
        late += 1
        print(f"Try {tries}, Home after {wait:.1f} s: not there at the first look, {'black' if black() else 'not black'}", flush=True)
        if black():
            evidence(f"{tries}-black")
        time.sleep(8)
        if t.find(sign) is not None:
            print("    there ten seconds later", flush=True)
            continue
        stuck += 1
        evidence(f"{tries}-still")
        for what, how in (("Home again", HOME), ("a swipe", "input swipe 950 1500 150 1500 250"), ("starting it again", f"kill -9 $(pidof {LAUNCHER})")):
            t.shell(how)
            time.sleep(8)
            print(f"    after {what}: {'black' if black() else 'not black'}, {'there' if t.find(sign) is not None else 'not there'}", flush=True)
    print(f"RESULT {sys.argv[1]} the widget, Home after {pause} s: {tries} tries, {late} not there at the first look, {stuck} stuck", flush=True)


if __name__ == "__main__":
    main()
