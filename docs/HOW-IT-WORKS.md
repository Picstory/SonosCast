# How SonosCast works

SonosCast (a fork of SpeakerCast) captures what other apps play, serves it from a tiny web server on the phone, and asks the speaker over UPnP to play that stream.

```
Other apps' audio ──► AudioPlaybackCapture (needs MediaProjection = the "screen sharing" consent)
                  ──► 48 kHz / 16-bit stereo PCM
                  ──► HTTP server on the phone:  http://<phone-ip>:<port>/stream.wav?token=<session-token>
Speaker  ◄── UPnP AVTransport: SetAVTransportURI + Play (SOAP) ── SonosCast
Speaker  ──► HTTP GET /stream.wav?token=…   (endless WAV stream, token required)
```

## Building blocks

| Part | What it does | Code |
|---|---|---|
| Discovery | SSDP M-SEARCH for `MediaRenderer:1` and `ZonePlayer:1`, then reads each device description | [`upnp/SsdpDiscovery.kt`](../app/src/main/java/at/seisi/simpleaudiostream/upnp/SsdpDiscovery.kt), [`upnp/DeviceDescription.kt`](../app/src/main/java/at/seisi/simpleaudiostream/upnp/DeviceDescription.kt) |
| Control | Plain SOAP calls: `SetAVTransportURI`, `Play`, `Stop`, `GetTransportInfo`, `GetMediaInfo`, `Get/SetVolume`. No UPnP library. | [`upnp/UpnpControl.kt`](../app/src/main/java/at/seisi/simpleaudiostream/upnp/UpnpControl.kt) |
| Capture | `AudioRecord` with `AudioPlaybackCaptureConfiguration` (media, game and unknown usages) | [`audio/CaptureEngine.kt`](../app/src/main/java/at/seisi/simpleaudiostream/audio/CaptureEngine.kt) |
| Stream | Raw-socket HTTP server serving an endless WAV (sizes set to `0xFFFFFFFF`) | [`stream/StreamServer.kt`](../app/src/main/java/at/seisi/simpleaudiostream/stream/StreamServer.kt) |
| Session | Foreground service (`mediaProjection|microphone`, so capture does not go silent on app switch) with wake and Wi-Fi locks, auto-reconnect watchdog, volume keys | [`CastService.kt`](../app/src/main/java/at/seisi/simpleaudiostream/CastService.kt) |
| One-tap start | Quick Settings tile, then a transparent activity that shows the consent prompt | [`CastTileService.kt`](../app/src/main/java/at/seisi/simpleaudiostream/CastTileService.kt), [`ConsentActivity.kt`](../app/src/main/java/at/seisi/simpleaudiostream/ConsentActivity.kt) |
| Volume keys everywhere | Optional accessibility service that intercepts volume up/down only while casting and shows a volume overlay; never reads screen content | [`VolumeKeyAccessibilityService.kt`](../app/src/main/java/at/seisi/simpleaudiostream/VolumeKeyAccessibilityService.kt) |
| Routing session | Publishes the speaker as a MediaRoute2 route/session so Android treats it as an external output | [`SonosRouteProviderService.kt`](../app/src/main/java/at/seisi/simpleaudiostream/SonosRouteProviderService.kt), [`SonosRouteState.kt`](../app/src/main/java/at/seisi/simpleaudiostream/SonosRouteState.kt) |

## Details worth knowing

- **Capture ignores the phone's volume.** The audio is captured before the phone's volume is applied. SonosCast therefore sets the phone's media volume to 0 when casting starts and restores it afterwards. The speaker still gets full-level audio.
- **Volume keys.** Three layers, because Android gives the volume keys to the foreground app that is playing audio: (1) a remote-playback `MediaSession` plus a silent looping `AudioTrack` (capture-excluded, volume 0) so SonosCast counts as an active player (1.7); (2) a MediaRoute2 provider that publishes the speaker as an external routing session (1.11); (3) an optional accessibility service that intercepts volume up/down only while casting, which is what makes the keys reach the speaker even inside the app playing the music (1.11). The accessibility service has `canRetrieveWindowContent=false` and never reads the screen; when not casting, keys pass through untouched. Because intercepted keys show no system volume panel, the service draws its own small overlay (speaker name, volume %, bar) at the top of the screen for about 1.5 s using an accessibility overlay window, so no "draw over other apps" permission is needed. Sideloaded apps must first be allowed under **Settings → Apps → SonosCast → ⋮ → Allow restricted settings** before the accessibility service can be enabled; the main screen shows an Enable card while it is off and the app version at the bottom. On the lock screen the overlay content did not refresh until unlock (fixed in 1.16): the overlay view is now recreated with `FLAG_SHOW_WHEN_LOCKED` on every key press, the displayed level is accumulated inside the service instead of read back from shared state, and while the keyguard is locked the public casting notification mirrors the current volume as a fallback.
- **Notifications hidden while casting (Android 15+).** Audio capture needs a MediaProjection token, so while casting Android considers a screen-sharing session active and its screen-share protection hides other apps' notification bodies in the shade (and the Clear button disappears) to keep one-time codes from leaking. That is system behavior, not an app bug, and the app cannot opt other apps' notifications out of it. SonosCast's own notification is `VISIBILITY_PUBLIC` with body text (1.14), so it stays readable with its Vol −/Vol +/Stop actions; it is also only re-posted when its content actually changes. Users can disable the protection via Developer options → **Disable screen share protections**, at the cost of exposing notification contents during real screen sharing too. The README documents this for users.
- **Update check (1.12).** On launch, at most once every 24 h, the app queries the GitHub Releases API (`repos/Picstory/SonosCast/releases/latest`) and compares the tag with its own version; tapping the version footer checks immediately. A newer release shows an update card whose Download button opens the APK asset URL in the browser. Failures are silent; no auto-install.
- **Silence keeps the stream alive.** When nothing is playing, silence is sent, but only up to real time. That way the padding never builds up extra delay.
- **Auto-reconnect.** Every 10 s the app checks the speaker's state. If the state is `STOPPED`, the stream is restarted with a fresh URL. If the speaker has switched to another source, the session ends without stopping the speaker.

## Sonos quirks (measured on a Play:1, firmware 86.x)

- For a URL it hasn't seen before, Sonos opens a probe connection and replies to `Play` only after about **10 s**. The app therefore allows 20 s for `Play`.
- Sonos sometimes opens **two stream connections** a few milliseconds apart and keeps one of them. The server feeds every open connection, and Sonos closes the one it doesn't need.
- After that, Sonos keeps only about **0.5 s** of audio buffered.

## Android quirks

- Android 14+ asks for capture consent **every session**. No app can skip it.
- **Single-app** screen sharing delivers *no* playback audio (verified on a Pixel 7, Android 17), so the consent prompt offers *entire screen* only.
- Apps can opt out of playback capture. Most music apps allow it, but some DRM-protected video apps don't.
- On Android 17, a release build's `Log` output may not appear in logcat. The app therefore also writes its own rotating log file, which **⋮ → Share log** exports.

## Building

GitHub Actions builds, tests and lints every push ([`build.yml`](../.github/workflows/build.yml)). Tags named `v*` publish a release. Releases are signed with a key stored in the repository secrets `KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`. Without those secrets the build falls back to the debug key.

To build locally (requires the Android SDK):

```
./gradlew assembleDebug testDebugUnitTest
```
