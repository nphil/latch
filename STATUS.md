# Latch status

Updated 2026-12-15 20:20 EST. Resume point: **Phase 5 trial**. v0.1.6 released (versionCode 40): one home per destination (`docs/ia-plan.md`), Modules hub, Show labels, resizable remembered list pane, Hide root live HMA state + queued toggles, root shell subshell wrapper. Device checks before release: e2e update 37/37 on the new layout, all main screens, alignment. Open: Home took over 3.5 s to leave "Loading" on one cold open (not investigated); Hide root effectiveness against real detector apps not tested; backlog WebUI X extras + VX-26.

## Done
- G1 granted; Phase 0 (refs, scaffold, fixtures, parity maps).
- Phase 1 + G2: icon A; look approved with changes (one-row Install/Browse, simplicity, glyphs, Material You). Rules in `ui/DESIGN.md`.
- Phase 2: all slices S1-S10 built; full build, unit tests, lint, brand check green (commit a520532). Parity status column in `docs/parity/*`.

## v0.1.4 batch (released 2026-12-15, versionCode 29)
- Root-use notices: helper 1.4 (inotify on the recorder log, drops a copy into the app cache, broadcast) + `RootUseReceiver` (no root); global Toast/Notification/Off + per-app switch. Verified on tablet while locked: toasts posted, su latency normal. Helper 1.3 had a feedback loop (never released).
- Update flow: install ledger, pending-reboot = installed, sha-keyed download cache, Update all with one summary, Try again; details in Decisions.
- Hide root (`feature/hide`): one way in (a "Hidden apps" card at the top) then a Protection group (Zygisk, Hide from app lists, Enforce DenyList, Play Integrity) and quiet links (Check an app, Advanced: DenyList processes, Open HMA-OSS, Refresh fingerprint). The Hidden apps list reads the DenyList and HMA-OSS live on every open and every return to the screen; an app hidden in only one place (say, added inside HMA-OSS) shows what is missing and a "Hide fully" tap that adds the other half without touching the user's other HMA-OSS settings. Enforce DenyList is controlled only here. Each switch is one unit (DenyList plus HMA-OSS) written one at a time in tap order; the switch flips at once with a progress bar, a settings file that moved is read again and retried up to 3 times, and on a final failure the DenyList change is undone and the row says "Couldn't update HMA-OSS. Try again". The write script runs in a subshell because a bare `exit` ends the shared root shell and made every successful write look like a failure. Wiring in `app` (deep link `hide`, module installs through the Modules console with the published SHA-256 checked, grant re-sync, updates via `UpdateFeed.addSource`) is done; entry points and the new `onOpenEngines` callback follow `docs/ia-plan.md`. Not tried on the tablet since the Hidden apps rework. DenyList Enforce should be on (Play Integrity Fork's README; see `docs/root-hide-research.md`).
- Look: "Calm Lucent" + subtle colour (Nitin's pick 2026-12-14), rules in `ui/DESIGN.md`.
- Device checks before release: `tools/e2e-update.sh` 37/37, toast seen on screen, no shadows (NoShadowTest), real icons. Tablet had test build rc3 (27); helper 1.4 running from /data/local/tmp/h14 until reboot, and installed for next boot (after a reboot delete /data/local/tmp/h14).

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
- Update flow (one tap = download once, install once, one result, the row leaves the list):
  - Why it repeated (tablet audit log: the same sha handed off 3-4 times within 40 s): the feed was never reloaded after an install; a failed install left no reason and no retry, and its file was deleted so each retry downloaded again; the catalogue can overstate a release (GMR lists nano-ndk 60507 whose zip says 8.5, while the module's own feed offers 9.3), so the offer never cleared.
  - `UpdateFeed.installs` is the single ledger (Installing / Failed(reason)). Modules reports through `ModulesCallbacks.onInstallStarted/onInstallFinished`; success reloads the installed list and the row leaves at once.
  - Pending reboot counts as installed: Magisk copies `module.prop` into `modules/<id>/` at install time, so the versionCode rule drops the offer. Modules rows say "Reboot to apply" and show no Update button; the Updates tab has a "Reboot to apply" banner.
  - Downloads: `ArtifactStore` (discover) keys files by module + version + zip URL and reuses one only when its recorded sha matches; Modules' Update button shares that cache (`ZipFetcher(id, update, dest)`). Hand-off order: sha check, `ZipInspect.refusal` (wrong module id, or not newer than installed), audit, trust, install. A zip that installs but leaves the module below the offered code is recorded (`DiscoverStore.overstated`) and never offered again.
  - Trust: `DiscoverStore.origins` is a set per module (`trustOrigin` adds, never replaces); approving a source is asked once and remembered.
  - Update all: one batch downloads then hands over in order; the Modules console shows one summary ("3 updated, reboot to apply") and one "Try again" that re-runs only the failed installs.
  - Xposed APKs: the verified APK is cached by sha, kept after a failed `pm install`, deleted on success or refusal; the page shows "Try again".
  - Engines / Vector: `ReleaseDownloader` reuses a published file after re-hashing and re-checking pin/checksum; a failed run keeps its file; the console has "Try again" (module and fix runs re-run, boot image writes return to the confirm page). `PendingInstalls` (file in app files dir, tied to the kernel boot id) records an installed engine/Vector release; the card shows "Reboot to apply" and Home stops offering it until the reboot.
  - Extra sources: `UpdateFeed.addSource(name, Flow<Map<String, Update>>, trusted = true, expectedSha256 = null)` lets another feature (Hide-root modules) feed the same Updates list, Home count and Update all. Offers carry no version code: one counts while the module's `module.prop` version differs from `Update.latest` (leading "v" ignored), so a pending-reboot install drops off at once; an install that leaves another version name is recorded as overstated. The origin shows as the project's GitHub (`owner/repo`); an untrusted source waits for approval like a repository.
  - Published checksums: with `expectedSha256` (url -> published SHA-256 or null), `ArtifactStore.obtain` enforces it for every path that downloads that source's zips (Updates row, Update all, Modules row, retries, reused cache files): a different hash refuses the file and deletes it; a missing digest stops the row at "No checksum is published" with the SHA-256 and a "Confirm and install" button (`DiscoverViewModel.confirmDigest`); the Modules row refuses with a pointer to Modules > Updates until that exact file is confirmed. The module page's own fingerprint step counts as the confirmation. Ownership of an address is remembered from the offer, so a retry after the offer has gone is still checked. `AppGraph.fetchZip` keeps its own check only for Hide screen installs of releases never offered as an update.
  - Catalogue pieces (`docs/ia-plan.md`): Discover has no tab strip or header of its own. The app composes `ModulesDestinations.Installed`, `DiscoverDestinations.Updates` and `.Browse` under one Modules header with Installed | Updates | Browse, and opens `.Sources` (repositories) and `.XposedStore` as pages with a back arrow. Install from file is one hook, `ModulesDestinations.rememberInstallFromFile` (null when the engine cannot install), placed by the app in the header. Options live in the content: Browse has Refresh, sort and view beside Search; Updates has "Checked X ago" with a Refresh button. Words: Refresh (never Check now / Reload), Done to leave a console, Open WebUI, Apps N. Engine cards get Settings and Logs rows from `EnginesEnvironment.onOpenSettings/onOpenLogs(engineId)`; a null callback hides the row.

## Open contract requests
- none

- Hide root (`feature/hide`): wired in `app` (deep link `hide`, one entry, the Hide root card on the Root tab (Hide root > Advanced opens the DenyList; deep link `denylist` lands there), module installs through the Modules console with the release's published SHA-256 checked, grant changes re-sync HMA-OSS's root-tool list). Its updates (`HideUpdates`) feed the Modules rows, the Home count, the Modules > Updates list and "Update all" through `UpdateFeed.addSource` (published SHA-256 enforced for each, see "Published checksums" above). Not tried on the tablet. DenyList Enforce is a user tap with an "Enforce on" hint, per Play Integrity Fork's README (see `docs/root-hide-research.md`).
