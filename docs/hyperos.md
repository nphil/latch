# HyperOS checklist (Xiaomi Pad 8 Pro, `piano`, HyperOS 3.0 / Android 16)

Run 2026-12-05 on Nitin's tablet, debug build 0.1.0, Magisk 31.1 companion mode. Evidence files are in `fixtures-private/checks/hyperos/` (not in git).

| # | Item | Result | Evidence | Note |
|---|------|--------|----------|------|
| 1 | Ask window over another app | pass | `item1-ask-over-settings.png`, `item1.txt` | Probe asked for root while Settings was in front; the Ask window (focused window `AskActivity`) showed on top with Latch not running. No MIUI pop-up/autostart grant needed. |
| 2a | Freeform | pass | `item2-freeform.png`, `item2.txt` | `am start --windowingMode 5`: task `mode=freeform`, UI re-lays out to the narrow window (bottom nav). HyperOS showed its one-time "Floating windows" tip. |
| 2b | Split screen | pending | `item2-split-try1.png`, `item2-split-try2.png`, `item2.txt` | The shell cannot make a true split: `--windowingMode 6` + launch-adjacent gave `mode=multi-window` but full width; mode 3 gave `mode=3` full width. Needs a manual drag-to-split by Nitin; then screenshot. |
| 3 | Root `pm install` without installer dialog | pass | `item3-pm.txt`, `item3-installer-windows.txt`, `item3-logcat.txt`, `item3-after-install.png` | `pm install -r` of the probe APK printed Success; 10 s of window polling found no packageinstaller/miui installer window. Only `com.google.android.packageinstaller` is installed. |
| 4 | Forced dark off | pass | `item4-light-home.png`, `item4-light-modules.png`, `item6-home.png` (dark), `item4.txt` | Theme sets `android:forceDarkAllowed=false` (app and Ask window). Light and dark both render the app's own palettes, nothing inverted. Dark mode was restored afterwards (see Restores). |
| 5 | Edge-to-edge, gestures and 3 buttons | pass | `item5-gestural-home.png`, `item5-threebutton-home.png`, `item5-threebutton-modules.png`, `item5-restored-gestural-home.png`, `item5.txt`, `item5b.txt` | The overlay `navbar.threebutton` enables but changes nothing on HyperOS. `force_fsg_nav_bar=0` gives real 3-button (bar 111 px, content stops above it, nothing hidden); restored to 1, bar back to 38 px. |
| 6 | Helper alive; Home true state | pass (day-idle part pending) | `item6-helper.txt`, `item6-home.png` | Helper pid 3567 alive since boot (29 min at check), Home shows Root Active / Magisk 31.1, 8 modules, Xposed Vector 2.2. "After a day idle": pending, check again tomorrow. |
| 7 | Density 377 | pass | `item7-density377-home.png`, `-modules.png`, `-root.png`, `-ask-preview.png` | No clipped or overlapping text. 200% text skipped by Nitin's decision. |
| 8 | Themed icon | pass (layer only) | `item8-launcher.png`, `item8-pkg.txt` | APK has `res/mipmap-anydpi-v21/ic_launcher.xml` with a monochrome layer (source `brand/res/mipmap-anydpi/ic_launcher.xml`). Launcher render not shown: Latch is not on the dock and themed icons were not switched on. |

## Settings changed during the run, all restored and read back
- `uimode night no` then `auto`: this left HyperOS light with `dark_mode_enable=0`. Fixed with `settings put system dark_mode_enable 1`, `cmd uimode night yes`, then `auto`. End state: night `auto`, `dark_mode_enable=1`, dark theme active.
- `navbar.threebutton` overlay: enabled then disabled.
- `force_fsg_nav_bar`: 1, set to 0, then 1.
- `stay_on_while_plugged_in` 0 and `screen_off_timeout` 120000 restored from the saved originals.
- `font_scale` was never changed (1.0); density stays 377.
- The probe's policies row and the helper's per-uid state files were cleared.
