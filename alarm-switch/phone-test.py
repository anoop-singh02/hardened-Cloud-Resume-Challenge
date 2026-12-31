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
    touches  Does what half-asleep fingers do before the first alarm, after Stop and after "I'm up", and
             makes sure that the rest still rings.
    later    Gets up at six, switches off the rest, and goes back to bed: has that morning go on later,
             in the app and on the alarm screen, while every other day stays as it is. Then a newer
             version comes out, and a tap installs it.
    widgets  Puts every kind of widget on the home screen, films them while they move, and sees to it
             that they do what they say, before, during and after a morning.
    update   Starts with an older version, whose widgets are on the home screen, and lets it update
             itself. Then starts with it again, and installs the new one with a tap.
    sleep    Stops the first alarm and leaves the phone alone for five real minutes. Everywhere
             else the clock is moved, and a phone that sleeps may behave in another way. Then it
             makes the app crash while an alarm rings, swipes it away, and has the phone stop it.
    real     All 25 alarms again, but without touching the clock. It takes two hours, so it is not
             part of what every change goes through.

THIS and NEXT are folders made by "gradlew :app:publication -Pupdates=http://10.0.2.2:8123/", the
second from a higher version. For "update", THIS is the version that people have so far. One emulator
has to be running. Screenshots go to phone-test/.
"""

import contextlib
import functools
import http.server
import itertools
import json
import os
import pathlib
import re
import struct
import subprocess
import sys
import tempfile
import threading
import time
import xml.etree.ElementTree as ElementTree
import zlib

APP = "app.alarmswitch"
ID = f"{APP}:id/"
TILE = f"{APP}/.SwitchTile"
PIN = "1234"
# The names of the widgets, as the home screen has them.
WIDGETS = ["Alarm switch", "Alarm sunrise", "Alarm clock", "Alarm dial", "Alarm week", "Alarm button"]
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
        lambda: print("The home screen:", shell("logcat -d --pid=$(pidof com.android.launcher3) | cut -c1-300 | tail -80"), sep="\n"),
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
    before = None

    def look():
        nonlocal before
        node = find(pattern)
        place = None if node is None else middle(node)
        # Further down it may be covered by the phone's own buttons, unless the page ends there and stays where it is.
        if scroll and (place is None or place[1] > 2150 and place != before):
            before = place
            shell("input swipe 200 900 200 500 400; sleep 1")
            return None
        return node

    place = middle(until(f"'{pattern}' on the screen", look))
    touch(place, hold)
    return place


def touch(place, hold=0, to=None):
    x, y = place
    end_x, end_y = to or place
    shell(f"input swipe {x} {y} {end_x} {end_y} {hold}" if hold else f"input tap {x} {y}")


def edges(node):
    return [int(number) for number in re.findall(r"-?\d+", node.get("bounds"))]


def middle(node):
    left, top, right, bottom = edges(node)
    return (left + right) // 2, (top + bottom) // 2


def go_to_sleep():
    """Switches the display off after an alarm was stopped. Nothing may light it up again."""
    shell("input keyevent KEYCODE_SLEEP")
    for _ in range(4):
        time.sleep(1)
        make_sure("the display stays off", "mWakefulness=Awake" not in shell("dumpsys power"))


def go_home(widget="Alarm (switch|sun|sunrise|clock|dial|week|button)"):
    """Opens the home screen at the page with this widget, or else at the first one that has any."""
    home = "input keyevent KEYCODE_HOME"
    shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; {home}")
    time.sleep(2)
    # It opens at the page where it was left, which can be to the right of the widget's. Then the same button leads to
    # the first one. Not at once, though: a home screen that was still starting stayed black after a second press.
    turns = itertools.cycle(["input swipe 950 1500 150 1500 250"] * 3 + [home])

    def look():
        # The home screen puts its name on it. While it moves, there is nothing else to know it by.
        if find(widget) is not None:
            return True
        shell(next(turns))

    until(f"the {widget} on the home screen", look, 70, 2)


def turn_to(widget):
    """The widget on the home screen, which may have to turn a page for it."""
    if find(widget) is None:
        go_home(widget)
    return until(f"the {widget}", lambda: find(widget))


def on_the_widget(name, widget="Alarm switch"):
    """A part of the widget, by its name in the layout."""
    whole = find(widget)
    return None if whole is None else next((node for node in whole.iter("node") if node.get("resource-id") == ID + name), None)


class Picture:
    """Rows of pixels, each of which is four bytes: red, green, blue and how solid it is."""

    def __init__(self, rows):
        self.rows = rows
        self.width = len(rows[0]) // 4

    @staticmethod
    def cut(screen, area):
        """What Android's screencap has in [area], which is left, top, right and bottom."""
        width, height = struct.unpack_from("<II", screen)
        left, top, right, bottom = area
        start = len(screen) - 4 * width * height
        return Picture([screen[start + 4 * (y * width + left):start + 4 * (y * width + right)] for y in range(top, bottom)])

    def stretched(self, width, height):
        """The same picture in another size."""
        across = [4 * (x * self.width // width) for x in range(width)]
        rows = (self.rows[y * len(self.rows) // height] for y in range(height))
        return Picture([b"".join(row[at:at + 4] for at in across) for row in rows])

    def dots(self):
        """A ninth of its pixels, which is enough to tell pictures apart."""
        return [row[at:at + 3] for row in self.rows[::3] for at in range(0, len(row), 12)]

    def save(self, name):
        def part(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

        SHOTS.mkdir(exist_ok=True)
        (SHOTS / f"{name}.png").write_bytes(
            b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", self.width, len(self.rows), 8, 6, 0, 0, 0))
            + part(b"IDAT", zlib.compress(b"".join(b"\0" + row for row in self.rows))) + part(b"IEND", b"")
        )


def picture_of(area):
    return Picture.cut(adb("exec-out", "screencap", raw=True), area)


def difference(one, other):
    """How many pixels in a thousand look different."""
    pairs = list(zip(one.dots(), other.dots()))
    return 1000 * sum(max(abs(a - b) for a, b in zip(p, q)) > 40 and not veiled(p, q) for p, q in pairs if p != q) / len(pairs)


def veiled(dot, beneath):
    """Whether one is the other with something red on it. On a phone for developers, which this one is, Android draws
    a red frame around each button of a film, and a number into it."""
    veil = 1 - (dot[1] + dot[2]) / max(beneath[1] + beneath[2], 1)
    return 0 < veil < 0.85 and abs(dot[0] - (1 - veil) * beneath[0] - veil * 200) < 40


def brighter(one, other):
    """Whether [one] is the [other] with nothing but some light on it."""
    pairs = list(zip(one.dots(), other.dots()))
    return 1000 * sum(any(a < b - 40 for a, b in zip(p, q)) for p, q in pairs if p != q) / len(pairs) < 1


def sunlight(widget):
    """How many of its pixels in a thousand the sun shines on. It is up while the alarms are on, and only then."""
    dots = picture_of(area_of(widget)).dots()
    lit = 1000 * sum(red - blue > 60 for red, _, blue in dots) / len(dots)
    print(f"    {widget}: the sun shines on {lit:.0f} of 1000 pixels", flush=True)
    return lit


def read_the_clock(page):
    """The phone's own clock at the top left has to be white on something dark, and dark on something bright."""
    seen = [sum(dot) for dot in picture_of((0, 0, 160, 100)).dots()]
    make_sure(f"{page}: the clock at the top can be read", max(seen) - min(seen) > 400)


# The app's pages


def open_app():
    """The way its icon does, which leads to the page it was left on."""
    icon = f"-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/.ui.MainActivity"
    shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; am start -W {icon}")


def main_screen():
    """Opens the app and goes back to its first page, whichever it was left on. Gives how many pages that took."""
    open_app()
    left = []

    def look():
        seen = [words(node) for node in nodes()]
        if "Back" in seen:
            shell("input keyevent KEYCODE_BACK; sleep 1")
            left.append(seen)
            return False
        # Up to version 1.2 there was no More, as everything was on this page. Its top may be out of sight.
        if "More" in seen or "Settings" in seen:
            return True
        if seen and APP in on_top():
            shell("input swipe 500 700 500 1900 150")

    until("the main screen", look)
    return len(left)


def behind_more():
    tap("More")
    until("what is behind More", lambda: find("Your alarms"))


def open_page(name):
    main_screen()
    if find("More") is not None:
        behind_more()
    tap(name, scroll=True)


def follow_the_hint(action):
    """The app says what is still to be done on a new phone. Behind More that is one thing after the other."""
    main_screen()
    if find("More") is not None:
        behind_more()

        def look():
            if find(action) is not None:
                return True
            tap("Done|Not now")

        until(f"the hint with '{action}'", look)
    tap(action, scroll=True)


def spare_the_eyes():
    """The alarm screen is dark, however loud the alarm has got, and leaves the brightness to the phone."""
    dots = picture_of((0, 0, *map(int, re.findall(r"\d+", shell("wm size"))[-2:]))).dots()
    # To the eye, green is much brighter than red, and red than blue.
    light = sum(0.21 * red + 0.72 * green + 0.07 * blue > 128 for red, green, blue in dots) / len(dots)
    window = shell("dumpsys window windows | grep -A 8 'Window{.*RingActivity'")
    print(f"    {light:.1%} of it is bright. Its own brightness:", re.findall(r"sbrt=\S+", window) or "none", flush=True)
    make_sure("the alarm screen is dark, and as bright as the phone wants it", 0.01 < light < 0.1 and "mAttrs" in window and "sbrt" not in window)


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

    Lines with "would be" are about apps that these rules do not apply to yet. And after it was cut off in the
    middle of an alarm, the app asks for the phone's own volume a moment before it may, and again later. So
    whether the volume is right is seen from the volume itself, in [until_it_is_loud].
    """
    held_back = [
        line.strip() for line in shell("dumpsys audio").splitlines()
        if "AudioHardening" in line and APP in line and "would be" not in line and "volume control" not in line
    ]
    return held_back + [player for player in players() if "mutedState:none" not in player]


def alarm_volume():
    """Where the slider for alarms is, and how far it goes."""
    text = shell("cmd media_session volume --stream 4 --get")
    level, top = re.search(r"volume is (\d+) in range \[\d+\.\.(\d+)\]", text).groups()
    return int(level), int(top)


def until_it_is_loud(name):
    until("the alarm volume to go all the way up", lambda: len(set(alarm_volume())) == 1, 10)
    make_sure(f"Android lets the {name} through: {silenced()}", not silenced())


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


def add_from_the_page(kind):
    """The app has been left on its page of widgets, which has a button next to each name.

    Up to version 1.3 that page then stayed open. Since then the home screen opens, with the new one in sight.
    """
    stays = version() < 1004
    question = "Add to home screen|Add automatically"
    open_app()

    def button():
        seen = nodes()
        name = next((middle(node) for node in seen if re.fullmatch(kind, words(node))), None)
        near = [middle(node) for node in seen if words(node) == "Add" and name and abs(middle(node)[1] - name[1]) < 150]
        # Further down it is covered by the phone's own buttons.
        near = [place for place in near if place[1] < 2150]
        if not near:
            shell("input swipe 500 1500 500 900 400")
        return next(iter(near), None)

    touch(until(f"a button to add the {kind}", button))
    until("the home screen's question", lambda: find(question))
    time.sleep(1)
    shot(f"add-{short(kind)}")
    tap(question)
    if stays:
        until("the page again", lambda: find("Widgets"))
    else:
        until(f"the home screen to open with the {kind}", lambda: APP not in on_top() and find(question) is None and find(kind))
        # In a hurry it can put the same one there twice. Then Android only draws one of them.
        make_sure(f"it has added the {kind} once", sum(re.fullmatch(kind, words(node)) is not None for node in nodes()) == 1)


def short(widget):
    """Its name in the name of a file."""
    return re.findall(r"\w+", widget)[1]


def add_the_widget():
    follow_the_hint("Choose a widget")
    add_from_the_page("Alarm switch")
    until("the switch on it", lambda: find("Alarms for tomorrow"))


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
    until("the sun on the widget", lambda: sunlight("Alarm switch") > 100, 10)
    tap("Alarms for tomorrow")
    first_ring(monday + DAY, "the widget switched Monday off, and left Tuesday alone")
    until("the widget to say so", lambda: find("Off tomorrow"))
    until("the sun to go down", lambda: sunlight("Alarm switch") < 5, 10)
    shot("4-widget-off")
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


@contextlib.contextmanager
def published(folder):
    """What the app finds when it looks for a newer version. Gives what that says about itself."""
    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *_):
            pass

    server = http.server.ThreadingHTTPServer(("", 8123), functools.partial(Quiet, directory=str(folder)))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    shell(f"appops set {APP} REQUEST_INSTALL_PACKAGES allow")
    yield json.loads((folder / "latest.json").read_text())
    server.shutdown()
    server.server_close()


def version():
    return int(re.search(r"versionCode=(\d+)", shell(f"dumpsys package {APP}")).group(1))


def look_for_updates():
    shell(f"cmd jobscheduler run -f {APP} 1")


def update_itself(folder, monday):
    def unlocked():
        # The PIN pad takes a moment to appear, and misses what is typed before that.
        shell(f"input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; sleep 3; input text {PIN}; input keyevent KEYCODE_ENTER; sleep 3")
        return "RUNNING_UNLOCKED" in shell("dumpsys activity users")

    until("the phone to unlock", unlocked)
    shell("input keyevent KEYCODE_HOME")

    with published(folder) as newer:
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


def wake_up_to_the_new_version(monday):
    shell("input keyevent KEYCODE_SLEEP")
    travel(1, 5, 59, 40)
    until("Tuesday's first alarm", lambda: "RingActivity" in on_top() and sounding(), 60)
    say("the morning after, the new version rings")
    say_im_up("10-quiet")
    first_ring(monday + DAY + 600, "\"I'm up\" over the lock screen only makes it quiet for ten minutes")
    wait_for_the_question(1, 6, 10)
    shot("11-question")
    tap("Yes, I'm up", hold=1500)
    until_silence()
    first_ring(monday + 2 * DAY, "then an alarm asks. A long yes ends that morning, and Wednesday is next")
    shot("12-up")


def say_im_up(name):
    """On the alarm screen. Gives the place of that button."""
    place = tap("I'm up")
    shot(name)
    until_silence()
    return place


def when_it_asks():
    """The moment at which an alarm asks somebody who says now that they are up."""
    second = now() % 60
    if second > 45:
        # Ten minutes are counted from the minute in which it is said, and that is about to end.
        time.sleep(61 - second)
    # They ring every five minutes.
    return -(-(now() // 60 * 60 + 600) // 300) * 300


def clock(moment):
    """Hour and minute."""
    return time.gmtime(moment)[3:5]


def wait_for_the_question(weekday, hour, minute):
    """Ten minutes after "I'm up", an alarm asks whether that is true."""
    shell("input keyevent KEYCODE_SLEEP")
    travel(weekday, hour, minute - 1, 50)
    until("the alarm that asks", lambda: sounding() and "RingActivity" in on_top() and find("Are you up\\?"), 60)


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
    choose_volume()
    wake_up(0, 6, 0)
    spare_the_eyes()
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
    touch(up, hold=1300)
    touch(stop)
    until_silence()
    first_ring(monday + 900, "\"I'm up\" makes it quiet until 6:15, however often the same two places are touched")

    wait_for_the_question(0, 6, 15)
    spare_the_eyes()
    shot("2-question")
    touch(up, hold=1300)
    tap("Yes, I'm up")
    time.sleep(2)
    make_sure("it still rings", sounding() and find("Are you up\\?") is not None)
    touch(stop)
    until_silence()
    first_ring(monday + 1200, "then it asks. A short yes is not enough, and where Stop was is \"Not yet\"")

    wake_up(0, 6, 20)
    say_im_up("3-quiet")
    first_ring(monday + 1800, "\"I'm up\" again, and it is quiet until 6:30")
    wait_for_the_question(0, 6, 30)
    shell("input keyevent KEYCODE_SLEEP")
    travel(0, 6, 34, 50)
    until_it_rings("6:35 AM alarm", 60)
    say("whoever sleeps through the question is woken by the next alarm")
    say_im_up("4-quiet-again")
    wait_for_the_question(0, 6, 45)
    tap("Yes, I'm up", hold=1500)
    until_silence()
    first_ring(monday + DAY, "a long yes switches off the rest of Monday, and Tuesday is next")
    shot("5-answered")


def touch_the_widget(tuesday):
    travel(1, 5, 30)
    go_home()
    tap("Alarms for today")
    until("the question", lambda: find("Switch off all 25\\?"))
    shot("6-early")
    tap("Keep them on")
    first_ring(tuesday, "half an hour before the first alarm, the switch on the widget only asks")
    go_home()
    tap("Alarms for today")
    tap("Yes", hold=1500)
    first_ring(tuesday + DAY, "a long yes switches Tuesday off")
    until("the alarm screen to go away", lambda: "RingActivity" not in on_top(), 30)
    go_home()
    tap("Alarms for today")
    first_ring(tuesday, "and a tap switches it back on")

    # On a phone in use, the alarm is a notification that lies over the top of the home screen, and
    # over the widget. Whoever goes home from the alarm screen has only the widget there.
    wake_up(1, 6, 0)
    go_home()
    pill = middle(until("Stop on the widget", lambda: on_the_widget("pill")))
    shot("7-widget-ringing")
    touch(pill)
    touch(pill)
    until_silence()
    first_ring(tuesday + 300, "tapping Stop on the widget twice leaves 6:05 on")
    time.sleep(3)
    shot("8-widget-tapped-twice")

    go_home()
    make_sure("it says I'm up from then on", words(until("the button", lambda: on_the_widget("pill"))) == "I'm up")
    pill = middle(on_the_widget("pill"))
    asks = when_it_asks()
    touch(pill)
    first_ring(asks, "\"I'm up\" on the widget makes it quiet for ten minutes")
    go_home()
    until("the widget to say so", lambda: find("%d:%02d to 8:00 AM" % clock(asks)))
    shot("9-widget-quiet")
    wake_up(1, *clock(asks))
    go_home()
    touch(middle(until("Stop on the widget", lambda: on_the_widget("pill"))))
    until_silence()
    first_ring(asks + 300, "it rings then, and Stop on the widget leaves the next one on")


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
    shot("10-tile-ringing")
    tile = middle(find("Alarms"))
    touch(tile)
    touch(tile)
    until_silence()
    time.sleep(3)
    first_ring(wednesday + 300, "tapping the tile twice leaves 6:05 on")
    tile = middle(until("the tile", lambda: find("Alarms")))
    asks = when_it_asks()
    touch(tile)
    first_ring(asks, "a tap on it later makes it quiet for ten minutes")
    shot("11-tile-quiet")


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
    read_the_record("Today: 25 alarms rang, 6:00 to 8:00 AM\\.")
    lines = recorded()
    print(*(f"    {at}  {text}" for at, text in lines), sep="\n", flush=True)
    rang = [at for at, text in lines if text.startswith("Rang")]
    make_sure(f"it lists all 25: {rang}", rang == [alarm(i)[2].removesuffix(" alarm") for i in range(25)])
    make_sure("none of them was late", not any("late" in text for _, text in lines))
    say("the record lists all 25 alarms, and none of them was late")


def read_the_record(*expected):
    main_screen()
    shot("12-main-screen")
    behind_more()
    for _ in range(4):
        shell("input swipe 200 1800 200 400 300")
    until("the way to the record", lambda: find("What happened"))
    shot("13-more")
    seen = [words(node) for node in nodes()]
    tap("What happened")
    until("the whole record", lambda: find("Share"))
    shot("14-record")
    seen += [words(node) for node in nodes()]
    for line in expected:
        make_sure(f"the record says: {line}", any(re.fullmatch(line, text) for text in seen))
        say(f"the record says: {line}")


# The widgets


def film(place, area):
    """Taps at [place] and films [area], until the widget there stands still again."""
    # Some of them tell the time, and that must not change meanwhile.
    second = now() % 60
    if second > 45:
        time.sleep(61 - second)
    # Each picture is named after the phone's time in seconds. A film lasts less than two of them, and
    # one more after that a still picture takes its place.
    shell(
        "rm -rf /data/local/tmp/film; mkdir /data/local/tmp/film; cd /data/local/tmp/film; "
        "screencap 0; input tap %d %d; read start _ < /proc/uptime; "
        "while read now _ < /proc/uptime; [ $((${now%%.*} - ${start%%.*})) -lt 5 ]; do screencap $now; done; "
        "sleep 1; screencap 99999999" % place
    )
    with tempfile.TemporaryDirectory() as folder:
        adb("pull", "/data/local/tmp/film", folder, wait=120)
        files = sorted(pathlib.Path(folder, "film").iterdir(), key=lambda file: float(file.name))
        return [(float(file.name), Picture.cut(file.read_bytes(), area)) for file in files]


def blacks(picture):
    """How many pixels in a thousand are black. A film that cannot be played is all black, with a warning sign."""
    dots = picture.dots()
    return 1000 * dots.count(bytes(3)) / len(dots)


def watch(name, place, area):
    """Taps at [place] and makes sure that the widget in [area] moves the way it should."""
    # This phone needs up to half a second for a picture, and a day of the week changes faster than that. And the
    # first film of all begins seconds late. If the pictures do not tell enough, it goes back and does the same again.
    for again in range(10):
        if again:
            touch(place)
            # A tap at the moment in which the still picture takes the place of the film is lost.
            time.sleep(8)
        if plays(name, place, area):
            return say(f"{name}: it moves, comes to rest after less than two seconds, and nothing jumps")
    make_sure(f"{name}: it moves", False)


def plays(name, place, area):
    """Makes sure that nothing is wrong with what follows a tap, and says whether the pictures show it on its way and at rest."""
    (_, before), *moving, (_, after) = film(place, area)
    make_sure(f"{name}: something changes", difference(before, after) > 20)
    from_before = [difference(picture, before) for _, picture in moving]
    from_after = [difference(picture, after) for _, picture in moving]
    # This phone can take seconds until it has the film. All that shows by then is the light of the touch, for a moment.
    waits = 1 + max((i for i, changed in enumerate(from_before) if not changed), default=-1)
    begins = moving[waits][0] if waits < len(moving) else None
    print(f"    {name}, how far each picture is from the first and the last:", flush=True)
    print("   ", *(f"{at - (begins or 0):.1f}s {a:.0f}/{b:.0f}" for (at, _), a, b in zip(moving, from_before, from_after)), flush=True)
    # Even at rest, a film is not quite the picture that stays, as this phone draws red frames on it. So what shows it
    # on its way has to be different from its own end as well.
    played = [picture for (_, picture), a, b in list(zip(moving, from_before, from_after))[waits:] if a > 10 and b > 0]
    on_its_way = [picture for picture in played if difference(picture, played[-1]) > 1]
    strip = [before, *on_its_way, *played[-1:], after]
    Picture([row for picture in strip for row in [*picture.rows, *[bytes(4 * before.width)] * 12]]).save(name)
    make_sure(f"{name}: it does not go back to how it was", all(brighter(picture, before) for _, picture in moving[:waits]))
    make_sure(f"{name}: all of it can be played", all(blacks(picture) < max(blacks(before), blacks(after)) + 100 for _, picture in moving))
    rest = [b for (at, _), b in zip(moving, from_after) if begins is not None and at > begins + 2]
    make_sure(f"{name}: it ends like the picture that stays", all(b < 30 for b in rest))
    return bool(on_its_way and rest)


def area_of(widget):
    return edges(until(f"the {widget}", lambda: find(widget)))


# What switches the alarms on a widget, or stops one. It says what a tap does. On small ones, all of the widget is that.
SWITCH = r"Alarms for .*|Stop|I'm up|.*\. (Switch off|Switch on|Stop|I'm up)"


def switch_on(widget):
    return next((node for node in turn_to(widget).iter("node") if re.fullmatch(SWITCH, words(node))), None)


def spot_on(widget, says=".*"):
    """Where to tap to switch the alarms with this widget, once it [says] so."""
    return middle(until(f"'{says}' on the {widget}", lambda: (node := switch_on(widget)) is not None and re.fullmatch(says, words(node)) and node))


def window(day):
    """A day of the week, on the widget that shows them."""
    # The switch can say "Today, 24 left", and a tap on that opens the app.
    says = f"{day}, (\\d+ alarms? from .*|no alarms|all alarms have gone off)"
    return until(f"{day} in the week", lambda: next((node for node in turn_to("Alarm week").iter("node") if re.fullmatch(says, words(node))), None))


def look_at_them(name):
    """Keeps a picture of each widget."""
    pictures = {}
    for widget in WIDGETS:
        turn_to(widget)
        # A film may be on, or the page may still be turning.
        time.sleep(4)
        pictures[widget] = picture_of(area_of(widget))
        pictures[widget].save(f"{name}-{short(widget)}")
    return pictures


def switch_on_each(monday):
    """What the alarms do is all the same to a widget. So each one has to switch them, and has to show it when another does."""
    for widget in WIDGETS:
        if widget == "Alarm week":
            continue
        place, area = spot_on(widget), area_of(widget)
        lit = sunlight(widget)
        watch(f"the {widget} goes off", place, area)
        first_ring(monday + DAY, f"a tap on the {widget} switches Monday off, and leaves Tuesday alone")
        make_sure("the sun is down", sunlight(widget) < lit - 20)
        make_sure("it says what a tap does now", re.fullmatch("Alarms for .*|.*Switch on", words(switch_on(widget))))
        watch(f"the {widget} goes on", place, area)
        first_ring(monday, "and back on")
        make_sure("the sun is up", abs(sunlight(widget) - lit) < 10)


def switch_on_days(monday):
    area = edges(turn_to("Alarm week"))
    watch("Tuesday goes off", middle(window("Tuesday")), area)
    tuesday = monday + DAY
    make_sure("only Tuesday is off", [at for at in rings() if at < tuesday + DAY] == [monday + 300 * i for i in range(25)] and tuesday + DAY in rings())
    say("a tap on Tuesday in the week switches off Tuesday and nothing else")
    watch("Tuesday goes on", middle(window("Tuesday")), area)
    make_sure("Tuesday is on again", tuesday in rings())
    make_sure("Saturday has no alarms", words(window("Saturday")) == "Saturday, no alarms")
    watch("Saturday goes on", middle(window("Saturday")), area)
    make_sure("Saturday has the usual ones", words(window("Saturday")) == "Saturday, 25 alarms from 6:00 AM")
    touch(middle(window("Saturday")))
    until("Saturday to be free again", lambda: words(window("Saturday")) == "Saturday, no alarms")
    first_ring(monday, "a tap on Saturday gives it the usual alarms, another one takes them away")


def change_your_mind(monday):
    """Taps again while a widget still shows the film that the first tap has started."""
    for widget in WIDGETS:
        spot = middle(window("Monday")) if widget == "Alarm week" else spot_on(widget)

        def comes_back(wait):
            touch(spot)
            until(f"the {widget} to go off", lambda: rings()[:1] == [monday + DAY], pause=0.1)
            # This phone needs a moment to show the film, and until then a second tap only says the same again.
            time.sleep(wait)
            touch(spot)
            time.sleep(8)
            back = rings()[:1] == [monday]
            if not back:
                touch(spot)
                time.sleep(8)
            return back

        make_sure(f"the {widget} comes back on", any(comes_back(wait) for wait in (0.3, 0.8, 1.3)))
        first_ring(monday, f"the {widget} can be switched back while it still moves")


def touch_them_by_accident(monday):
    for widget in ("Alarm dial", "Alarm week", "Alarm button"):
        for how, x, y, milliseconds in (("a quick swipe", -600, 0, 150), ("a slow one", -300, 0, 800), ("one up", -100, -500, 150), ("holding it", 0, 0, 1500)):
            go_home(widget)
            x_from, y_from = middle(window("Monday")) if widget == "Alarm week" else spot_on(widget)
            touch((x_from, y_from), hold=milliseconds, to=(max(5, x_from + x), max(5, y_from + y)))
            time.sleep(2)
            shell("input keyevent KEYCODE_BACK")
            time.sleep(1)
            first_ring(monday, f"{how} on the {widget} switches nothing")


def read_the_clocks():
    """Two of the widgets tell the time. Android moves them, and nothing that the app does may stop that."""
    def right():
        turn_to(widget)
        before = now()
        node = on_the_widget(part, widget)
        # A look at the screen takes seconds, and a minute can end meanwhile.
        moments = [time.gmtime(at) for at in (before, now())]
        shown = "nothing" if node is None else words(node)
        print(f"    From {' to '.join(time.strftime('%H:%M:%S', at) for at in moments)}, the {part} on the {widget}: {shown}", flush=True)
        return shown in [written(at) for at in moments]

    for part, widget, written in (
        ("time", "Alarm clock", lambda at: f"{at.tm_hour % 12 or 12}:{at.tm_min:02}"),
        ("date", "Alarm clock", lambda at: time.strftime("%A, %B ", at) + str(at.tm_mday)),
        ("hands", "Alarm dial", lambda at: time.strftime("%H:%M", at)),
    ):
        until(f"the {part} on the {widget} to be right", right, 60)
    say("the clock and the dial tell the right time")


def start_the_home_screen_again():
    go_home()
    before = look_at_them("before")
    launcher = re.search(r"\{\S+ \S+ ([\w.]+)/", on_top()).group(1)
    shell(f"kill -9 $(pidof {launcher})")
    time.sleep(3)
    go_home()
    after = look_at_them("after")
    for kind, picture in before.items():
        # It measures its room anew, and gives each of them a few pixels more or less.
        now_seen = after[kind].stretched(picture.width, len(picture.rows))
        make_sure(f"{kind} looks as it did", difference(picture, now_seen) < 50)
    say("after the home screen has started again, all of them look as they did")


def a_morning_with_them(monday):
    choose_volume()
    # Each of them stops one alarm, and then says that somebody is up. The one after that asks.
    following = monday
    for widget in [widget for widget in WIDGETS if widget not in ("Alarm switch", "Alarm week")]:
        wake_up(0, *clock(following))
        go_home(widget)
        spot = spot_on(widget, says="(.* )?Stop")
        if following == monday:
            look_at_them("ringing")
            turn_to(widget)
        touch(spot)
        touch(spot)
        until_silence()
        first_ring(following + 300, f"tapping the {widget} twice while an alarm rings leaves the next one on")
        time.sleep(3)
        go_home(widget)
        spot = spot_on(widget, says="(.* )?I'm up")
        following = when_it_asks()
        touch(spot)
        first_ring(following, f"\"I'm up\" on the {widget} makes it quiet for ten minutes")
    go_home("Alarm week")
    look_at_them("quiet")
    touch(middle(window("Today")))
    time.sleep(2)
    first_ring(following, "a tap on today in the week does not make it any longer")
    go_home("Alarm week")
    touch(middle(window("Tuesday")))
    until("Tuesday to be off", lambda: monday + DAY not in rings())
    first_ring(following, "tomorrow can be switched meanwhile, and today does not suffer from it")
    touch(middle(window("Tuesday")))
    until("Tuesday to be on", lambda: monday + DAY in rings())
    wait_for_the_question(0, *clock(following))
    tap("Yes, I'm up", hold=1500)
    until_silence()
    first_ring(monday + DAY, "then an alarm asks, and a long yes ends the morning")
    travel(1, 0, 1)
    go_home("Alarm week")
    make_sure("today is Tuesday", words(window("Today")) == "Today, 25 alarms from 6:00 AM")
    make_sure("the week ends with Monday", words(window("Monday")) == "Monday, 25 alarms from 6:00 AM")
    say("after midnight the week begins with the new day")
    read_the_clocks()
    look_at_them("a-day-later")


# The way from the last version to this one


def come_from_the_last_version(folder, monday):
    # What was the sun until 1.3 is the dial from then on.
    old_ones = ["Alarm switch", "Alarm (sun|dial)", "Alarm week"]
    open_page("Widgets")
    for widget in old_ones:
        add_from_the_page(widget)
    open_page("Settings")
    until("the settings", lambda: find("Back"))
    go_home("Alarm switch")
    time.sleep(4)
    shot("1-before")
    places = {widget: area_of(widget) for widget in old_ones}
    with published(folder) as newer:
        make_sure("it is older", version() < newer["code"])
        look_for_updates()
        until("the new version", lambda: version() == newer["code"], 90, 3)
    first_ring(monday, f"it updates itself to {newer['name']} while the phone shows the home screen, and Monday is still set")
    time.sleep(4)
    shot("2-after")
    make_sure("the widgets are where they were", {widget: area_of(widget) for widget in old_ones} == places)
    for widget in old_ones[:2]:
        spot, lit = spot_on(widget), sunlight(widget)
        touch(spot)
        first_ring(monday + DAY, f"the {short(widget)} from before the update switches Monday off")
        until("the sun to go down", lambda: sunlight(widget) < lit - 20, 10)
        time.sleep(4)
        watch(f"the old {short(widget)} goes on", spot, places[widget])
        first_ring(monday, "and on, and it moves like a new one")
    touch(middle(window("Monday")))
    first_ring(monday + DAY, "so does the week from before the update")
    touch(middle(window("Monday")))
    first_ring(monday, "and Monday is on again")
    left = main_screen()
    shot("3-opened-again")
    say(f"the settings were open in the old version, and the new one opens {'with them, and Back leads to' if left else 'on'} its main page")
    go_home()
    offered = shell("dumpsys appwidget")
    every = [f"{name}Widget" for name in ("Switch", "Sunrise", "Clock", "Sun", "Week", "Button")]
    make_sure("Android knows the new widgets", all(f"{APP}/.widget.{name}" in offered or f"{APP}/{APP}.widget.{name}" in offered for name in every))
    choose_volume()
    wake_up(0, 6, 0)
    tap("Stop")
    until_silence()
    first_ring(monday + 300, "the morning after, it rings, and 6:05 is next")
    wake_up(0, 6, 5)
    tap("Stop")
    until_silence()
    first_ring(monday + 600, "so does that, and 6:10 is next")


def install_it_now(apk, folder, allow_first):
    """Taps the button for it instead of waiting. Android has to be asked for that once, before or on the way."""
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME")
    monday = set_the_alarms(apk)

    def allowed():
        return ": allow" in shell(f"appops get {APP} REQUEST_INSTALL_PACKAGES")

    def always_allow():
        # Android's own page misses a tap while it is still sliding in. Whoever sees that taps once more.
        if allowed():
            return True
        button = find("Always allow")
        if button is not None:
            touch(middle(button))

    def installed():
        # If Android had to ask, it may want to hear it once more.
        button = None if allow_first else find("Update|Install")
        if button is not None:
            shot("5-question-again")
            touch(middle(button))
        return version() == newer["code"]

    with published(folder) as newer:
        shell(f"appops set {APP} REQUEST_INSTALL_PACKAGES default; input keyevent KEYCODE_HOME; sleep 1")
        # It looks for a newer version whenever somebody opens it.
        shell(f"am start -W -n {APP}/.ui.MainActivity")
        until("word of the newer version", lambda: find(f"Version {newer['name']} is ready"), 60)
        shot("3-ready")
        if allow_first:
            follow_the_hint("Allow")
            until("Android to allow it", always_allow)
            shot("4-allowed")
            shell("input keyevent KEYCODE_BACK")
            until("the app again", lambda: APP in on_top())
            main_screen()
        tap("Install now", scroll=True)
        if not allow_first:
            until("Android's question", lambda: find("Allow Alarm Switch to install apps\\?"), 60)
            shot("5-question")
            until("Android to allow it", always_allow)
        until("the new version", installed, 90, 3)
    older = json.loads((apk.parent / "latest.json").read_text())["name"]
    way = "" if allow_first else ", with Android asking on the way,"
    first_ring(monday, f"a tap on Install now{way} leads from {older} to {newer['name']}, and Monday is still set")
    make_sure("from now on it may update itself", allowed())

    open_page("Settings")
    until("its number in the settings", lambda: find(f"Version {newer['name']}"))
    shot("6-settings")
    say("and the settings say so")


# Back to bed


def back_to_bed(monday):
    """Somebody is up at six and has switched off the rest. Then they get tired again."""
    wake_up(0, 6, 0)
    tap("Stop")
    main_screen()
    tap("Alarms for today")
    until("the question", lambda: find("Are you up\\?"))
    shot("1-question")
    tap("Yes, I'm up")
    first_ring(monday + 600, "the switch in the app also makes it quiet until 6:10 first")
    until("the main screen to say so", lambda: find("At 6:10 it asks if you're really up\\."))
    shot("1-quiet")
    tap("Alarms for today")
    until("the other question", lambda: find("Switch off the other 23\\?"))
    tap("Yes, I'm up")
    first_ring(monday + DAY, "whoever says so twice has the rest of Monday switched off")
    until("the main screen to say so", lambda: find("Off\\. Back tomorrow at 6:00 AM"))
    shot("1-up")
    tap("Change time")
    until("the times to choose from", lambda: find("First alarm today"))
    # They are still sliding in.
    time.sleep(1)
    shot("2-from-when")
    tap("7:00 AM")
    first_ring(monday + 3600, "two taps in the app, and Monday goes on at seven")
    make_sure("every five minutes", rings()[1:3] == [monday + 3900, monday + 4200])
    until("the main screen to say so", lambda: find("Only today\\. Usually 6:00 AM"))
    shot("3-from-seven")
    go_home()
    until("the widget to say so", lambda: find("7:00 to 8:00 AM"))
    until("the sun to come up on it", lambda: sunlight("Alarm switch") > 100, 10)
    shot("4-widget")


def sleep_longer(monday):
    """Nobody has to open the app for it, as the alarm screen offers the same after Stop."""
    choose_volume()
    wake_up(0, 7, 0)
    stop = tap("Stop")
    longer = tap("Sleep longer")
    until("the times to choose from", lambda: find("Sleep until"))
    touch(longer)
    touch(stop)
    until_silence()
    first_ring(monday + 3900, "at seven it rings, and touching the same two places again changes nothing")
    shot("5-until-when")
    tap("7:30 AM")
    until("the answer", lambda: find("Rings again at 7:30 AM"))
    first_ring(monday + 5400, "two taps on the alarm screen, and it stays quiet until half past")
    until("the notification to say the same", lambda: "Next alarm at 7:30 AM" in shell("dumpsys notification --noredact"))
    until("the alarm screen to go away", lambda: "RingActivity" not in on_top(), 30)

    wake_up(0, 7, 30)
    tap("Stop")
    tap("Sleep longer")
    tap("8:00 AM")
    first_ring(monday + 7200, "at half past it rings, and can wait once more")
    wake_up(0, 8, 0)
    tap("Stop")
    until("it to say that nothing is left", lambda: find("That was the last one"))
    first_ring(monday + DAY, "at eight it rings for the last time, and Tuesday starts at six as ever")


def start_later_tomorrow(tuesday):
    travel(0, 21, 30)
    main_screen()
    tap("Change time")
    until("the times to choose from", lambda: find("First alarm tomorrow"))
    tap("Another time")
    tap("7 o'clock")
    tap("45 minutes")
    time.sleep(1)
    shot("6-another-time")
    tap("Set")
    first_ring(tuesday + 6300, "in the evening, any time can be picked for the next morning")
    until("the main screen to say so", lambda: find("Only tomorrow\\. Usually 6:00 AM"))
    tap("Change time")
    tap("6:00 AM")
    first_ring(tuesday, "and two taps bring back the usual one")


def the_record_has_all_of_it():
    read_the_record("Today: 4 alarms rang, 6:00 to 8:00 AM\\.")
    lines = [text for _, text in recorded()]
    print(*(f"    {line}" for line in lines), sep="\n", flush=True)
    for line in (
        "\"I'm up\" in the app, quiet until 6:10 AM.",
        "23 alarms switched off in the app: 6:10 to 8:00 AM.",
        "13 alarms switched on in the app: 7:00 to 8:00 AM.",
        "5 alarms switched off on the alarm screen: 7:05 to 7:25 AM.",
        "5 alarms switched off on the alarm screen: 7:35 to 7:55 AM.",
        "21 alarms switched off in the app: tomorrow, 6:00 to 7:40 AM.",
        "21 alarms switched on in the app: tomorrow, 6:00 to 7:40 AM.",
    ):
        make_sure(f"the record says: {line}", line in lines)
    say("the record has all of it")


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
    until_it_is_loud("6:05 AM alarm")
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
    until_it_is_loud(name)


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
        if i == 24:
            # After its 20 seconds, the last one is as loud as it gets.
            time.sleep(25)
            shot("the-last-one")
            spare_the_eyes()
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


def close_the_app(monday):
    """What people do to be rid of an app, on purpose or by mistake. It must not cost them a single alarm."""
    def known():
        return re.search(rf"\* Recent #\d+: Task\{{[^\n]*:{APP}\b", shell("dumpsys activity recents")) is not None

    def press_ok():
        tap("OK")
        until("the alarm screen to go away", lambda: "RingActivity" not in on_top())

    def swipe_it_away():
        open_app()
        until("the app in the phone's list of recent ones", known)
        shell("input keyevent KEYCODE_APP_SWITCH")
        time.sleep(3)
        shot(f"recent-{minute}")

        def gone():
            if not known():
                return True
            # Almost all the way up, and slowly. This phone hears of only a few places on the way, and with a short
            # and quick one the last of them is often not far enough up.
            shell("input swipe 540 1780 540 40 1000; sleep 2")

        until("it to be gone from there", gone)

    def stop_it():
        # What the button Stop does in the phone's list of active apps.
        shell(f"am stop-app {APP}")
        until("it to run no longer", lambda: not shell(f"pidof {APP}"))

    def ring():
        shell("input keyevent KEYCODE_SLEEP")
        travel(0, 6, minute - 1, 50)
        until_it_rings(f"6:{minute} AM alarm", 60)

    minute = 20
    for what, close, stopped in (
        ("Stop and OK", press_ok, True),
        ("swiping the app away while an alarm rings", swipe_it_away, False),
        ("swiping it away between two alarms", swipe_it_away, True),
        ("Stop in the list of active apps while an alarm rings", stop_it, False),
        ("the same between two alarms", stop_it, True),
    ):
        ring()
        if stopped:
            tap("Stop")
            until_silence()
        close()
        minute += 5
        first_ring(monday + 60 * minute, f"after {what}, 6:{minute} is still on")
    ring()
    tap("Stop")
    until_silence()
    first_ring(monday + 60 * minute + 300, "each of them rings all the same")


def no_crashes():
    make_sure("the app never crashes", f"Process: {APP}" not in shell("logcat -d -b crash"))
    failures = [event for event in json.loads(shell(f"cat /data/user_de/0/{APP}/files/record.json")) if event["what"] == "FAILED"]
    make_sure(f"nothing in it fails: {failures}", not failures)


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


def later(apk, monday, newer):
    add_the_widget()
    back_to_bed(monday)
    sleep_longer(monday)
    start_later_tomorrow(monday + DAY)
    the_record_has_all_of_it()
    install_it_now(apk, newer, allow_first=True)
    install_it_now(apk, newer, allow_first=False)


def an_empty_place():
    """Where there is nothing on this page of the home screen, if there is such a place."""
    taken = [edges(node) for node in nodes() if words(node)]
    taken = [(left - 40, top - 40, right + 40, bottom + 40) for left, top, right, bottom in taken if bottom - top < 1200]
    places = [(x, y) for y in range(400, 1800, 50) for x in range(140, 1000, 80)]
    return next(((x, y) for x, y in places if not any(left < x < right and top < y < bottom for left, top, right, bottom in taken)), None)


def look_at_the_list():
    """The other way to get a widget is the phone's own list, which opens with a finger on an empty place."""
    def place():
        for widget in reversed(WIDGETS):
            turn_to(widget)
            if (empty := an_empty_place()) is not None:
                return empty

    touch(until("an empty place", place, 60), hold=1200)
    tap("Widgets")
    tap("Browse")
    tap("Alarm Switch", scroll=True)
    # The phone puts the wide ones first, so they do not come in the order in which the app has them.
    missing = list(WIDGETS)

    def look():
        time.sleep(1)
        there = {words(node) for node in nodes()}
        seen = [kind for kind in missing if kind in there]
        if seen:
            shot("list-" + "-".join(map(short, seen)))
        for kind in seen:
            missing.remove(kind)
        if missing:
            shell("input swipe 540 1700 540 1300 400")
        return not missing

    try:
        until("all of them in the list", look, 90)
    finally:
        print("    Not in the list:", ", ".join(missing) or "none", flush=True)
    say("the phone's own list of widgets has all of them")
    go_home()


def widgets(monday, _):
    read_the_clock("the main screen")
    open_page("Widgets")
    everything = 0, 0, *map(int, re.findall(r"\d+", shell("wm size"))[-2:])
    for i in range(4):
        time.sleep(1)
        picture_of(everything).save(f"page-{i}")
    time.sleep(4)
    shot("page")
    read_the_clock("the page of widgets")
    tap("Back")
    until("the page before it", lambda: find("Your alarms"))
    read_the_clock("the page behind More")
    tap("Widgets", scroll=True)
    for kind in WIDGETS:
        add_from_the_page(kind)
    say("the home screen opens with each new widget, and has all of them")
    go_home("Alarm switch")
    tap("6:00 to 8:00 AM")
    until("the main page", lambda: find("Change time"))
    say("a tap on a widget opens the app on its main page, wherever it was left")
    go_home()
    time.sleep(3)
    shot("home-screen")
    read_the_clocks()
    switch_on_each(monday)
    switch_on_days(monday)
    change_your_mind(monday)
    touch_them_by_accident(monday)
    start_the_home_screen_again()
    look_at_the_list()
    a_morning_with_them(monday)


def update(apk, monday, newer):
    come_from_the_last_version(newer, monday)
    install_it_now(apk, newer, allow_first=True)
    install_it_now(apk, newer, allow_first=False)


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
    close_the_app(monday)
    read_the_record("Rang for .*, stopped on the alarm screen\\.", "The app crashed\\. .*shell-induced crash.*")


def main():
    part, this, newer = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
    prepare()
    apk = this / "alarm-switch.apk"
    monday = set_the_alarms(apk)
    parts = {"day": day, "touches": touches, "later": functools.partial(later, apk), "widgets": widgets,
             "update": functools.partial(update, apk), "morning": morning, "sleep": sleep, "real": real}
    parts[part](monday, newer)
    no_crashes()
    say("nothing crashed")


if __name__ == "__main__":
    main()
