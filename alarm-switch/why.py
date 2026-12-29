#!/usr/bin/env python3
"""Lives through 28 December 2026 with version 1.0 and then updates it, as the owner's phone will.

    why.py OLD THIS

Every way in which something other than a deliberate tap may have switched off the rest of that
morning is tried, and what the new version still finds out about it.
"""

import functools
import http.server
import importlib.util
import json
import pathlib
import re
import sys
import threading
import time

spec = importlib.util.spec_from_file_location("phone", pathlib.Path(__file__).with_name("phone-test.py"))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
shell = p.shell
TAPS = "am broadcast --include-stopped-packages -n app.alarmswitch/.TapReceiver -a app.alarmswitch."


def result(text):
    print(f"RESULT {text}", flush=True)


def attempt(name, work):
    print(f"\n== {name}", flush=True)
    try:
        work(name)
    except SystemExit:
        result(f"{name}: the attempt itself failed")
    except Exception as problem:
        result(f"{name}: {problem!r}")


def still_on(first):
    return "still on" if p.rings()[:1] == [first] else "OFF, and nobody tapped the switch"


def swipe(name, first, x, y, milliseconds):
    shell(TAPS + "SWITCH_ON")
    p.go_home()
    left, top, right, bottom = p.edges(p.until("the switch", lambda: p.on_the_widget("toggle")))
    # In 1.0 the switch itself had some empty space around it.
    knob = right - 90, (top + bottom) // 2
    p.touch(knob, hold=milliseconds, to=(knob[0] + x, max(5, knob[1] + y)))
    time.sleep(3)
    result(f"1.0, {name}: tomorrow is {still_on(first)}")


def the_morning(name, monday):
    shell(TAPS + "SWITCH_ON")
    p.wake_up(0, 6, 0)
    left, top, right, bottom = p.edges(p.find("Stop"))
    place = (left + right) // 2, int(top + (bottom - top) * 0.75)
    p.touch(place)
    time.sleep(1.5)
    p.touch(place, hold=1300)
    time.sleep(2)
    p.shot("why-second-touch")
    left = [ring for ring in p.rings() if monday < ring < monday + p.DAY / 2]
    result(f"1.0, {name}: {len(left)} of the 24 later alarms are left")


def update(name, folder, monday):
    newer = json.loads((folder / "latest.json").read_text())

    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *_):
            pass

    server = http.server.ThreadingHTTPServer(("", 8123), functools.partial(Quiet, directory=str(folder)))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    shell("appops set app.alarmswitch REQUEST_INSTALL_PACKAGES allow; input keyevent KEYCODE_HOME")
    p.travel(0, 19, 30)
    shell("cmd jobscheduler run -f app.alarmswitch 1")
    p.until("the new version", lambda: f"versionCode={newer['code']}" in shell("dumpsys package app.alarmswitch"), 90, 3)
    p.until("Tuesday's alarms", lambda: p.rings()[:1] == [monday + p.DAY])
    result(f"{name}: 1.0 updated itself to {newer['name']}, and Tuesday is still set")
    shell("cmd statusbar expand-notifications")
    time.sleep(3)
    p.shot("why-updated")
    shell("cmd statusbar collapse")
    p.read_the_record(
        "Rang\\. Version 1\\.0 remembered only the last one that rang\\.",
        "24 alarms switched off: 6:05 to 8:00 AM\\.",
        f"The app updated itself\\. This is version {re.escape(newer['name'])}\\.",
    )
    result(f"{name}: the new version knows what 1.0 did that morning")
    p.wake_up(1, 6, 0)
    p.tap("Stop")
    p.first_ring(monday + p.DAY + 300, "Tuesday rings")


def crash_twice(name, monday):
    """Android may stop waking an app that crashes twice within two minutes. Does it do that to an alarm?"""
    shell("settings put global hide_error_dialogs 1")
    p.wake_up(1, 6, 5)
    for time_ in ("once", "twice"):
        before = shell("pidof app.alarmswitch")
        started = time.time()
        shell("am crash app.alarmswitch")
        try:
            p.until("back", lambda: shell("pidof app.alarmswitch") not in ("", before) and p.sounding(), 60, 1)
            result(f"{name}: crashed {time_}, and rings again after {time.time() - started:.0f} s")
        except SystemExit:
            result(f"{name}: crashed {time_}, and does not ring again")
    shell("input keyevent KEYCODE_SLEEP")
    p.travel(1, 6, 9, 50)
    try:
        p.until("6:10", lambda: p.sounding() and p.now() >= monday + p.DAY + 600, 40)
        result(f"{name}: the next alarm rings")
    except SystemExit:
        result(f"{name}: the next alarm stays SILENT")
    print(shell("logcat -d | grep -iE 'crashed too many|bad process|Scheduling restart|Not allowed to ring|Unable to launch app app.alarmswitch|Background started FGS|ForegroundServiceStartNotAllowed' | tail -30"))


def main():
    old, this = map(pathlib.Path, sys.argv[1:3])
    p.prepare()
    monday = p.set_the_alarms(old / "alarm-switch.apk")
    p.add_the_widget()
    attempt("second touch where Stop was", lambda name: the_morning(name, monday))
    attempt("the update", lambda name: update(name, this, monday))
    attempt("two crashes", lambda name: crash_twice(name, monday))
    print(shell("logcat -d -b crash -t 60"))


if __name__ == "__main__":
    main()
