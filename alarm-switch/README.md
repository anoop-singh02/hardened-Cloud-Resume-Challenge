# Alarm Switch

One switch for a whole morning of alarms, on the home screen of an Android phone.

You say when to wake up once, for example 6:00 to 8:00 every 5 minutes on weekdays. From then on
the alarms set themselves, each one a little louder than the one before. The widget turns all of
them off or on with one tap, and off means the next morning only, so nobody has to remember to turn
them back on.

It needs Android 14 or newer and was made for a Pixel 10 Pro on Android 17. It has nothing to do
with the rest of this repository, and nothing outside this folder and
[its workflow](../.github/workflows/alarm-switch.yml) belongs to it.

## Installing it

1. On the phone, open the [release page](https://github.com/anoop-singh02/hardened-Cloud-Resume-Challenge/releases/tag/alarm-switch)
   and tap `alarm-switch.apk`.
2. Android asks whether the browser may install apps. Allow it, go back and tap Install.
3. Open the app, set the times, and follow the cards on its main screen. One of them lets the app
   update itself.

Android does not let any app switch another app's alarms on or off. That is why this one has alarms
of its own, and why the old ones in the Clock app have to be switched off once.

## Changing it

Phones that have the app update themselves. To send them a new version:

1. Make the change.
2. Add an entry on top of [CHANGES.md](CHANGES.md) with a higher number. The phone shows its text
   after updating, so write it for the person holding it.
3. Merge to `main`.

The workflow then tests the version and uses it on a real Android 17. Once it has passed on `main`,
publish it:

    ./publish.sh ALARM_SWITCH_KEY.txt

That signs the version and puts it on the release page. Each phone looks there every six hours and
whenever the app is opened. It installs the new version by itself once no alarm is near and nobody
is using the app.

### The signing key

Android only replaces an app with a version signed by the same key. `ALARM_SWITCH_KEY.txt` is that
key: a PKCS #12 file as Base64 text. It must never get into this repository. If it is lost, phones
have to delete the app and install it anew. If somebody else gets it and can also write to this
repository, they can send phones an app of their own.

If the repository has the text as a secret named `ALARM_SWITCH_KEY`, the workflow publishes every
new version by itself.

## How it is built

- `core/` decides what rings and when. It is plain Kotlin and knows nothing about Android.
- `app/` is everything that touches the phone: the alarms, the sound, the widget, the screens and
  the updates.
- `./gradlew test` runs the tests for both and draws every screen and widget to
  `app/build/pictures`.
- `phone-test.py` uses the app on a running emulator, the way its owner does, and touches things
  the way a sleepy one does.
- `tools/` makes the logo, the switch and the three alarm sounds.

Three rules hold everywhere:

- The switch changes exactly the alarms it shows, never others.
- An alarm that is set rings: after a restart, before the phone is unlocked, with the alarm volume
  turned down, or with its sound file gone.
- Once a morning has begun, nothing switches off the rest of it without asking. Whoever stops the
  first alarm is half asleep, and may touch the same place twice.

The app also keeps a record of what rang and of who switched off what, where and when. Its page
"What happened" is the first place to look if somebody overslept.
