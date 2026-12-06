# Latch status

Updated 2026-12-05 22:40 EST. Resume point: **Phase 3** (review fixes in flight, then tablet checkpoint).

## Done
- G1 granted; Phase 0 (refs, scaffold, fixtures, parity maps).
- Phase 1 + G2: icon A; look approved with changes (one-row Install/Browse, simplicity, glyphs, Material You). Rules in `ui/DESIGN.md`.
- Phase 2: all slices S1-S10 built; full build, unit tests, lint, brand check green (commit a520532). Parity status column in `docs/parity/*`.

## In flight (Phase 3)
- Reviewer findings being fixed: boot-write scope/confirm (S9), WebUI frame/script/origin isolation (S3), Ask identity/auth/multi-user/clock (S4).
- `tools/tablet-check.sh`, CI emulator jobs (API 36/37), `docs/android17.md`.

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
