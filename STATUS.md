# Latch status

Updated 2026-12-05 23:35 EST. Resume point: **Phase 3** (Ask cases on tablet, HyperOS checklist, then Phase 4 / G3).

## Done
- G1 granted; Phase 0 (refs, scaffold, fixtures, parity maps).
- Phase 1 + G2: icon A; look approved with changes (one-row Install/Browse, simplicity, glyphs, Material You). Rules in `ui/DESIGN.md`.
- Phase 2: all slices S1-S10 built; full build, unit tests, lint, brand check green (commit a520532). Parity status column in `docs/parity/*`.

## In flight (Phase 3)
- Done: reviewer fixes, on-device Loading hang (one libsu shell blocked by `tail -F`; streams now own shells + watchdog), two design-review rounds (`docs/design-review-p3.md`), compact Ask window, tablet screen checkpoint p3b (all screens real content).
- Running: Ask six cases via `tools/tablet-check.sh ask-cases` (window appears with app closed after reboot: confirmed).
- Tablet kept awake for tests: restore `stay_on_while_plugged_in`=0 and `screen_off_timeout`=120000 when testing ends (originals in /data/local/tmp/rm_*_orig).
- Release keystore: `~/.config/latch-release/release.jks` + `store.pass` (0600); GitHub secrets ROOTMGR_KEYSTORE(_PASSWORD) set.

## Next
- Join build; tablet checkpoint with one announced reboot; HyperOS checklist; accessibility; then Phase 4 and G3.

## Waivers to put to Nitin (at G4 at the latest)
- WebUI X extras not built: MM-55, MM-65..MM-70, MM-72. VX-26 (stop apps hiding icons) not built. MG-51 custom channel URL not offered (D4).

## Decisions
- D3 changed by Nitin 2026-12-05: Remember is ticked by default (Always allow / Always deny); unticked = "Allow this time" (10-min grant hidden) / "Deny this time".
- Builds run on this server (`nice`): workers lack the Android SDK. `JAVA_HOME=/data/home/toolchains/jdk21 ANDROID_HOME=/data/home/.cache/android-sdk`.
- Lint ignores test sources (screenshot harnesses), aborts on errors in shipped code for app and libraries.
- Material 3 Expressive APIs are internal in material3 1.4.0 (1.5 needs SDK 37, D7): expressive look from public shapes/type/motion.
- Core additions: `OpError.NotRunning`, `SettingKey.ROOT_ACCESS`, `core.apps` (InstalledApps), `BootTarget`, `RefusedLogSpec`; Magisk signer pin in engines.json (verified from saved 31.1 APK).
- Vector CLI is `/data/adb/modules/zygisk_vector/cli`. Update channels Stable/Beta only.
- Extra deps: androidx-biometric + androidx-fragment (BiometricPrompt needs FragmentActivity).

## Open contract requests
- none
