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
   volume buttons control the speaker volume.
7. Tap the big button again, or the stop button in the notification, to stop.

Tip: add the Quick Settings tile to start and stop with one tap, without
opening the app.

## Good to know

- There is about 1-2 seconds of delay, so this is great for music but not for
  lip-syncing video.
- Some apps block audio capture. If so, nothing will play on the speaker.
- While casting, the phone speaker is muted automatically and restored when
  you stop.
- Phone calls and notification sounds may also be cast.
- Audio is streamed as lossless WAV PCM at 48 kHz. Nothing leaves your local
  network: no external servers, no ads, no tracking.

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
   adb install sonoscast-1.7.apk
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
