# Alarm Switch

One switch for a whole morning of alarms, on the home screen of an Android phone.

You say when to wake up once, for example 6:00 to 8:00 every 5 minutes on weekdays. From then on
the alarms set themselves, each one a little louder than the one before. A widget turns all of them
off or on with one tap, and off means the next morning only, so nobody has to remember to turn them
back on. A single morning can also start later, even after its first alarm has rung: that takes two
taps in the app, or two on the alarm screen after Stop. And whoever says "I'm up" is asked once more
ten minutes later, because people say that in their sleep.

It needs Android 14 or newer and was made for a Pixel 10 Pro on Android 17. It has nothing to do
with the rest of this repository, and nothing outside this folder and
[its workflow](../.github/workflows/alarm-switch.yml) belongs to it.

## On the home screen

There are six widgets. The app offers them on a page of its own, and the home screen has them in
its list.

- **Alarm switch** says when the alarms ring, and switches all of them.
- **Alarm sunrise** is the same, but two rows high, with a time that can be read across the room.
- **Alarm clock** tells the time, and has the switch below it.
- **Alarm dial** is a clock with a mark for each alarm, where the hour hand is when it rings. A tap
  switches all of them.
- **Alarm week** has a window for each of the next seven days, lit if its alarms are on. A tap
  switches that day and no other.
- **Alarm button** is the smallest: a sun or a moon to tap.

All of them are windows onto the same sky, and so are the app's main page and its icon. The sun is up
while the alarms are on, and when they are off it is night. There are six colours of light to choose
from, and one made from the wallpaper.

From Android 16 on the widgets move whenever something changes, unless animations are switched off in
the phone's settings.

## Installing it

1. On the phone, open [alarm-switch.apk](https://github.com/anoop-singh02/hardened-Cloud-Resume-Challenge/raw/main/alarm-switch/published/alarm-switch.apk).
2. Android asks whether the browser may install apps. Allow it, go back and tap Install.
3. Open the app, set the times, and tap More as long as there is a dot on it. It says what is left
   to do. That includes letting the app update itself.

Android does not let any app switch another app's alarms on or off. That is why this one has alarms
of its own, and why the old ones in the Clock app have to be switched off once.

## Changing it

Phones that have the app update themselves. To send them a new version:

1. Make the change.
2. Add an entry on top of [CHANGES.md](CHANGES.md) with a higher number. The phone shows its text
   after updating, so write it for the person holding it.
3. Open a pull request. Its workflow tests the version and uses it on a real Android 17.
4. Once that has passed, run `./publish.sh ALARM_SWITCH_KEY.txt`. It signs the version and puts it
   into `published/`. Commit that too, and merge.

Each phone looks into `published/` on `main` every six hours and whenever the app is opened. It
installs the new version by itself once no alarm is near and nobody is using the app. The workflow
makes sure that what lies there was made from the source next to it.

### The signing key

Android only replaces an app with a version signed by the same key. `ALARM_SWITCH_KEY.txt` is that
key: a PKCS #12 file as Base64 text. It must never get into this repository. If it is lost, phones
have to delete the app and install it anew. If somebody else gets it and can also write to this
repository, they can send phones an app of their own.

## How it is built

- `core/` decides what rings and when. It is plain Kotlin and knows nothing about Android.
- `app/` is everything that touches the phone: the alarms, the sound, the widgets, the screens and
  the updates.
- `./gradlew test` runs the tests for both and draws every screen and widget to
  `app/build/pictures`.
- `phone-test.py` uses the app on a running emulator, the way its owner does, and touches things
  the way a sleepy one does.
- `tools/` makes the logo and the three alarm sounds.

Everything with a sun in it is drawn by code, in `Sky.kt` and `Dial.kt`. They draw on a `Paper`, which
is either a picture or a film, so both look the same. When the icon or the pictures in the home
screen's list no longer match what the code draws, a test fails and says where the new ones are.

Each layout of a widget has two classes. Its `Drawing` says how it looks and what a tap does. Its
`Film` leads from how it looked before to how it looks now. That is a
[Remote Compose](https://developer.android.com/jetpack/androidx/releases/compose-remote) document,
which the home screen plays by itself while the app sleeps. Three seconds later the plain drawing
takes its place. So a film can fail and nothing is lost: not a tap, not an alarm, not even the
picture. And before anybody sees one, the app plays them to itself. If they come out wrong on this
phone, its widgets stand still.

Five rules hold everywhere:

- The switch changes exactly the alarms it shows, never others.
- An alarm that is set rings: after a restart, before the phone is unlocked, with the alarm volume
  turned down, or with its sound file gone.
- Nothing that somebody does half asleep ends a morning. Whoever stops the first alarm may touch the
  same place twice, or say "I'm up" and sleep on. So "I'm up" only makes it quiet for about ten
  minutes. Then the next alarm rings and asks, and only a long yes there switches off the rest. Without
  an answer, all of them ring. Whoever is wide awake can end it sooner, with the switch in the app and
  two yeses. In the three hours before the first alarm, every switch asks first.
- The alarm screen is dark and leaves the brightness to the phone, however loud the alarm has got. It
  is the first thing somebody sees who was asleep a moment ago.
- The main page has the next alarms, the switch, and two buttons. What not every day needs is behind
  More.

The app also keeps a record of what rang and of who switched off what, where and when. Its page
"What happened" is the first place to look if somebody overslept.
