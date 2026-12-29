#!/usr/bin/env python3
"""Uses the app on a real Android the way its owner does.

    phone-test.py PART THIS NEXT

PART says what to try. Each can have an emulator of its own, which saves time.

    morning  Lets all 25 alarms ring, on a silent phone with Do Not Disturb and the battery saver
             on, and answers each in another way: with one tap, two, a resting thumb, a swipe,
             a restart or not at all.

    day      Sets the alarms, flips the switch on the home screen, restarts the locked phone, lets
             the six o'clock alarm ring over the lock screen, sleeps through the next one, lets the
             app update itself and wakes up to the new version the morning after.
    touches  Does what half-asleep fingers do after Stop, and makes sure that the rest still rings.
    sleep    Stops the first alarm and leaves the phone alone for five real minutes. Everywhere
             else the clock is moved, and a phone that sleeps may behave in another way. Then it
             makes the app crash while an alarm rings.
    real     All 25 alarms again, but without touching the clock. It takes two hours, so it is not
             part of what every change goes through.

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
ID = f"{APP}:id/"
TILE = f"{APP}/.SwitchTile"
PIN = "1234"
# What covers most of the widget while the alarms are on, and while they are off.
LIT, DARK = "a2f0d9", "11252a"
DAY = 24 * 60 * 60
SHOTS = pathlib.Path("phone-test")
# Of 7.
OWN_VOLUME = 3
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


def nodes(anywhere=False):
    """What is on the screen: in the window on top only, or also in the others, such as a notification over it."""
    text = shell(f"uiautomator dump {'--windows' if anywhere else ''} /data/local/tmp/screen.xml >/dev/null 2>&1; cat /data/local/tmp/screen.xml; rm -f /data/local/tmp/screen.xml")
    return list(ElementTree.fromstring(text[text.index("<"):]).iter("node")) if "<node" in text else []


# Android writes the buttons of a notification in capitals.
STOP = "Stop|STOP"


def words(node):
    return node.get("text") or node.get("content-desc") or ""


def find(pattern, anywhere=False):
    return next((node for node in nodes(anywhere) if re.fullmatch(pattern, words(node))), None)


def tap(pattern, scroll=False, hold=0):
    """Taps what says [pattern], or keeps a finger on it for [hold] milliseconds. Returns where that was."""
    def look():
        node = find(pattern)
        if node is None and scroll:
            shell("input swipe 200 900 200 500 400")
        return node

    place = middle(until(f"'{pattern}' on the screen", look))
    touch(place, hold)
    return place


def touch(place, hold=0, to=None):
    x, y = place
    end_x, end_y = to or place
    shell(f"input swipe {x} {y} {end_x} {end_y} {hold}" if hold else f"input tap {x} {y}")


def edges(node):
    return map(int, re.findall(r"\d+", node.get("bounds")))


def middle(node):
    left, top, right, bottom = edges(node)
    return (left + right) // 2, (top + bottom) // 2


def go_to_sleep():
    """Switches the display off after an alarm was stopped. Nothing may light it up again."""
    shell("input keyevent KEYCODE_SLEEP")
    for _ in range(4):
        time.sleep(1)
        make_sure("the display stays off", "mWakefulness=Awake" not in shell("dumpsys power"))


def go_home():
    """Opens the home screen at the page with the widget."""
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME")
    time.sleep(2)

    def look():
        if any(ID in node.get("resource-id", "") for node in nodes()):
            return True
        shell("input swipe 950 1500 150 1500 250")

    until("the widget on the home screen", look, 40, 2)


def on_the_widget(name):
    return next((node for node in nodes() if node.get("resource-id") == ID + name), None)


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
    """Where the slider for alarms is, and how far it goes."""
    text = shell("cmd media_session volume --stream 4 --get")
    level, top = re.search(r"volume is (\d+) in range \[\d+\.\.(\d+)\]", text).groups()
    return int(level), int(top)


def choose_volume():
    """What somebody might have set. The app turns it all the way up while it rings."""
    shell(f"cmd media_session volume --stream 4 --set {OWN_VOLUME}")
    until("the slider for alarms to move", lambda: alarm_volume()[0] == OWN_VOLUME, 10)


def until_silence():
    until("silence", lambda: not sounding())
    until("the phone's own alarm volume to come back", lambda: alarm_volume()[0] == OWN_VOLUME)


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


def add_the_widget():
    tap("Add widget", scroll=True)
    tap("Add to home screen|Add automatically|Add")
    shell("input keyevent KEYCODE_HOME")
    until("the widget on the home screen", lambda: find("Alarms for tomorrow"))


def add_the_tile():
    shell(f"cmd statusbar add-tile {TILE}")
    until("the tile in Quick Settings", lambda: APP in shell("settings get secure sysui_qs_tiles"))


def open_quick_settings():
    shell("cmd statusbar expand-settings")
    until("Quick Settings", lambda: find("Alarms"))
    # They are still sliding in.
    time.sleep(2)


def tap_the_tile():
    """With a finger, in Quick Settings. A click by command would not close them when a screen opens."""
    touch(middle(until("the tile", lambda: find("Alarms"))))


def click_the_tile():
    """Without opening Quick Settings, to switch the alarms while something else is on the screen."""
    shell(f"cmd statusbar click-tile {TILE}")


def flip_the_widget(monday):
    add_the_widget()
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
    add_the_tile()
    open_quick_settings()
    tap_the_tile()
    first_ring(monday + DAY, "the tile in Quick Settings switches Monday off")
    shot("5-tile-off")
    tap_the_tile()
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

    choose_volume()
    _, loudest = alarm_volume()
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
    until_silence()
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
    until_silence()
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
    tap("I'm up")
    until_silence()
    shot("10-question")
    first_ring(monday + DAY + 300, "\"I'm up\" only asks, over the lock screen")
    tap("Yes, I'm up", hold=1500)
    first_ring(monday + 2 * DAY, "a long yes ends that morning, and Wednesday is next")
    shot("11-up")


# What half-asleep fingers do


def wake_up(weekday, hour, minute, asleep=True):
    """Lets the alarm of that moment ring, on a sleeping phone or while the home screen is open."""
    if asleep:
        shell("input keyevent KEYCODE_SLEEP")
    else:
        go_home()
    travel(weekday, hour, minute - 1, 50) if minute else travel(weekday, hour - 1, 59, 50)
    until(f"the alarm at {hour}:{minute:02}", sounding, 60)
    if asleep:
        until("the alarm screen", lambda: "RingActivity" in on_top(), 30)
        time.sleep(1)


def touch_the_alarm_screen(monday):
    wake_up(0, 6, 0)
    stop = find("Stop")
    left, top, right, bottom = edges(stop)
    touch(middle(stop))
    for share in (0.25, 0.5, 0.75):
        touch(((left + right) // 2, int(top + (bottom - top) * share)), hold=1300)
    shot("1-stopped")
    make_sure("it is stopped", not sounding())
    first_ring(monday + 300, "a thumb that stays where Stop was leaves 6:05 on")

    wake_up(0, 6, 5)
    stop = middle(find("Stop"))
    up = tap("I'm up")
    until("the question", lambda: find("Switch off the other 23\\?"))
    shot("2-question")
    touch(up, hold=1300)
    until("the question again", lambda: find("Switch off the other 23\\?"))
    touch(stop)
    until("the answer", lambda: find("They stay on"))
    first_ring(monday + 600, "touching the same two places again answers \"I'm up\" with no")

    wake_up(0, 6, 10)
    tap("I'm up")
    until("the question", lambda: find("Switch off the other 22\\?"))
    until("it to go away", lambda: "RingActivity" not in on_top(), 45)
    first_ring(monday + 900, "without an answer they stay on")

    wake_up(0, 6, 15)
    tap("I'm up")
    tap("Yes, I'm up")
    time.sleep(2)
    first_ring(monday + 1200, "a short yes is not enough")
    tap("Yes, I'm up", hold=1500)
    first_ring(monday + DAY, "a long one switches off the rest of Monday, and Tuesday is next")
    shot("3-answered")


def touch_the_widget(tuesday):
    # On a phone in use, the alarm is a notification that lies over the top of the home screen, and
    # over the widget. Whoever goes home from the alarm screen has only the widget there.
    choose_volume()
    wake_up(1, 6, 0)
    go_home()
    pill = middle(until("Stop on the widget", lambda: on_the_widget("pill")))
    shot("4-widget-ringing")
    touch(pill)
    touch(pill)
    until_silence()
    first_ring(tuesday + 300, "tapping Stop on the widget twice leaves 6:05 on")
    time.sleep(3)
    shot("5-widget-tapped-twice")

    go_home()
    make_sure("it says I'm up from then on", words(until("the button", lambda: on_the_widget("pill"))) == "I'm up")
    touch(middle(on_the_widget("pill")))
    tap("Keep them on")
    first_ring(tuesday + 300, "\"I'm up\" on the widget only asks")


def swipe_across_the_switch(first):
    for what, x, y, milliseconds in (("a quick swipe", -600, 0, 150), ("a slow one", -300, 0, 800), ("one up", -100, -500, 150)):
        go_home()
        left, top, right, bottom = edges(until("the switch", lambda: on_the_widget("toggle")))
        knob = right - (right - left) // 4, (top + bottom) // 2
        touch(knob, hold=milliseconds, to=(knob[0] + x, max(5, knob[1] + y)))
        time.sleep(3)
        first_ring(first, f"{what} that starts on the switch does not flip it")


def restart_the_home_screen(first):
    """It has last seen the switch off. Then the alarms are switched on while something else is open."""
    launcher = re.search(r"\{\S+ \S+ ([\w.]+)/", on_top()).group(1)
    for why, how in (
        ("the phone turns dark", "cmd uimode night yes"),
        ("it turns light", "cmd uimode night no"),
        ("Android needed the memory", f"kill -9 $(pidof {launcher})"),
    ):
        go_home()
        tap("Alarms for tomorrow")
        until("the switch to be off", lambda: rings()[:1] == [first + DAY])
        until("the widget to say so", lambda: find("Off tomorrow"))
        shell(f"am start -W -n {APP}/.ui.MainActivity")
        time.sleep(2)
        click_the_tile()
        until("the switch to be on", lambda: rings()[:1] == [first])
        shell(how)
        time.sleep(3)
        go_home()
        time.sleep(4)
        first_ring(first, f"a home screen that starts again because {why} does not flip the switch")


def touch_the_tile(wednesday):
    wake_up(2, 6, 0, asleep=False)
    open_quick_settings()
    shot("6-tile-ringing")
    tile = middle(find("Alarms"))
    touch(tile)
    touch(tile)
    until_silence()
    time.sleep(3)
    first_ring(wednesday + 300, "tapping the tile twice leaves 6:05 on")
    tap_the_tile()
    until("the question", lambda: find("Switch off the other 24\\?"))
    shot("7-tile-question")
    first_ring(wednesday + 300, "a tap on it later only asks")
    tap("Keep them on")


def recorded():
    """Every line of the record that is open, as time and text."""
    lines = {}
    while True:
        seen = [words(node) for node in nodes()]
        known = len(lines)
        lines.update(((at, text), None) for at, text in zip(seen, seen[1:]) if re.fullmatch(r"\d+:\d\d(:\d\d)? [AP]M", at))
        if len(lines) == known:
            return list(lines)
        shell("input swipe 500 1700 500 700 600")
        time.sleep(1)


def the_record_is_complete():
    """After a morning on which every alarm was meant to ring, and to ring on time."""
    read_the_record("25 alarms rang, 6:00 to 8:00 AM\\.")
    lines = recorded()
    print(*(f"    {at}  {text}" for at, text in lines), sep="\n", flush=True)
    rang = [at for at, text in lines if text.startswith("Rang")]
    make_sure(f"it lists all 25: {rang}", rang == [alarm(i)[2].removesuffix(" alarm") for i in range(25)])
    make_sure("none of them was late", not any("late" in text for _, text in lines))
    say("the record lists all 25 alarms, and none of them was late")


def read_the_record(*expected):
    shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; am start -W -n {APP}/.ui.MainActivity")
    until("the main screen", lambda: find("Settings"))
    for _ in range(4):
        shell("input swipe 200 1800 200 400 300")
    shot("8-main-screen-below")
    until("the record on the main screen", lambda: find("What happened"))
    seen = [words(node) for node in nodes()]
    tap(".* alarms? rang.*")
    until("the whole record", lambda: find("Share"))
    shot("9-record")
    seen += [words(node) for node in nodes()]
    for line in expected:
        make_sure(f"the record says: {line}", any(re.fullmatch(line, text) for text in seen))
        say(f"the record says: {line}")


# Five real minutes


def sleep_until_the_next_one(monday):
    choose_volume()
    wake_up(0, 6, 0)
    tap("Stop")
    until_silence()
    go_to_sleep()
    shell("dumpsys battery unplug; dumpsys deviceidle enable; dumpsys deviceidle force-idle")
    print("    It sleeps:", shell("dumpsys deviceidle get deep"), shell("dumpsys power | grep mWakefulness="), flush=True)
    # Asking the phone for anything meanwhile could keep it awake.
    time.sleep(max(0, monday + 298 - now()))
    until("the alarm at 6:05, by itself", sounding, 20)
    late = now() - monday - 300
    make_sure(f"it is on time, and not {late} s late", late < 10)
    until("the alarm screen", lambda: "RingActivity" in on_top())
    make_sure(f"Android lets the sound through: {silenced()}", not silenced())
    say(f"after five real minutes on a sleeping phone, 6:05 rings, {late} s after its time")
    shot("1-five-minutes-later")
    tap("Stop")
    first_ring(monday + 600, "and 6:10 is next")
    shell("dumpsys battery reset; dumpsys deviceidle unforce")


# A whole morning


def alarm(i):
    """The day's alarm number [i] on a clock, as hour and minute, and as the app writes it."""
    hour, minute = divmod(6 * 60 + 5 * i, 60)
    return hour, minute, f"{hour}:{minute:02} AM alarm"


def until_it_rings(name, seconds):
    until(f"the {name}", lambda: sounding() and find(name) is not None, seconds)
    until("a screen of its own for it", lambda: "RingActivity" in on_top(), 10)
    until("the alarm volume to go all the way up", lambda: len(set(alarm_volume())) == 1, 10)
    make_sure(f"Android lets the {name} through: {silenced()}", not silenced())


def restart():
    """The way it happens when the phone installs an update of its own: nobody unlocks it after that."""
    shell("sync")
    adb("reboot")
    time.sleep(10)
    adb("wait-for-device", wait=300)
    until("Android to start again", lambda: shell("getprop sys.boot_completed") == "1", 300, 3)
    adb("root")
    adb("wait-for-device")


def answers():
    """What people do to an alarm. Only the last ones leave it ringing."""
    def stop():
        place = middle(until("Stop", lambda: find(STOP)))
        touch(place)
        return place

    def twice():
        touch(stop())

    def often():
        place = stop()
        for _ in range(4):
            touch(place)

    def rest_on_it():
        touch(stop(), hold=2500)

    def swipe_after_it():
        x, y = stop()
        touch((x, y), hold=300, to=(x, y - 900))
        shell("input keyevent KEYCODE_BACK")

    def in_the_notification():
        shell("input keyevent KEYCODE_HOME; cmd statusbar expand-notifications")
        time.sleep(3)
        stop()
        shell("cmd statusbar collapse")

    def in_quick_settings():
        open_quick_settings()
        tap_the_tile()
        shell("cmd statusbar collapse")

    def power_button_first():
        shell("input keyevent KEYCODE_POWER; sleep 1; input keyevent KEYCODE_WAKEUP")
        time.sleep(1)
        stop()

    def quieter_first():
        shell("input keyevent KEYCODE_VOLUME_DOWN; input keyevent KEYCODE_VOLUME_DOWN")
        stop()

    def nobody():
        return "it rings on"

    return [stop, twice, often, nobody, rest_on_it, in_the_notification, in_quick_settings, nobody, nobody,
            swipe_after_it, power_button_first, quieter_first]


def whole_morning(monday):
    add_the_tile()
    choose_volume()
    shell("cmd audio set-ringer-mode SILENT; cmd notification set_dnd priority; cmd power set-mode 1")
    print("    Before it:", shell("settings get global mode_ringer; settings get global zen_mode; settings get global low_power"), flush=True)
    ways = answers()
    for i in range(25):
        hour, minute, name = alarm(i)
        if sounding():
            shell("input keyevent KEYCODE_SLEEP")
        else:
            go_to_sleep()
        travel(0, *divmod(hour * 60 + minute - 1, 60), 50)
        until_it_rings(name, 60)
        way = ways[i % len(ways)]
        if way() is None:
            until_silence()
            time.sleep(2)
        following = monday + 300 * (i + 1) if i < 24 else monday + DAY
        first_ring(following, f"{name}: rings. {way.__name__.replace('_', ' ').capitalize()}. The next one is on")
        if i == 13:
            restart()
            if now() < monday - DAY:
                travel(0, 7, 6)
            first_ring(following, "after a restart in the middle of the morning, the next one is still on")
    shell("cmd notification set_dnd off; cmd power set-mode 0; cmd audio set-ringer-mode NORMAL")


def real_morning(monday):
    """Nothing here touches the phone between two alarms, as asking it anything could keep it awake."""
    travel(0, 5, 58)
    choose_volume()
    shell("cmd audio set-ringer-mode SILENT; cmd notification set_dnd priority")
    shell("input keyevent KEYCODE_SLEEP; dumpsys battery unplug; dumpsys deviceidle enable; dumpsys deviceidle force-idle")
    ahead = monday - now()
    start = time.monotonic() + ahead
    ways = answers()
    for i in range(25):
        _, _, name = alarm(i)
        time.sleep(max(0, start + 300 * i - 1 - time.monotonic()))
        until("a sound", sounding, 20, 0.3)
        until_it_rings(name, 20)
        way = ways[i % len(ways)]
        stopped = way() is None
        if stopped:
            until_silence()
        following = monday + 300 * (i + 1) if i < 24 else monday + DAY
        first_ring(following, f"{name}: rings by itself. {way.__name__.replace('_', ' ').capitalize()}. The next one is on")
        if stopped:
            go_to_sleep()
        shell("input keyevent KEYCODE_SLEEP; dumpsys deviceidle force-idle")
    shell("dumpsys battery reset; dumpsys deviceidle unforce; cmd notification set_dnd off; cmd audio set-ringer-mode NORMAL")


def crash(monday):
    """Nothing like this should ever happen, but if it does, it must not cost the rest of the morning."""
    shell("settings put global hide_error_dialogs 1")
    wake_up(0, 6, 10)
    before = shell(f"pidof {APP}")
    shell(f"am crash {APP}")
    until("the app to be back", lambda: shell(f"pidof {APP}") not in ("", before), 60)
    until("the same alarm again", sounding, 60)
    say("an alarm comes back if the app crashes while it rings")
    # On a phone in use, an alarm is a notification over whatever else is on the screen.
    stop = until("a way to stop it on the screen", lambda: find(STOP, anywhere=True))
    print("    It shows as", "the alarm screen" if "RingActivity" in on_top() else "a notification over the home screen", flush=True)
    shot("2-after-a-crash")
    touch(middle(stop))
    # As soon as a person can, while Android still shows the notification. It takes a third of a second to
    # hear that the alarm is over.
    time.sleep(1)
    go_to_sleep()
    until_silence()
    first_ring(monday + 900, "it can be stopped, the display stays off, the volume is as it was, and 6:15 is next")
    wake_up(0, 6, 15)
    tap("Stop")
    first_ring(monday + 1200, "it rings, and 6:20 is next")
    shell("logcat -b crash -c")


def no_crashes():
    make_sure("the app never crashes", f"Process: {APP}" not in shell("logcat -d -b crash"))


def day(monday, newer):
    flip_the_widget(monday)
    flip_the_tile(monday)
    # Restarting the phone empties its log.
    no_crashes()
    ring_on_a_restarted_locked_phone(monday)
    sleep_through_one(monday)
    update_itself(newer, monday)
    wake_up_to_the_new_version(monday)


def touches(monday, _):
    add_the_widget()
    add_the_tile()
    swipe_across_the_switch(monday)
    restart_the_home_screen(monday)
    touch_the_alarm_screen(monday)
    touch_the_widget(monday + DAY)
    touch_the_tile(monday + 2 * DAY)
    read_the_record(
        "Rang for .*, stopped in Quick Settings\\.",
        "Rang for .*, stopped on the widget\\.",
    )
    tap("Share")
    until("the ways to share it", lambda: "hooser" in on_top())
    say("the record can be sent to somebody")
    shell("input keyevent KEYCODE_HOME")


def morning(monday, _):
    whole_morning(monday)
    the_record_is_complete()


def real(monday, _):
    add_the_tile()
    real_morning(monday)
    the_record_is_complete()


def sleep(monday, _):
    sleep_until_the_next_one(monday)
    no_crashes()
    crash(monday)
    read_the_record("Rang for .*, stopped on the alarm screen\\.", "The app crashed\\. .*shell-induced crash.*")


def main():
    part, this, newer = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
    prepare()
    monday = set_the_alarms(this / "alarm-switch.apk")
    parts = {"day": day, "touches": touches, "morning": morning, "sleep": sleep, "real": real}
    parts[part](monday, newer)
    no_crashes()
    say("nothing crashed")


if __name__ == "__main__":
    main()
