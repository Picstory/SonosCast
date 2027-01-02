# SonosCast

**Your Android phone's audio, on your Sonos speaker.**

Play music in any app on your phone (including the Brave browser) and hear it
on a Sonos One or another UPnP/DLNA speaker over Wi-Fi. No Sonos app needed.

This is a fork of
[SpeakerCast](https://github.com/danielseisenbacher/SpeakerCast) by
danielseisenbacher (MIT License, see [LICENSE](LICENSE)), with stability and
security improvements. A Korean manual is in [README-KO.md](README-KO.md).

## How to use

1. Download the latest APK from the
   [Releases page](https://github.com/Picstory/SonosCast/releases/latest)
   and install it on your phone. You may need to allow installing apps from
   unknown sources.
2. Make sure your phone and speaker are on the same Wi-Fi network. Turn off
   any VPN.
3. Open the app. It finds speakers automatically and selects a Sonos One if
   one is present.
4. Start playing music (for example in Brave), then tap the big button in
   the app.
5. Android asks for screen-capture permission ("Start recording or casting").
   Allow **entire screen**. The app captures audio only, never the screen.
   Android shows this prompt every time; that is an Android policy.
6. Connecting can take up to about 10 seconds. After that, your phone's
   volume buttons control the speaker volume (see the one-time setup below
   so this also works inside the app that is playing the music).
7. Tap the big button again, or the stop button in the notification, to stop.

Tip: add the Quick Settings tile to start and stop with one tap, without
opening the app. The app version is shown at the bottom of the main screen.

## Volume buttons in every app (one-time phone setup)

While music is playing in another app (for example Brave), Android normally
gives the volume buttons to that app, so they would change the phone volume
instead of the speaker volume. To make the buttons control the speaker in
every app, enable SonosCast's accessibility service once:

1. Open SonosCast and tap **Enable** on the card at the bottom of the main
   screen, or go to **Settings → Accessibility → Installed apps →
   SonosCast volume keys** and turn it on.
2. Because the app is installed from an APK (sideloaded), Android may block
   this at first ("Restricted setting" / "App was denied access"). If so, go
   to **Settings → Apps → SonosCast → ⋮ (top right) → Allow restricted
   settings**, allow it, then repeat step 1.

The accessibility service only intercepts the volume-up and volume-down keys
while you are casting, and sends them to the speaker. It does not read your
screen content (`canRetrieveWindowContent` is off), and when you are not
casting the volume buttons behave normally.

While casting, pressing a volume button shows a small indicator at the top
of the screen with the speaker name and volume percentage, which disappears
after about 1.5 seconds.

If you skip this setup, the app still works, but inside the app that is
playing the music the volume buttons will change the phone volume instead of
the speaker volume. You can still adjust the speaker volume with the slider
in SonosCast or its notification.

## Good to know

- There is about 1-2 seconds of delay, so this is great for music but not for
  lip-syncing video.
- Some apps block audio capture. If so, nothing will play on the speaker.
- While casting, the phone speaker is muted automatically and restored when
  you stop.
- Phone calls and notification sounds may also be cast.
- Audio is streamed as lossless WAV PCM at 48 kHz. Nothing leaves your local
  network: no external servers, no ads, no tracking.

## Notifications look hidden while casting (Android 15+)

On Android 15 and newer, while SonosCast is casting, other apps'
notifications in the notification shade show only their title — the body
text is hidden and the **Clear** button disappears. This is not an app bug:
it is Android's screen-share protection, which hides notification contents
while a screen capture/sharing session is active (to keep one-time codes
from leaking). Capturing other apps' audio requires the screen-capture
permission, so Android treats casting as screen sharing even though
SonosCast never captures the screen. Everything returns to normal when you
stop casting.

SonosCast's own notification is marked public, so its text and
Vol −/Vol +/Stop buttons stay visible while casting.

If you want notification contents to stay visible while casting, you can
turn the protection off in Developer options:

1. Enable Developer options: **Settings → About phone → Software
   information**, then tap **Build number** seven times.
2. In **Settings → Developer options**, turn on
   **Disable screen share protections**.

Trade-off: this also disables the protection during real screen sharing, so
notification contents (including one-time codes) would be visible to anyone
watching your shared screen.

## If installation is blocked (Advanced Protection)

If any Google account on the phone is enrolled in Google's Advanced
Protection Program, direct APK installation is blocked ("App blocked by
Advanced Protection"), even if the other accounts are not enrolled.

Options:

1. Temporarily remove the enrolled account from the phone
   (Settings → Accounts and backup → Manage accounts → remove that account),
   force-stop the Google Play Store, install the APK, then add the account
   back. Installed apps are not removed.
2. Or install from a computer with ADB, which Advanced Protection allows:

   ```bash
   adb install sonoscast-1.16.apk
   ```

## If the sound keeps dropping

- Confirm the phone and speaker share the same Wi-Fi network and no VPN is on.
- Distance and walls between the router, speaker, and phone cause dropouts.
  The 5 GHz band is usually more stable.
- Since version 1.1 the app pre-buffers 1 second of audio and sends larger
  chunks, which absorbs brief Wi-Fi hiccups at the cost of about 1 extra
  second of delay.

## What this fork changed

- App name "SonosCast", package `app.speakercast.ko` so it can sit next to
  the original app
- Auto-selects a Sonos One on first launch
- Per-session token on the stream URL, so other devices on the LAN cannot
  pull your phone's audio (the original had no token)
- 48 kHz capture (matches the Android mixer rate, avoids resampling)
- Stability: 100 ms chunks, larger socket/queue buffers, 1-second
  pre-buffer, faster watchdog that restarts dead connections
- Microphone-type foreground service (in addition to mediaProjection), so
  capture does not go silent when the recents screen, notification shade, or
  another app comes to the front (fixed in 1.2)
- A silent looping audio track keeps the app recognized as an active player,
  so the phone's volume buttons control the speaker volume even while
  another app is in front (fixed in 1.7)
- Version 1.11: volume buttons now work in every app, including inside the
  app that is playing the music. An optional accessibility service
  intercepts the volume keys only while casting (it never reads screen
  content), a small overlay at the top of the screen shows the speaker name
  and volume percentage, the speaker is also registered as a MediaRoute2
  routing session, and the app version is shown at the bottom of the main
  screen. See "Volume buttons in every app" above for the one-time phone
  setup.
- Version 1.12: in-app update check. The app checks GitHub Releases once
  a day when it starts; tap the version at the bottom of the main screen
  to check right away. When a newer version exists, an update card with a
  Download button appears (the APK downloads in your browser; install it
  over the current version).
- Version 1.14: notification fixes. Removed a once-a-second media-session
  toggle loop, marked SonosCast's own notification public with body text so
  it stays readable while casting, and stopped re-posting the notification
  when nothing changed. Note that on Android 15+ the system still hides
  other apps' notification contents while casting — see "Notifications look
  hidden while casting" above.
- Version 1.16: the volume overlay now updates on the lock screen too.
  Previously the percentage shown at the top stayed frozen while the
  phone was locked and only caught up after unlocking, even though the
  speaker volume itself changed. The overlay is redrawn on every key
  press, and while locked the casting notification also mirrors the
  current volume.

## Feedback and support

- Questions, ideas, and general feedback:
  [Discussions](https://github.com/Picstory/SonosCast/discussions)
- Bugs: [Issues](https://github.com/Picstory/SonosCast/issues) — please
  include your phone model, Android version, SonosCast version (shown at the
  bottom of the app), and speaker model.

## Build it yourself

```bash
./gradlew assembleDebug
```

For a signed release build, provide your keystore through environment
variables:

```bash
export SIGNING_KEYSTORE=/path/to/keystore
export SIGNING_STORE_PASSWORD=...
export SIGNING_KEY_ALIAS=...
export SIGNING_KEY_PASSWORD=...
./gradlew assembleRelease
```

Requires Android 10 or newer.

## License

MIT, same as the original project. See [LICENSE](LICENSE).
