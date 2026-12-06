# Latch status

Updated 2026-12-06 00:17 EST. Resume point: **end of Phase 3 -> G3**. If a restart killed the CI helper: check `gh run list -R nphil/latch -L3`; if red, fix ci.yml (Robolectric android-all download flakiness in `build`; emulator-smoke 36 adb/KVM; 37 image name, may stay continue-on-error). When green: ask G3 (release v0.1.0 via release.yml workflow_dispatch).

## Done
- G1 granted; Phase 0 (refs, scaffold, fixtures, parity maps).
- Phase 1 + G2: icon A; look approved with changes (one-row Install/Browse, simplicity, glyphs, Material You). Rules in `ui/DESIGN.md`.
- Phase 2: all slices S1-S10 built; full build, unit tests, lint, brand check green (commit a520532). Parity status column in `docs/parity/*`.

## In flight (Phase 3, nearly done)
- Done: reviewer fixes, Loading hang, two design rounds, compact one-header Ask window (installed on tablet), six Ask cases pass on tablet (p3d), HyperOS 6/8 pass (`docs/hyperos.md`), tablet settings restored.
- Open: GitHub CI green (helper CiFix); Nitin: split-screen look by hand, helper alive after a day idle.
- Release keystore: `~/.config/latch-release/release.jks` + `store.pass` (0600); secrets ROOTMGR_KEYSTORE(_PASSWORD) set.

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
