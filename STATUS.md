# Latch status

Updated 2026-12-06 18:55 EST. Resume point: **Phase 5 trial**. v0.1.3 out (ADB via Ask, helper 1.2). Next: after Nitin updates + reinstalls helper + restarts, simulate `su 2000 -c "su -c id"` and confirm the Ask window + history label.

## Done
- G1 granted; Phase 0 (refs, scaffold, fixtures, parity maps).
- Phase 1 + G2: icon A; look approved with changes (one-row Install/Browse, simplicity, glyphs, Material You). Rules in `ui/DESIGN.md`.
- Phase 2: all slices S1-S10 built; full build, unit tests, lint, brand check green (commit a520532). Parity status column in `docs/parity/*`.

## Switch-over (G4, 2026-12-06 17:25)
- Removed on the tablet: Magisk app, MMRL, WebUI X. Magisk engine 31.1 untouched. Undo: `Download/Magisk-v31.1.apk` (sha256 89cefac0...c6e7).
- Checked after: Termux `su -c id` = root; Latch (release, uid 10361) has its grant; helper running with ask.conf `app=net.nateshome.rootmanager`; Root and Modules screens load real data. Six Ask cases last passed on the debug build (same code); not re-run on the release (Play Protect blocked the probe reinstall; Nitin dismissed it).
- Fixed in code (unreleased): helper ask.conf now re-synced on every app start (was only onCreate, so it kept pointing at the removed debug build until a restart).
- Nitin did NOT accept the parity gaps: build WebUI X extras (MM-55, MM-65..MM-70, MM-72) and VX-26 (stop apps hiding launcher icons) as the next feature batch.
- Latch added to the design-language adoption ledger.

## Next
- Join build; tablet checkpoint with one announced reboot; HyperOS checklist; accessibility; then Phase 4 and G3.

## Backlog (Nitin declined waivers at G4)
- WebUI X extras not built: MM-55, MM-65..MM-70, MM-72. VX-26 (stop apps hiding icons) not built. MG-51 custom channel URL not offered (D4).

## Decisions
- 7a (root-use log): official Magisk 31.1 app reinstalled as hidden recorder (launcher activity disabled; `pm enable com.topjohnwu.magisk/com.topjohnwu.magisk.ui.MainActivity` restores icon). All policies notification=0, logging=1 (no toasts). Latch reads `/data/user_de/0/com.topjohnwu.magisk/databases/sulogs.db*` via `nsenter -t 1 -m` (app namespaces hide other apps' data). su latency unchanged (median 26 ms vs 32 ms). No su wrapper (`docs/7a-root-use-log.md`).
- Security: full review `docs/security-review-full.md`, all High/Medium fixed in v0.1.1; root_access=3 (apps and ADB, Nitin 18:28; ADB shell uid 2000 goes through Ask); orphan grants auto-removed (helper 1.1 + app); KSU WebUI removed; Vector status notification off.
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
