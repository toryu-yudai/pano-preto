# Pano Preto

**Universal ad skipper for Android — black screen + mute while the ad plays, auto-close when skippable. No root.**

Apps show ads every time you open them: app-open ads on launch, interstitials between levels or screens, rewarded videos. Pano Preto makes them invisible: when an ad opens in any app, the screen goes black, the audio is muted, and the ad is closed automatically as soon as it can be skipped. The ad still plays underneath — so rewarded ads still grant their reward — you just don't see or hear it.

## How it works

1. **Detect** — the ad is drawn by the ad SDK (AdMob, Unity Ads, AppLovin, ironSource), not by the host app, so the signals are the same in any app: the foreground window switches to an ad SDK activity, a countdown appears, or an "Ad" label shows up.
2. **Hide** — a black full-screen overlay covers the ad and the music stream is muted.
3. **Close** — one chain, no branching: find the close/skip control by text or description (plus a corner filter, so a bottom "Install" CTA never matches), try `ACTION_CLICK` on the node, then on its parent, then a synthesized gesture tap at its coordinates, then a top-right corner tap after the countdown. This covers icon-only buttons (like Litmatch's yellow ">>") as well as text buttons.
4. **Rewarded ads wait** — a rewarded video is never closed early. The overlay stays until the ad finishes and the claim/collect button appears.

## Teach once per app

If a close button isn't recognized, tap **Ensinar** next to the app in the list, open the app, and tap the close button when an ad appears. Pano Preto saves that button's signature (view id, text, description, class, bounds) for that app and closes it on its own from then on.

## Install

1. Download the debug APK from the [Actions](../../actions) tab (artifact `pano-preto-debug`) or from [Releases](../../releases), when available.
2. Install the APK (allow install from unknown sources for your browser/files app).
3. Open Pano Preto and grant two permissions:
   - **Accessibility service** — this is how the app reads the screen to find the ad's close button. It does not read passwords or your apps' content, only the ad controls.
   - **Draw over other apps** — this is how the black screen is shown over the ad.
4. Pick which apps to monitor (all installed apps are monitored by default).

## Status

v1 MVP. Works on Android 8.0+ (API 26). Not tested on a real phone yet — this is an early build; please report what works and what doesn't in [Issues](../../issues).

**Not in v1:** DNS/VPN blocking, banner blocking, community-shared rules, Play Store distribution. See the roadmap in the spec (in Portuguese) at [`docs/`](../..) — the project spec lives in the author's notes, not in this repo.

## Build

```bash
./gradlew assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. CI builds it on every push to `main`.

## Permissions

| Permission | Why |
|---|---|
| Accessibility service (`BIND_ACCESSIBILITY_SERVICE`) | Read the screen to detect ads and tap the close/skip button. |
| Draw over other apps (`SYSTEM_ALERT_WINDOW`) | Show the black overlay while the ad plays. |
| Foreground service (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`) | Keep the skipper alive with a persistent notification. |

No account, no server, no data leaves the device. All rules and stats are stored on-device.

## License

MIT — see [LICENSE](LICENSE).
