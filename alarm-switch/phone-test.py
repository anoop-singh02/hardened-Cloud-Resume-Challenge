#!/usr/bin/env python3
"""Uses the app on a real Android the way its owner does.

It sets the alarms, flips the switch on the home screen, restarts the locked phone, lets the
six o'clock alarm ring over the lock screen, sleeps through the next one, lets the app update
itself and wakes up to the new version the morning after.

    phone-test.py THIS NEXT

THIS and NEXT are folders made by "gradlew :app:publication -Pupdates=http://10.0.2.2:8123/", the
second from a higher version. One emulator has to be running. Screenshots go to phone-test/.
"""

import collections
import functools
import http.server
import json
import os
import pathlib
import re
import struct
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ElementTree

APP = "app.alarmswitch"
PIN = "1234"
# What covers most of the widget while the alarms are on, and while they are off.
LIT, DARK = "a2f0d9", "11252a"
DAY = 24 * 60 * 60
SHOTS = pathlib.Path("phone-test")
# How much longer than usual to wait. An emulator without hardware support needs about 10.
PATIENCE = float(os.environ.get("PATIENCE", 1))


def adb(*args, wait=60, raw=False):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=wait * PATIENCE)
    return result.stdout if raw else result.stdout.decode(errors="replace") + result.stderr.decode(errors="replace")


def shell(command, wait=60):
    return adb("shell", command, wait=wait).strip()


def until(what, check, seconds=30, pause=1.0):
    """Waits for [check] to return something other than None or False, and returns that."""
    end = time.monotonic() + seconds * PATIENCE
    while True:
        try:
            found = check()
        except (subprocess.TimeoutExpired, ElementTree.ParseError):
            found = None
        if found is not None and found is not False:
            return found
        if time.monotonic() > end:
            fail(what)
        time.sleep(pause)


def make_sure(what, true):
    if not true:
        fail(what)


def fail(what):
    """Says what went wrong, and everything that helps to find out why."""
    print(f"FAILED: {what}")
    clues = [
        lambda: shot("failed"),
        lambda: print("On top:", on_top()),
        lambda: print("Set to ring:", rings(), "and the phone's time is", now()),
        lambda: print("Alarm volume:", alarm_volume()),
        lambda: print(shell("logcat -d -b crash -t 60")),
        lambda: print("Playing:", *players(), sep="\n    "),
        lambda: print(shell("logcat -d | grep -iE 'alarmswitch|PackageInstaller' | grep -vE ' (AppOps|artd|adbd) *:' | tail -120")),
    ]
    for clue in clues:
        try:
            clue()
        except Exception as problem:
            print(repr(problem))
    raise SystemExit(1)


def say(text):
    print(f"ok  {text}", flush=True)


def shot(name):
    """Keeps a picture of the screen, and puts the words on it in the log."""
    SHOTS.mkdir(exist_ok=True)
    (SHOTS / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", raw=True))
    print(f"    {name}:", " | ".join(words(node) for node in nodes() if words(node)), flush=True)


# The screen


def nodes():
    text = shell("uiautomator dump /data/local/tmp/screen.xml >/dev/null 2>&1; cat /data/local/tmp/screen.xml; rm -f /data/local/tmp/screen.xml")
    return list(ElementTree.fromstring(text[text.index("<"):]).iter("node")) if "<node" in text else []


def words(node):
    return node.get("text") or node.get("content-desc") or ""


def find(pattern):
    return next((node for node in nodes() if re.fullmatch(pattern, words(node))), None)


def tap(pattern, scroll=False, hold=0):
    """Taps what says [pattern], or keeps a finger on it for [hold] milliseconds."""
    def look():
        node = find(pattern)
        if node is None and scroll:
            shell("input swipe 200 900 200 500 400")
        return node

    left, top, right, bottom = edges(until(f"'{pattern}' on the screen", look))
    x, y = (left + right) // 2, (top + bottom) // 2
    shell(f"input swipe {x} {y} {x} {y} {hold}" if hold else f"input tap {x} {y}")


def edges(node):
    return map(int, re.findall(r"\d+", node.get("bounds")))


def colours(node):
    """What [node] is painted in, as RRGGBB, with whatever covers most of it first."""
    picture = adb("exec-out", "screencap", raw=True)
    width, height = struct.unpack_from("<II", picture)
    pixels = picture[-4 * width * height:]
    left, top, right, bottom = edges(node)
    spots = (4 * (y * width + x) for y in range(top, bottom, 3) for x in range(left, right, 3))
    return [colour for colour, _ in collections.Counter(pixels[at:at + 3].hex() for at in spots).most_common(6)]


def painted(node, colour):
    seen = colours(node)
    print("    its colours:", *seen, flush=True)
    return max(abs(a - b) for a, b in zip(bytes.fromhex(seen[0]), bytes.fromhex(colour))) < 6


def on_top():
    return shell("dumpsys activity activities | grep topResumedActivity")


# The clock


def now():
    return int(shell("date +%s"))


def travel(weekday, hour, minute, second=0):
    """Moves the phone's clock forward to the next such moment. Monday is 0."""
    today = now()
    moment = today - today % DAY + hour * 3600 + minute * 60 + second
    # The first of January 1970 was a Thursday.
    moment += (weekday - (moment // DAY + 3)) % 7 * DAY
    if moment <= today:
        moment += 7 * DAY
    shell(f"cmd alarm set-time {moment * 1000}")
    until("the clock to change", lambda: abs(now() - moment) < 60)
    return moment


def rings():
    """When Android will ring this app's alarms, in seconds. It lists the next one twice."""
    found = re.findall(r"origWhen (\d+) [^\n]*" + APP + r"\}\n\s*tag=\S*" + APP + r"\.RING", shell("dumpsys alarm"))
    return sorted({int(when) // 1000 for when in found})


def first_ring(moment, what):
    until(what, lambda: rings()[:1] == [moment])
    say(what)


def ringing_notices():
    """The numbers of the app's notifications for an alarm that is going off."""
    return set(re.findall(rf"NotificationRecord\([^\n]*pkg={APP} [^\n]* id=(\d+) [^\n]*channel=ringing ", shell("dumpsys notification --noredact")))


# The sound


def players():
    """What is playing as an alarm, as Android's own audio system has it."""
    lines = shell("dumpsys audio").splitlines()
    return [line.strip() for line in lines if "AudioPlaybackConfiguration" in line and "state:started" in line and "USAGE_ALARM" in line]


def sounding():
    return bool(players())


def silenced():
    """What Android 17 kept the app from doing with sound. It does that without telling the app.

    Lines with "would be" are about apps that these rules do not apply to yet.
    """
    held_back = [line.strip() for line in shell("dumpsys audio").splitlines() if "AudioHardening" in line and APP in line and "would be" not in line]
    return held_back + [player for player in players() if "mutedState:none" not in player]


def alarm_volume():
    text = shell("cmd media_session volume --stream 4 --get")
    level, top = re.search(r"volume is (\d+) in range \[\d+\.\.(\d+)\]", text).groups()
    return int(level), int(top)


# The test


def prepare():
    adb("wait-for-device", wait=120)
    until("Android to start", lambda: shell("getprop sys.boot_completed") == "1", 300, 3)
    adb("root")
    adb("wait-for-device")
    shell("settings put global auto_time 0; settings put global auto_time_zone 0; setprop persist.sys.timezone GMT")
    shell("settings put system screen_off_timeout 600000; settings put global hide_error_dialogs 1")
    shell("wm dismiss-keyguard; input keyevent KEYCODE_WAKEUP")
    say(f"Android {shell('getprop ro.build.version.release')} is running")


def set_the_alarms(apk):
    adb("uninstall", APP)
    until("the app to install", lambda: "Success" in adb("install", str(apk), wait=120), 1)
    shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")
    travel(6, 21, 10)
    shell(f"am start -W -n {APP}/.ui.MainActivity")
    until("the first screen", lambda: find("When do you wake up\\?"), 60)
    shot("1-first-screen")
    tap("Turn on 25 alarms")
    until("the main screen", lambda: find("Tomorrow"))
    shot("2-main-screen")
    monday = now() // DAY * DAY + DAY + 6 * 3600
    first_ring(monday, "25 alarms are set, from Monday at six")
    make_sure("the next two follow every five minutes", rings()[1:3] == [monday + 300, monday + 600])
    return monday


def flip_the_widget(monday):
    tap("Add widget", scroll=True)
    tap("Add to home screen|Add automatically|Add")
    shell("input keyevent KEYCODE_HOME")
    until("the widget on the home screen", lambda: find("Alarms for tomorrow"))
    shot("3-widget-on")
    make_sure("the widget is lit", painted(find("Alarm switch"), LIT))
    tap("Alarms for tomorrow")
    first_ring(monday + DAY, "the widget switched Monday off, and left Tuesday alone")
    until("the widget to say so", lambda: find("Off tomorrow"))
    shot("4-widget-off")
    make_sure("the widget is dark", painted(find("Alarm switch"), DARK))
    tap("Alarms for tomorrow")
    first_ring(monday, "the widget switched Monday back on")


def flip_the_tile(monday):
    tile = f"{APP}/.SwitchTile"
    shell(f"cmd statusbar add-tile {tile}")
    until("the tile in Quick Settings", lambda: APP in shell("settings get secure sysui_qs_tiles"))
    shell("cmd statusbar expand-settings")
    time.sleep(4)
    shell(f"cmd statusbar click-tile {tile}")
    first_ring(monday + DAY, "the tile in Quick Settings switches Monday off")
    shot("5-tile-off")
    shell(f"cmd statusbar click-tile {tile}")
    first_ring(monday, "and back on")
    shell("cmd statusbar collapse")


def ring_on_a_restarted_locked_phone(monday):
    shell(f"locksettings set-pin {PIN}")
    shell("sync")
    adb("reboot")
    time.sleep(10)
    adb("wait-for-device", wait=300)
    until("Android to start again", lambda: shell("getprop sys.boot_completed") == "1", 300, 3)
    adb("root")
    adb("wait-for-device")
    if now() < monday - DAY:
        travel(6, 23, 0)
    make_sure("the phone is still locked", "RUNNING_LOCKED" in shell("dumpsys activity users"))
    first_ring(monday, "after a restart, before the PIN is entered, the alarms are set again")

    _, loudest = alarm_volume()
    shell("cmd media_session volume --stream 4 --set 3")
    shell("input keyevent KEYCODE_SLEEP")
    travel(0, 5, 59, 40)
    until("the six o'clock alarm", lambda: "RingActivity" in on_top(), 60)
    until("its sound", sounding)
    make_sure("the alarm volume is all the way up", alarm_volume() == (loudest, loudest))
    say("at six it rings over the lock screen, at full alarm volume")
    time.sleep(8)
    shot("6-ringing")
    make_sure(f"Android lets the sound through: {silenced()}", not silenced())
    tap("Stop")
    until("silence", lambda: not sounding())
    until("the alarm volume to go back", lambda: alarm_volume() == (3, loudest))
    first_ring(monday + 300, "Stop silences it, puts the volume back and leaves 6:05 alone")
    shot("7-stopped")


def sleep_through_one(monday):
    travel(0, 6, 4, 50)
    until("the next alarm", lambda: find("6:05 AM alarm") is not None and sounding(), 60)
    travel(0, 6, 9, 50)
    until("the one after it, with nobody having stopped the first", lambda: find("6:10 AM alarm"), 60)
    make_sure("only one of them sounds", len(players()) == 1)
    make_sure(f"only one of them has a notification: {ringing_notices()}", len(ringing_notices()) == 1)
    shot("8-second-one")
    tap("Stop")
    until("silence", lambda: not sounding())
    until("the alarm volume to go back", lambda: alarm_volume()[0] == 3)
    first_ring(monday + 900, "an alarm nobody stops makes way for the next, and one Stop silences both")


def update_itself(folder, monday):
    newer = json.loads((folder / "latest.json").read_text())

    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *_):
            pass

    server = http.server.ThreadingHTTPServer(("", 8123), functools.partial(Quiet, directory=str(folder)))
    threading.Thread(target=server.serve_forever, daemon=True).start()

    def version():
        return int(re.search(r"versionCode=(\d+)", shell(f"dumpsys package {APP}")).group(1))

    def look_for_updates():
        shell(f"cmd jobscheduler run -f {APP} 1")

    def unlocked():
        # The PIN pad takes a moment to appear, and misses what is typed before that.
        shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; sleep 3; input text {PIN}; input keyevent KEYCODE_ENTER; sleep 3")
        return "RUNNING_UNLOCKED" in shell("dumpsys activity users")

    until("the phone to unlock", unlocked)
    shell("input keyevent KEYCODE_HOME")
    shell(f"appops set {APP} REQUEST_INSTALL_PACKAGES allow")

    before = version()
    look_for_updates()
    time.sleep(15 * PATIENCE)
    make_sure("it leaves the update for later", version() == before)
    say("it does not update itself between two alarms")

    travel(0, 9, 0)
    time.sleep(5)
    make_sure("moving the clock past the morning's alarms rings none of them", not sounding())
    look_for_updates()
    until("the new version", lambda: version() == newer["code"], 90, 3)
    say(f"at nine it updates itself to {newer['name']}, without a question")
    first_ring(monday + DAY, "after the update, Tuesday's alarms are still set")
    until("a note about the update", lambda: f"Updated to {newer['name']}" in shell("dumpsys notification --noredact"))
    shell("cmd statusbar expand-notifications")
    time.sleep(3)
    shot("9-updated")
    shell("cmd statusbar collapse")
    server.shutdown()


def wake_up_to_the_new_version(monday):
    shell("input keyevent KEYCODE_SLEEP")
    travel(1, 5, 59, 40)
    until("Tuesday's first alarm", lambda: "RingActivity" in on_top() and sounding(), 60)
    say("the morning after, the new version rings")
    tap("I'm up", hold=1500)
    until("silence", lambda: not sounding())
    first_ring(monday + 2 * DAY, "\"I'm up\" ends that morning, and Wednesday is next")
    shot("10-up")


def no_crashes():
    make_sure("the app never crashes", f"Process: {APP}" not in shell("logcat -d -b crash"))


def main():
    this, newer = map(pathlib.Path, sys.argv[1:3])
    prepare()
    monday = set_the_alarms(this / "alarm-switch.apk")
    flip_the_widget(monday)
    flip_the_tile(monday)
    # Restarting the phone empties its log.
    no_crashes()
    ring_on_a_restarted_locked_phone(monday)
    sleep_through_one(monday)
    update_itself(newer, monday)
    wake_up_to_the_new_version(monday)
    no_crashes()
    say("nothing crashed")


if __name__ == "__main__":
    main()
