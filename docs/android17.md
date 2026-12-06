# Android 17 (API 37): what applies to Latch

Sources, read once on 2026-12-05: [changes for all apps](https://developer.android.com/about/versions/17/behavior-changes-all) and [changes for apps targeting 17](https://developer.android.com/about/versions/17/behavior-changes-17). Latch targets SDK 36 today, so only the "all apps" items bite until we raise the target. CI runs a smoke test on API 36 and 37 emulators (an emulator has no root: it must show the honest "no root" state).

| Item | Applies? | Action |
|---|---|---|
| Background activity starts hardened ([activity security](https://developer.android.com/about/versions/17/behavior-changes-17#activity-security)): `IntentSender` covered, legacy `MODE_BACKGROUND_ACTIVITY_START_ALLOWED` to be replaced | maybe | Ask window is started by the helper through root `am start`, which is the shell's right, not ours. Our own `PendingIntent`/`ActivityOptions` must not use the legacy constant. Re-test the Ask window with Latch closed on API 37; keep the notification fallback. |
| Large screens ignore orientation, resizability and aspect-ratio limits ([details](https://developer.android.com/about/versions/17/changes/ff-restrictions-ignored)); opt-out gone when targeting 37 | yes (tablet, sw >= 600dp) | Never lock orientation or set `resizeableActivity=false`. Layouts already adapt (tablet snapshots); keep split-screen and freeform in the HyperOS checklist. |
| Restoring IME visibility after rotation is gone | maybe | Setup and Ask text fields: if the keyboard must stay up after a rotation, request it again or set `stateAlwaysVisible`. Test on the tablet. |
| Foreground service and audio: background audio hardening ([guide](https://developer.android.com/about/versions/17/changes/bg-audio)) | no | No audio. Nothing to do. |
| Memory limits per app ([guide](https://developer.android.com/topic/performance/memory)) | maybe | Keep module lists lazy and paged; do not hold images or full logs in memory. Check `ApplicationExitInfo` `REASON_MEMORY_LIMITER` (17) after long use; test with `am memory-limiter manual <pid> 100`. |
| Local network permission `ACCESS_LOCAL_NETWORK` mandatory when targeting 37 | maybe | Only if downloaders or the WebUI bridge reach LAN hosts. Loopback to a module WebUI on the device is not LAN. Decide before raising the target. |
| Safer native code loading: `System.load()` files must be read-only (target 37) | maybe | We load no native files we write. If the root engine or modules ship libs, keep them read-only. |
| Certificate transparency on by default; ECH on (target 37) | maybe | Downloads from release hosts must have CT-logged certificates (GitHub does). WebView/OkHttp handle ECH themselves. |
| `usesCleartextTraffic` to be deprecated; implicit URI grants for `ACTION_SEND` end in Android 18 | no | We use HTTPS only and do not share files by `ACTION_SEND`. If the log-share feature does, add `FLAG_GRANT_READ_URI_PERMISSION`. |
| Static final fields unmodifiable via reflection; lock-free `MessageQueue` (target 37) | maybe | Do not reflect into platform or library internals. Check libraries (Compose, libsu-style code) on API 37 CI. |
| WebView | no listed change | The platform pages list none. Test module WebUI pages on the API 37 emulator when WebView updates. |
| Overlays / touch, package visibility, predictive back, edge-to-edge | no listed change | Android 16 already enforced edge-to-edge and predictive back for target 36. The Ask window stays an Activity, not an overlay. Package list still needs `QUERY_ALL_PACKAGES` or a `<queries>` entry as today. |
| SMS OTP, widgets, contacts, Bluetooth, keystore limits, pointer capture | no | Not used. |

Next step when raising `targetSdk` to 37: re-read the second page, then run the full tablet checkpoint.
