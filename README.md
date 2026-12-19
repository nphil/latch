<p align="center"><img src="brand/github/banner.png" alt="Latch" width="640"></p>

# Latch

Root access, modules, and updates in one Android app.

<p align="center">
  <img src="brand/github/modules-tablet.png" alt="Modules on a tablet" width="560">
</p>
<p align="center">
  <img src="brand/github/ask-phone.png" alt="The Ask window" width="240">
  <img src="brand/github/home-phone.png" alt="Home on a phone" width="240">
</p>

## What it does

- Shows which apps may use root, and lets you allow, refuse or remove them.
- Shows the Ask window when an app wants root for the first time.
- Lists your modules; turn them on or off, remove them, install from a file, and see which have updates.
- Manages Vector (Xposed) modules and scopes.
- Hardware bridge (Root tab): lets Chrome flash MediaTek, Qualcomm EDL, ESP32, Rockchip and USB-serial devices over WebUSB with no permission dialog. Needs the Vector module turned on with the System framework scope, then one reboot. See `docs/hardware-bridge.md`.
- Keeps a log of what Latch did and which root requests were refused.
- Checks for updates and reboots the device when asked.

## What it needs

- A rooted device. Tested with Magisk 31.1.
- Vector 2.2 is optional, for Xposed modules.
- Android 10 or newer.

## Install (Obtainium)

1. In [Obtainium](https://github.com/ImranR98/Obtainium), choose Add App.
2. Source: GitHub. App URL: `https://github.com/nphil/latch`.
3. Each release has exactly one APK, so no filtering is needed.

## Known limits

- The first root request from a new app is refused, then the Ask window appears. The app may need to be reopened. A prompt that blocks the app until you answer is not built yet.
- Remember is ticked by default in the Ask window, so your answer is kept. Untick it to answer once only.
- Stock Magisk keeps no history of root uses that were granted. Latch logs refused requests and its own actions only.
- KernelSU and APatch are not supported yet.

## Credits

Code and ideas are ported from these projects, with their copyright notices kept on ported files:

- [Magisk](https://github.com/topjohnwu/Magisk) (topjohnwu)
- [KernelSU](https://github.com/tiann/KernelSU) manager and its JavaScript library
- [MMRL](https://github.com/MMRLApp/MMRL)
- [WebUI X](https://github.com/MMRLApp/WebUI-X-Portable)
- [Vector](https://github.com/JingMatrix/Vector) (JingMatrix)
- [libsu](https://github.com/topjohnwu/libsu) (topjohnwu)

## Licence

GPL-3.0. See `LICENSE`.

## Build

`./gradlew assembleDebug testDebugUnitTest`. The release keystore never lives in the repo; see `tools/make-keystore.sh`.
