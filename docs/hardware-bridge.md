# Hardware bridge

Lets Chrome on the tablet use USB hardware over WebUSB with no permission dialog, for flashing tools (MediaTek `0e8d:0003/2000/201c`, Qualcomm EDL `05c6:9008`, Espressif `303a:*`, Rockchip MaskROM/Loader `2207:*:ff/06/05`, USB-serial adapters: FTDI, CP210x, CH340, Prolific, CDC-ACM). Screen: Root tab > Hardware bridge (`feature/bridge`).

## Parts
| Part | Runs as | Does |
|------|---------|------|
| `feature/bridge` screen and view model | app | switches, browsers, "Recently plugged in", "Add"; writes `/data/system/hwbridge/config` through root |
| `hook/BridgeModule` (libxposed API 101, scope `system`) | system_server | hooks 1, 3, 5, 6, 7 below |
| `feature/ask/src/helper/bridge.sh` (started by helper `service.sh`, helper 1.7) | root | detaches drivers (kernel-event listener plus a 1 s loop), power control, keep-alive, event log |

The Kotlin catalog (`BridgeModel.kt`, `DeviceKind`) is the single source of truth. The app renders it into `config`; the hook (`HookPolicy`) and `bridge.sh` both read that file. No shared preferences.

## Files in `/data/system/hwbridge/` (owner system, SELinux-restored)
- `config`: written by the app. `browsers=pkg,pkg` and one `<kind>=<pattern>,...` line per kind. Patterns: `vvvv:pppp`, `vvvv:*`, `class:cc/ss/pp`, and `vvvv:pppp:cc/ss/pp` / `vvvv:*:cc/ss/pp` (that device or vendor, only with such an interface). Rockchip uses the last form: its vendor id `2207` also carries ADB (`ff/42/01`) and fastboot (`ff/42/03`), which are never listed. A kind added in a later version is turned on once when the app loads older settings (`BridgeSettings.offered`); a kind the user turned off stays off.
- `active`: written by `bridge.sh`, ids of listed devices plugged in now.
- `alive`: written by the hook on start (after `hooks`), holds `HOOK_REVISION` (now 4); the screen shows the hooks as live only when it matches.
- `listening`: written by `bridge.sh` while its kernel-event listener (`busybox uevent`) runs; removed when it stops.
- `ready-BBB-DDD`: written by `bridge.sh` for a listed device (bus, device number, 3 digits) once all its interfaces were probed and the serial drivers are off them; removed on unplug. Hook 7 waits for it.
- `hooks`: one line per hook, `id|state|count|detail`; ids `permission serial picker freezer greeze kill attach`; states `on`, `missing` (class or method not in this firmware), `error` (install threw), `failing` (threw while running, stock Android answered), `disabled` (5 failures in a row, the hook now only passes through). Rewritten at start and, at most every 5 s, when a hook starts or stops failing.
- `events`: shared log, `time|event|vid:pid|classes|product|kind|actions`. The screen reads the tail.
Helper state (saved settings for keep-alive) is in `/data/adb/rootmanager/bridge/`.

## The seven behaviours
1. Permission: system_server `UsbUserPermissionManager.hasPermission` / `checkPermission` return granted for a listed browser and a listed device.
2. Drivers: `bridge.sh` unbinds only `cdc_acm ftdi_sio usbserial_generic cp210x ch341 pl2303 option qcserial usb_serial_simple` from interfaces of listed devices, CDC control interfaces (class 02) first because cdc_acm holds the data interface through the control one. Keyboards, storage, audio, network, hubs and everything unlisted are never touched ("Left alone"). It acts the moment the kernel reports the bind: `busybox uevent` runs `bridge.sh uevent` for each kernel event, and the 1 s loop re-checks every attached listed device (a driver that binds again is freed again). Event tags: `unbind:<driver>@<interface>` ("Freed from"), `unbind-failed:<driver>@<interface>:<error>` ("Not freed from"), `driver:<driver>@<interface>` once for a driver that is not on the list ("Held by"; usbfs, the browser itself, is not logged).
3. Serial: Chrome's `ChromeUsbDevice.getSerialNumber` calls `UsbDevice.getSerialNumber()` directly with no fallback; the framework asks system_server's `UsbSerialReader.getSerial`. The hook sits there, so no code runs inside Chrome. A listed device with no serial gets `BRIDGE-VVVV-PPPP`, shared by all devices with that id (Chrome only remembers permission for devices that have a serial; two identical devices at once look the same).
4. Power: `bridge.sh` sets `power/control=on` while the device is attached.
5. Keep alive: while a listed device is attached `bridge.sh` whitelists Chrome from doze, allows background run, sets standby bucket active and raises the screen timeout to at least 30 min; all restored on detach, at start and at exit. The hook blocks Android's freezer, Xiaomi Greeze/Millet freeze calls and background kills of the browser. This item is best-effort: Android's own freezer is off on the tablet, and the Greeze and kill hooks are matched by name from the firmware dex, not run.
6. Picker: `UsbProfileGroupSettingsManager.resolveActivity` returns no activity for listed devices.
7. Attach gate: `UsbHostManager.usbDeviceAdded(String,int,int,byte[])` (read from the tablet's services.jar) holds a listed device back, on the USB host thread and before Android adds it, until `ready-BBB-DDD` exists, at most 800 ms, and only while `listening` exists. Reason: the MediaTek preloader `0e8d:2000` appears, cdc_acm binds interface 0 about 150 ms later (and claims data interface 1; its own probe of interface 1 fails with -22), and a WebUSB page claims interface 1 within milliseconds of Chrome's connect event, so any unbind after the announcement loses the race (`claimInterface(1)` NetworkError, measured 2026-12-18). Logged as `gate:<ms>` ("Held back") or `gate-timeout` ("Shown before it was freed"). Raw descriptors are parsed by `signatureFromDescriptors` (alternate setting 0 only, like sysfs).

## Status check on the screen
Helper: ready when `versionCode >= 6`. Hooks: live when the module is on, `system` is in its scope and `alive == HOOK_REVISION`; otherwise "Turn on" (module and scope, one tap) or "restart needed". Once live, every hook that is not `on` gets a caution line ("Serial number: not supported on this firmware"); if `permission` or `serial` is not on, the status says "Not fully working" instead of Ready.

## How the hooks stay safe
- All hooks run through one named class, `hook/ChainHooker`, in protective mode. If our code throws, it is reported (`hooks` file) and rethrown so Vector runs the stock method; what the stock method itself throws (for example a permission error) is passed on untouched and is not counted. Five failures in a row switch that hook to pass-through.
- Never use a Kotlin lambda as a `Hooker` (R8 turns it into a synthetic class). Release 0.1.8 did, R8 removed its `intercept` method, and Vector skipped every hook with `AbstractMethodError`. Fixes: the single named class, keep rules in `app/proguard-rules.pro`, and `tools/check-hooks.py` (task `:app:checkReleaseHooks`, run by `assembleRelease` and CI) which reads the minified dex with `dexdump` and fails when a module or Hooker class lost its entry points or was renamed. Run the same script on an APK to audit a shipped build: `python3 tools/check-hooks.py app.apk app/src/main/resources/META-INF/xposed/java_init.list`.

## Targets checked on the Xiaomi Pad 8 Pro (Android 16, HyperOS 3, read from its own `services.jar`, `miui-services.jar`, `framework.jar`)
`UsbUserPermissionManager.hasPermission/checkPermission(UsbDevice,String,int,int)`, `UsbSerialReader.getSerial(String)` and field `mDevice`, `UsbProfileGroupSettingsManager.resolveActivity(Intent,UsbDevice,boolean)`, `CachedAppOptimizer.freezeAppAsyncLSP`/`freezeAppAsyncInternalLSP`/`freezeAppAsyncAtEarliestLSP`/`freezeAppAsyncImmediateLSP`/`forceFreezeAppAsyncLSP(ProcessRecord,..)`, `GreezeManagerService.freezeUids(int[],..)`/`freezeUid(int,..)`/`freezeAction(int,..)`, `ProcessRecord.killLocked(..int,int..)` and public field `info`, `ApplicationExitInfo.REASON_OTHER` and the five `SUBREASON_*` trim constants: all present. Another firmware may lack some; the screen then says so.

## Chrome's own device chooser (set by hand, not by Latch)
The hooks remove Android's USB permission dialog. Chrome's WebUSB chooser is separate: a page still gets a picker unless Chrome's managed setting `WebUsbAllowDevicesForUrls` names the device for that site. On the tablet that setting is written by hand as Chrome's app restrictions file `/data/system/users/0/res_com.android.chrome.xml` (read at Chrome start and on `APPLICATION_RESTRICTIONS_CHANGED`; Chrome then shows "Managed by your organisation"). Undo: delete the file and restart Chrome. It allows `https://cody.nateshome.net` vendors `0e8d`, `303a`, `0403`, `10c4`, `1a86`, `067b`, `05c6:9008`, and Rockchip `2207` by product id only: the setting cannot filter by interface, and a vendor-wide entry would also cover Rockchip ADB/fastboot devices. Rockchip ids (MaskROM/Loader, from xrock's chip table): `110c 180a 281a 290a 292a 292c 300a 300b 301a 310a 310b 310c 320a 320b 320c 330a 330c 330d 330e 350a 350b 350d 350e 350f`. A Rockchip chip outside that list still works through the bridge but Chrome shows its picker once.

Kernel drivers and Rockchip: no driver on the tablet binds `2207` rockusb (checked 2026-12-19: no `v2207` or `icFFisc06ip05` entry in the vendor modules.alias, and none of the built-in USB drivers listed in `/sys/bus/usb/drivers` matches it), so nothing is unbound for it; the bridge only keeps autosuspend off and serves Chrome.

## Not verified
Rockchip has not been plugged in yet. Otherwise nothing has run on hardware. Hook entry points are matched from the tablet's firmware (see above), each hook installs on its own and a miss shows on the screen and in the `hooks` file. Whether the hooks act correctly on a live system is only known after a restart with the fixed build; kill suppression and Greeze are the least certain.

## Tests
`./gradlew :feature:bridge:testDebugUnitTest :feature:ask:testDebugUnitTest` (fake sysfs for the script). Snapshots: `:feature:bridge:recordRoborazziDebug`.
