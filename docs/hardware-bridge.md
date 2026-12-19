# Hardware bridge

Lets Chrome on the tablet use USB hardware over WebUSB with no permission dialog, for flashing tools (MediaTek `0e8d:0003/2000/201c`, Qualcomm EDL `05c6:9008`, Espressif `303a:*`, USB-serial adapters: FTDI, CP210x, CH340, Prolific, CDC-ACM; fastboot is a switch, off by default). Screen: Root tab > Hardware bridge (`feature/bridge`).

## Parts
| Part | Runs as | Does |
|------|---------|------|
| `feature/bridge` screen and view model | app | switches, browsers, "Recently plugged in", "Add"; writes `/data/system/hwbridge/config` through root |
| `hook/BridgeModule` (libxposed API 101, scope `system`) | system_server | hooks 1, 3, 5, 6 below |
| `feature/ask/src/helper/bridge.sh` (started by helper `service.sh`, helper 1.5) | root | detaches drivers, power control, keep-alive, event log |

The Kotlin catalog (`BridgeModel.kt`, `DeviceKind`) is the single source of truth. The app renders it into `config`; the hook (`HookPolicy`) and `bridge.sh` both read that file. No shared preferences.

## Files in `/data/system/hwbridge/` (owner system, SELinux-restored)
- `config`: written by the app. `browsers=pkg,pkg` and one `<kind>=<vid>:<pid>,<vid>:*,class:cc/ss/pp` line per kind.
- `active`: written by `bridge.sh`, ids of listed devices plugged in now.
- `alive`: written by the hook on start, holds `HOOK_REVISION`; the screen shows the hooks as live only when it matches.
- `events`: shared log, `time|event|vid:pid|classes|product|kind|actions`. The screen reads the tail.
Helper state (saved settings for keep-alive) is in `/data/adb/rootmanager/bridge/`.

## The six behaviours
1. Permission: system_server `UsbUserPermissionManager.hasPermission` / `checkPermission` return granted for a listed browser and a listed device.
2. Drivers: `bridge.sh` unbinds only `cdc_acm ftdi_sio usbserial_generic cp210x ch341 pl2303` from interfaces of listed devices. Keyboards, storage, audio, network, hubs and everything unlisted are never touched ("Left alone").
3. Serial: Chrome's `ChromeUsbDevice.getSerialNumber` calls `UsbDevice.getSerialNumber()` directly with no fallback; the framework asks system_server's `UsbSerialReader.getSerial`. The hook sits there, so no code runs inside Chrome. A listed device with no serial gets `BRIDGE-VVVV-PPPP`, shared by all devices with that id (Chrome only remembers permission for devices that have a serial; two identical devices at once look the same).
4. Power: `bridge.sh` sets `power/control=on` while the device is attached.
5. Keep alive: while a listed device is attached `bridge.sh` whitelists Chrome from doze, allows background run, sets standby bucket active and raises the screen timeout to at least 30 min; all restored on detach, at start and at exit. The hook blocks Android's freezer, Xiaomi Greeze/Millet freeze calls and background kills of the browser. This item is best-effort: Android's own freezer is off on the tablet, and the Greeze and kill hooks are matched by name from the firmware dex, not run.
6. Picker: `UsbProfileGroupSettingsManager.resolveActivity` returns no activity for listed devices.

## Status check on the screen
Helper: ready when `versionCode >= 6`. Hooks: live when the module is on, `system` is in its scope and `alive == HOOK_REVISION`; otherwise "Turn on" (module and scope, one tap) or "restart needed".

## Not verified
Nothing has run on hardware. Hook entry points are matched from the tablet's firmware, each hook installs on its own and a miss only shows in `logcat -s Vector` and as a missing action pill. Kill suppression and Greeze hooks are the least certain.

## Tests
`./gradlew :feature:bridge:testDebugUnitTest :feature:ask:testDebugUnitTest` (fake sysfs for the script). Snapshots: `:feature:bridge:recordRoborazziDebug`.
