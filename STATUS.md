# Latch status

Updated 2026-12-06 01:45 EST. Resume point: **Phase 5 trial**. v0.1.0 released (G3 granted 01:22). Collect Nitin's feedback here; fix in batches; one release per batch (G3 each).

## Done
- G1 granted; Phase 0 (refs, scaffold, fixtures, parity maps).
- Phase 1 + G2: icon A; look approved with changes (one-row Install/Browse, simplicity, glyphs, Material You). Rules in `ui/DESIGN.md`.
- Phase 2: all slices S1-S10 built; full build, unit tests, lint, brand check green (commit a520532). Parity status column in `docs/parity/*`.

## In flight (Phase 3, nearly done)
- Done tonight from Nitin's hand-testing: selection-on-scroll bug, Xposed tab merged into Modules+Engines, Vector update/repair, flat M3 (no gradient), Discover same panes per tab, screen motion, overlay check removed, UX consistency round (`docs/ux-review-p3.md`, Words in `ui/DESIGN.md`). CI green.
- Tablet sharing: coordinate with chat "HyperTweaks Batch Runbook" before any tablet action; announce installs to Nitin (install closes the app).
- Open: Nitin's split-screen check and helper-alive-after-a-day.

## Next
- Join build; tablet checkpoint with one announced reboot; HyperOS checklist; accessibility; then Phase 4 and G3.

## Waivers to put to Nitin (at G4 at the latest)
- WebUI X extras not built: MM-55, MM-65..MM-70, MM-72. VX-26 (stop apps hiding icons) not built. MG-51 custom channel URL not offered (D4).

## Decisions
- v0.1.0: https://github.com/nphil/latch/releases/tag/v0.1.0, signer SHA-256 96ba35fb...600d (matches release.jks). Release workflow runs debug-variant unit tests (screenshot harness is debug-only).
- Never test or design for 200% text (Nitin never uses it).
- Nav: Home, Root, Modules, Settings. Xposed scope from Modules; Vector logs/settings under Engines.
- D3 changed by Nitin 2026-12-05: Remember is ticked by default (Always allow / Always deny); unticked = "Allow this time" (10-min grant hidden) / "Deny this time".
- Builds run on this server (`nice`): workers lack the Android SDK. `JAVA_HOME=/data/home/toolchains/jdk21 ANDROID_HOME=/data/home/.cache/android-sdk`.
- Lint ignores test sources (screenshot harnesses), aborts on errors in shipped code for app and libraries.
- Material 3 Expressive APIs are internal in material3 1.4.0 (1.5 needs SDK 37, D7): expressive look from public shapes/type/motion.
- Core additions: `OpError.NotRunning`, `SettingKey.ROOT_ACCESS`, `core.apps` (InstalledApps), `BootTarget`, `RefusedLogSpec`; Magisk signer pin in engines.json (verified from saved 31.1 APK).
- Vector CLI is `/data/adb/modules/zygisk_vector/cli`. Update channels Stable/Beta only.
- Extra deps: androidx-biometric + androidx-fragment (BiometricPrompt needs FragmentActivity).

## Open contract requests
- none
