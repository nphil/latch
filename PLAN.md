# Latch: build plan

One Android app that replaces the Magisk app, MMRL (and WebUI X) and the Vector manager on Nitin's Xiaomi Pad 8 Pro, and works on phones too. Latch is a shell: the root engine (Magisk today) and the Xposed framework (Vector today) stay stock and replaceable.

Written 2026-12-05. Standing rules: `AGENTS.md`. Progress and resume point: `STATUS.md` (create in Phase 0).

## 1. How to execute (read this first)

1. Each session: read `AGENTS.md`, `STATUS.md`, then ONLY the section of the phase in progress. Sections are self-contained. Do not re-read the whole plan and do not re-verify section 2.
2. The main chat orchestrates: gates, scaffolding, joins, reviews. Feature work goes to helpers (`task`), mechanical work to `sonic`, read-only inventories to `scout`, one `reviewer` pass in Phase 3. Never pass `effort` or a model.
3. At most 4 helpers at a time. Each helper owns exactly one Gradle module, so helpers never break each other's builds.
4. Helper brief (copy, fill in, nothing more):
   ```
   # Target
   Gradle module <path> and its tests only. A missing piece in a core contract: ask the parent, do not work around it.
   # Read first (nothing else)
   /data/home/Latch/AGENTS.md; <2-3 contract files>; docs/parity/<file>.md rows <ids>;
   reference source under ~/.cache/latch-ref/<repo>/<paths>
   # Change
   <the slice text from section 6>
   # Acceptance
   <the slice's acceptance bullets>. Run once before yielding: <one scoped test command>.
   Report in 10 lines or fewer: done, not done, contract requests.
   ```
5. Upstream code is read from the local clones (Phase 0), never fetched page by page from the web. Web lookups only for the Android 17 behaviour-change pages and for build errors.
6. Builds and tests run through `run_on_worker`. Helpers run only their own module's unit tests. The full build (assemble, all unit tests, screenshots, lint, brand check) runs once per join.
7. Tablet checks are batched: one SSH call per checkpoint through `tools/tablet-check.sh`, which installs, opens screens, captures and pulls everything.
8. Screens are reviewed as one contact-sheet image per form factor, not image by image.
9. Questions for Nitin only at gates (section 5), all in one `ask` form each. Anything else: decide by section 3, note it in `STATUS.md`.
10. After every join update `STATUS.md` (30 lines or fewer): done, in flight, next, decisions made, open contract requests.

## 2. Verified facts (2026-12-05; do not re-verify)

Tablet, read-only over SSH:
- Device `piano`, Android 16 (API 36), HyperOS `OS3.0.304.0.WPYMIXM`, active slot `_b`, one user (0), display 2136x3200 at density 377 (about 906x1358 dp), Google WebView 158.
- Magisk 31.1 (31100), Zygisk on, official app `com.topjohnwu.magisk` installed. `/data/adb/magisk/` holds `addon.d.sh boot_patch.sh bootctl busybox init-ld magisk magiskboot magiskinit magiskpolicy util_functions.sh`.
- `su` is `/debug_ramdisk/su`; there is no `/system/bin/su`; `/product/bin` and `/system_ext/bin` exist.
- Also installed: MMRL `com.dergoogler.mmrl`, WebUI X `com.dergoogler.mmrl.wx`, an Obtainium fork `dev.thejaustin.obtainiumplus`. The Vector manager is not a separate app.
- Modules: AshLooper 10.1 (webui, action), droidspaces v7.2.0, encore 5.2.2 (webui with `config.json`, action), nano-ndk 9.3, qs_icon_fix 1.0 (disabled), stevenblock v2.0 (webui, action), zygisk_vector v2.2 (action).
- WebUI calls those modules make: `ksu.exec` (all three); encore also `ksu.getPackagesInfo`, `ksu.listUserPackages`, `ksu.listPackages`, `ksu.createShortcut`, `ksu.toast` and the `kernelsu` import.
- Termux (uid 10350) has root: this is the rescue door over SSH.

Magisk 31.1, from its source and release notes:
- The interactive root prompt and app hiding were removed in 31.1. A uid without an allow row is refused at once and `/cache/magisk.log` gets `su: request rejected (<uid>)` (`native/src/core/su/daemon.rs`). This is why Nitin has to add apps by hand today. It is not a fault on his tablet.
- Grants are rows in `policies(uid, policy, until, logging, notification)`: policy 1 deny, 2 allow, 3 restricted. A row counts while `until=0 OR until>now` (`su/db.rs`). Rows of uninstalled apps are pruned by Magisk.
- "The manager" is only package `com.topjohnwu.magisk` signed with the key the engine was built with; a wrongly signed app under that name is uninstalled by the engine (`package.rs`, `build.py`). The manager gets silent root and the su log and notify callbacks, nothing more. Magisk runs fine with no manager app installed (release notes).
- Consequence: on stock Magisk, Latch cannot receive "app X used root" callbacks. Refused attempts are visible in the log; granted uses are not.
- The engine's own scripts run from Android: `scripts/flash_script.sh` (handles `BOOTMODE`), `util_functions.sh` (`find_boot_image`, `flash_image`, `install_magisk`, `install_module`), app asset `app_functions.sh` (`direct_install`, `restore_imgs`, `run_uninstaller`, `fix_env`, `post_ota`, `run_action`).
- The official 31.1 app targets API 37, so the Android 17 SDK exists. `Magisk-v31.1.apk` is saved in `/data/home/XiaomiPad/firmware/magisk/`.

Vector 2.2, from `daemon/Cli.kt`:
- `/data/adb/modules/zygisk_vector/bin/cli --json <cmd>`, root only: `status`; `modules ls|enable|disable`; `scope ls|add|set|rm` (targets `pkg/user`, the framework target is `system`); `config get|set`; `db backup|restore|reset`; `log cat|tail|clear`.
- A separately installed manager must match the daemon version (2.2 release notes). The CLI ships inside the module, so it always matches.

Other engines:
- KernelSU (`kernel/manager/apk_sign.c`) and current APatch (its update notes) accept a manager app only by signature.
- NOT verified: whether a root process that is not the manager can change grants through `ksud` or `apd`, and whether either has any ask-on-request signal.

Host and reference app:
- No `/dev/kvm` here, so no local emulator. Android SDK in `~/.cache/android-sdk`, JDKs in `~/toolchains`.
- HomeLabber Android (`/data/home/Homelabber/app/android`): AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2025.12.01 (material3 1.4.0, Expressive), compile and target SDK 36, min SDK 29. Theme in `app/src/main/java/net/nateshome/homelabber/ui/theme/{Color,Palettes,Theme,Type}.kt`; shell in `ui/HomeLabberApp.kt`; release flow in `/data/home/Homelabber/app/.github/workflows/android.yml` and `android/scripts/make-keystore.sh`; its README explains signing, versioning and Obtainium.

## 3. Decisions (fixed unless Nitin changes them)

- D1 No fork. Latch is a normal app holding one root grant. It drives stock engines through their own command lines, database and scripts. No custom Magisk build and no boot image write is needed to adopt Latch.
- D2 Plugins are adapters. `RootEngine` and `XposedFramework` interfaces with capability flags; adapters are compiled into the app (code loaded at runtime would run as root, so none is). What gets downloaded and swapped is the tool itself. `engines.json` lists each tool's upstream release feed, file pattern and tested version range. Version 1 ships complete Magisk and Vector adapters. The app never lists an engine it has no working adapter for.
- D3 Root prompt is built on refused attempts. A small helper module (root, `service.sh`) follows `/cache/magisk.log`. On `su: request rejected (<uid>)` it opens the Ask window, unless that uid has a remembered deny or was asked in the last 60 s (the helper decides this before any window appears). Remember unchecked: Allow writes a 10 minute grant (`until=now+600`), Deny stores nothing. Remember checked: Allow writes `until=0`, Deny writes a policy 1 row. Dismiss or 30 s timeout means deny, nothing stored. Because the first attempt was already refused, the window offers Reopen for the asking app after Allow. Button labels say what happens ("Allow for 10 min", "Always allow", "Deny", "Always deny").
- D4 Engine updates use official files and official scripts only: the Magisk APK from topjohnwu/Magisk releases with its signer certificate pinned (taken from the saved 31.1 APK), the Vector zip from JingMatrix/Vector releases. Latch has no boot image logic of its own. A boot image write is its own screen that names partition and slot, shows the backup state and needs hold-to-confirm. It is never part of "Update all".
- D5 The app id is permanent and brand-free: `net.nateshome.rootmanager`; helper module id `rootmanager_helper`. Everything branded lives in `brand/` (`brand.properties` with name, slug, tagline, repo, seed colour; icon and wordmark resources). CI fails if the brand name appears anywhere else in code or resources. Renaming means editing `brand/`, the README and the GitHub repo name.
- D6 Look: HomeLabber Android is the base (start from a copy of its `ui/theme` and its adaptive shell). Material 3 Expressive components, Material You on by default, HomeLabber's palettes as the fallback. Lucent owner taste rules (`skill://design-language`, LANGUAGE.md section 1) govern restraint, motion, short copy, glyph status, honest states and danger confirms. Status colours stay outside the Material scheme, as in HomeLabber.
- D7 Toolchain is HomeLabber Android's pinned set, compile and target SDK 36, min SDK 29. Android 17 is covered by an API 37 emulator job in CI and a behaviour-change review (Phase 3). Move to target 37 when that toolchain set moves.
- D8 GPL-3.0, public repository (code is ported from Magisk, the KernelSU manager and MMRL, all GPL-3.0). Credits in the README.
- D9 Privacy: raw captures from the tablet never enter git (`fixtures-private/`, gitignored). Committed fixtures are reduced and renamed.
- D10 Latch updates through Obtainium only. The app shows its version and ships no self-updater.
- D11 Kotlin, Compose, one main activity plus the Ask activity. Manual dependency wiring (no Hilt, no KSP). Libraries: libsu, kotlinx.serialization, OkHttp, Coil, material3-adaptive, Roborazzi. Any other dependency needs a line in `STATUS.md` saying why.
- D12 No "reboot to EDL" entry in the reboot menu. Decided 2026-12-05: Nitin reported that the Magisk app's own "Reboot to EDL" does not work on this tablet, and the tablet rules say not to rely on EDL. Do not test it. The other reboot targets stay (reboot, soft reboot, recovery, bootloader, safe mode).

## 4. Architecture

```
buildSrc/            one convention plugin; feature build files stay under 10 lines
brand/               brand.properties, res/ (icon layers, wordmark), github/ (banner, social preview)
core/                shell/ RootShell, LibsuShell, FakeShell, quoting
                     engine/ RootEngine, Capability, models (Grant, Module, EngineStatus, Update)
                     xposed/ XposedFramework, models (XModule, ScopeEntry)
                     registry/ PluginRegistry, engines.json
                     data/ Settings (DataStore), AuditLog (append-only, capped)
                     fake/ FakeEngine, FakeFramework (back previews, screenshots and tests)
ui/                  theme, components, icons, screenshot harness and device matrix
adapter/magisk/      RootEngine for Magisk: status, grants, DenyList, settings, module ops, logs, refused-attempt source, script runner for install, patch, restore, uninstall
adapter/vector/      XposedFramework for Vector through its CLI
feature/root/        Root access (list and detail), DenyList, engine settings, logs
feature/modules/     unified module list and detail, install from file, action runner, console
feature/xposed/      Xposed module enable, scope picker, framework logs and settings
feature/discover/    repositories, browse, module pages, update queue
feature/webui/       module settings pages (WebUI host)
feature/ask/         Ask window, helper module sources (zip built by Gradle)
feature/engines/     engine and framework status, update, install and uninstall flows
feature/hide/        Hide root: HMA-OSS and Play Integrity Fork cards, hidden-apps switches (DenyList + HMA-OSS config), self-test, `hide.json` catalog, `HideUpdates`
app/                 MainActivity, navigation, wiring, Home, Settings, Setup checks
tools/               record-fixtures.sh, tablet-check.sh, check-brand.sh, contact-sheet, rootprobe/ (tiny test app that asks for root)
docs/parity/         magisk.md, mmrl.md, vector.md
```

Rules: features depend on `core` and `ui` only, never on an adapter or another feature. Only `app` knows the adapters. All root commands go through `RootShell` with the shared quoting helper; module ids and package names are validated before use. Adding an engine later means one new `adapter/<name>` module and one registry entry.

## 5. Gates (Nitin decides; one form each)

- G1, before Phase 0: create public repo `nphil/latch` under GPL-3.0; allow installing Latch test builds, the helper module and the probe app on the tablet over SSH; allow adding Latch's root grant over SSH; allow one batched tablet reboot per test checkpoint, announced first.
- G2, after Phase 1: pick the icon from three concepts; approve the look from the contact sheets.
- G3, each release: publish signed release N (short change list).
- G4, Phase 6: remove the Magisk app, MMRL and WebUI X.
- G5, separate every time: any boot image write on the tablet (engine update, uninstall or switch). Exact partition and slot, per `AGENTS.md`. No phase below needs one.

## 6. Phases

### Phase 0: setup (orchestrator, plus 3 scouts and 1 sonic in parallel)

1. G1.
2. `git init`. Scaffold from HomeLabber Android: Gradle wrapper, version catalog, signing setup, keystore script, release workflow, adjusted to this repo (project at repo root, tags `v<version>`, one universal APK per release). Create the module skeleton of section 4 and `brand/brand.properties`.
3. Shallow-clone references into `~/.cache/latch-ref/`: Magisk `v31.1`, Vector `v2.2`, MMRL (latest tag), KernelSU (for its manager's WebUI code and `js/` library), MMRL WebUI X.
4. sonic: `tools/record-fixtures.sh` runs read-only on the tablet and writes raw output to `fixtures-private/`: `magisk -v/-V`, table dumps, module folders and `module.prop` files, every Vector CLI read command with `--json`, `pm list packages -U`, sample log lines. Then reduce to small renamed fixtures under `core/src/test/resources/fixtures/`.
5. Three scouts, one per app, from the clones: `docs/parity/{magisk,mmrl,vector}.md`. One row per user-visible feature: id, what it does, upstream file, Latch screen, test. 80 lines or fewer each.

Done when: the empty app builds on the worker, fixtures exist, three parity files exist, `STATUS.md` created.

### Phase 1: contracts, design system, three hero screens (2 helpers, then G2)

- 1A `core`: everything listed for `core/` in section 4, with unit tests against the fixtures. `FakeShell` replays recorded command output. Brand object read from build config.
- 1B `ui` and `app` shell: theme copied from HomeLabber and adapted; adaptive shell (navigation rail when wide, bottom bar when compact; list-detail panes); shared components (status pill, module row, section card, console view, hold-to-confirm danger button, empty, error and stale states); icon set as Compose vectors; Roborazzi harness with the matrix phone 412x915, tablet 1358x906, tablet 906x1358, each light and dark, plus 200% text for hero screens. Three hero screens on fake data: Home, Modules (list and detail), the Ask window. Three icon concepts built from simple geometry (circles, rounded bars), each as adaptive foreground, background and monochrome layers, rendered on a home screen, in the Ask window and on a GitHub banner. No shields, padlocks or Android mascots.
- Join: full build, contact sheets, then G2. Apply G2 feedback before Phase 2.

Done when: G2 answered and applied; contracts frozen (later changes go through the orchestrator).

### Phase 2: features (two waves of helpers, 4 at a time)

Wave 1:
- S1 `adapter/magisk`: status and version; grants read, write, expire, delete with uid to app mapping for every user; DenyList; engine settings from the parity file; module operations (list, enable, disable, remove, restore, install zip, run action); log reading; refused-attempt parsing. Tests: fixtures through `FakeShell`, including multi-user uids and malformed rows.
- S2 `adapter/vector`: all CLI commands of section 2 mapped to `XposedFramework`; Xposed module discovery from installed APKs (legacy metadata and `META-INF/xposed`), recommended scope. Tests: CLI JSON fixtures, CLI missing, daemon down.
- S3 `feature/webui`: port the KernelSU manager's WebUI host: local asset loading, the `ksu` object with every call listed in section 2 plus the rest of that library, app icon scheme, encore's `config.json`. The bridge exists only for pages from an installed module's own folder; other URLs open outside. Acceptance: AshLooper, encore and stevenblock pages work on the tablet (checked in Phase 3).
- S4 `feature/ask`: helper module (`service.sh` follows the log, applies the D3 skip rules, starts the Ask activity as root for the right user; log path and pattern come from a config file the active adapter writes), Ask activity per D3 (themed compact window, app icon, name, package, remember checkbox, Reopen after Allow, request queue, touch filtering against overlays, not exported), `tools/rootprobe`. Tests: the decision state machine and the skip rules.

Wave 2:
- S5 `feature/root`: Root access list and detail (allow, restricted, deny, expiry, revoke, refused attempts), DenyList, engine settings, logs.
- S6 `feature/modules`: one list for root and Xposed modules with filters; detail pane with enable, remove, update, action, settings page and, for Xposed modules, the scope entry; install from file; console (port Magisk's `terminal/` package); pending-reboot state.
- S7 `feature/xposed`: enable, scope picker (search, icons, recommended, system framework), framework logs, settings, backup and restore.
- S8 `feature/discover`: MMRL repository format, add and remove by URL, browse and search, module page (description, versions, changelog), install, blacklist warning, update queue that merges repository versions with each module's own update file; Xposed module repository; APK installs through root `pm install`.

Wave 3:
- S9 `feature/engines` with the script runner in `adapter/magisk`: release feeds with caching, download with certificate pin and SHA-256 shown, Magisk patch-a-file, direct install, restore images and uninstall through the official scripts behind the D4 screen; Vector update as a module install; tested-version range from `engines.json` with a warning beyond it.
- S10 `app`: Home (engine and framework cards, needs-attention list, reboot menu), Settings (theme, Material You, ask behaviour, repositories, backup and restore of Latch's own settings), Setup checks (root grant, helper running, HyperOS permissions with one-tap fix through root), audit log screen, deep links for every screen (used by `tablet-check.sh`).
- `feature/hide` (research in `docs/root-hide-research.md`): everything is user-tapped and goes through the verified download path. HMA-OSS config edits are in place with a one-time backup (`config.json.pre-edit.bak`), a checksum guard and a read-back, only when config version 95 and the module is active. DenyList Enforce is a visible tap, never automatic. `app` merges `HideUpdates` into `AppGraph.moduleUpdates` (Modules rows, Home count) and verifies a release's published SHA-256 before install.

Every slice: screens get screenshot tests on fake data for the full matrix; every parity row it covers is ticked in `docs/parity/`.

Done when: full build green on the worker; every parity row is ticked or listed as a waiver for Nitin.

### Phase 3: integration and hardening (orchestrator, 1 reviewer, 1-2 helpers for fixes)

1. `reviewer` on the three risky areas only: Ask flow, WebUI bridge, script runner. Fix findings.
2. Tablet checkpoint in companion mode (Magisk app still installed), one `tablet-check.sh` run plus one announced reboot:
   - Ask flow with `rootprobe`, six cases: allow for 10 min, deny, always allow, always deny, revoke, grant survives reboot. The window must appear with Latch not running.
   - The three module settings pages; each module action; enable and disable a module; Vector scope change and read-back.
   - Patch-a-file on a stock image copy only; compare the unpacked result with the official app's output. Nothing is flashed.
3. HyperOS checklist, each with evidence in `docs/hyperos.md`: Ask window over another app (if blocked, grant the MIUI background pop-up and autostart app-ops through root and re-test; last resort is a notification with actions); split screen and freeform; root `pm install` without the HyperOS installer dialog; forced dark switched off for the app; edge-to-edge with gestures and with three buttons; helper alive after reboot and after a day idle, with Home showing the true state; density 377 and 200% text without clipped or overlapping text; themed icon layer present.
4. Android 17: CI job on an API 37 emulator (app starts, shows the honest "no root" state, screenshots); read the official behaviour-change pages once and record what applies in `docs/android17.md`.
5. Accessibility: content descriptions, 48 dp targets, contrast, TalkBack order on the Ask window.
6. Start-up and scrolling on the tablet: request the panel's fastest refresh mode as HomeLabber does; lists keyed and lazy.

Done when: all of the above have evidence; remaining gaps are written in `STATUS.md` in plain words.

### Phase 4: branding and release pipeline (1 helper, then G3)

- README with banner, the tablet Modules screenshot and the Ask window, what it does, what it needs, credits, licence; social preview; GitHub description "Root access, modules, and updates in one Android app."
- Create the repo (G1), generate the release keystore with the copied script, add the two repository secrets, tell Nitin where the keystore file is and that losing it breaks updates.
- Workflows: pull request and push run build, unit tests, screenshots, lint, brand check and the emulator jobs. Releases are started by hand only.
- G3, then the first release. Give Nitin the Obtainium steps: source GitHub, the repo URL, one APK per release.

### Phase 5: trial (Nitin uses it beside the Magisk app)

Collect feedback in `STATUS.md`; fix in batches; one release per batch (G3 each).

### Phase 6: switch-over (G4)

Before: no open blocker; every parity row ticked or waived by Nitin; the six Ask cases pass on the current release; helper survives reboot; Termux still has root; `Magisk-v31.1.apk` (or the matching version) copied to the tablet's Download folder; Latch settings exported.
Do: uninstall MMRL, WebUI X and the Magisk app. The engine is not touched and nothing is flashed.
Check after one reboot: Termux `su -c id` works, Latch lists grants, the Ask flow works, module pages open.
Undo: install the saved Magisk APK; it is the manager again at once.
Then add Latch to the adoption ledger in `skill://design-language` (Material 3 Expressive, HomeLabber lineage, Lucent taste rules).

### Phase 7: later, each one its own decision

- 7a Blocking prompt and root-use history. Spike: a `su` wrapper earlier in `PATH` than `/debug_ramdisk` (for example in `/product/bin`) that asks a root helper over a socket and then runs the real `su`. Go only if: apps calling `su` by name hit it; an already granted app sees no measurable delay; any error falls back to the real `su`; SELinux is clean on HyperOS; verified with Termux, one libsu app and one app using an absolute path.
- 7b KernelSU adapter, 7c APatch adapter. Spike first on the two unverified points in section 2. Switching the tablet's engine is a boot image or kernel change: G5 and Nitin's separate decision.
- 7d Other Xposed frameworks.
- 7e Target SDK 37.

## 7. Tests

- Unit tests on the JVM (adapters against fixtures, parsers, grant expiry math, Ask state machine, quoting, brand check): seconds, run by helpers.
- Screenshot tests (Roborazzi) for every screen across the matrix.
- CI: build, unit, screenshots, lint, brand check, emulator smoke on API 36 and 37.
- Tablet checkpoints through `tools/tablet-check.sh`.
- Not testable before first real use: direct install of a new Magisk version. It first runs when a new Magisk release exists and Nitin approves (G5); the rollback is the stock image backup the official script keeps plus the saved previous APK.

## 8. Known limits to tell Nitin plainly

- The first root attempt of a new app is refused, then the Ask window appears; the app may need Reopen. A fully blocking prompt is 7a.
- No history of granted root uses on stock Magisk; refused attempts and Latch's own actions are logged. 7a would add it.
- KernelSU and APatch are not supported until 7b and 7c are done and tested.
