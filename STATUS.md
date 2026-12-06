# Latch status

Updated 2026-12-05 21:15 EST. Resume point: **Phase 2** (wave 1 join pending; wave 2 started early).

## Done
- G1 granted (repo, installs over SSH, root grant over SSH, one announced reboot per checkpoint).
- Phase 0: refs in `~/.cache/latch-ref/` (magisk v31.1, vector v2.2, mmrl v34410, kernelsu HEAD, webuix HEAD); scaffold (buildSrc plugins `rootmgr.android.{library,compose,application}`, all section-4 modules empty); fixtures in `core/src/test/resources/fixtures/` (Magisk 31.1, Vector CLI at `/data/adb/modules/zygisk_vector/cli`); `docs/parity/{magisk,mmrl,vector}.md`; empty app builds; brand check passes.

- Phase 1 + G2: icon A chosen; look approved with changes (one-row Install/Browse, simplicity, glyphs over text, Material You). Rules in `ui/DESIGN.md`.
- Wave 1: S1 adapter/magisk (43 tests), S2 adapter/vector (done).

## In flight
- S3 feature/webui, S4 feature/ask, S5 feature/root, S6 feature/modules (wave 2 features need only core+ui, so started early).

## Next
- Wave 1/2 joins (full build, parity ticks), then S7 xposed, S8 discover, then wave 3 (S9 engines, S10 app).

## Decisions
- Builds run on this server (`nice`), not `run_on_worker`: workers have no Android SDK (Proxmox) or failed to write `$HOME/.cache` (unRAID worker). Command: `JAVA_HOME=/data/home/toolchains/jdk21 ANDROID_HOME=/data/home/.cache/android-sdk nice -n 10 ./gradlew assembleDebug testDebugUnitTest`.
- Catalog: AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2025.12.01, libsu 6.0.0, material3-adaptive 1.1.0, Roborazzi 1.52.0, Robolectric 4.14.1 (Robolectric is needed by Roborazzi).
- Brand seed colour #3D6A8A (placeholder until G2).
- Release signing env: `ROOTMGR_KEYSTORE`, `ROOTMGR_KEYSTORE_PASSWORD`, optional `ROOTMGR_KEY_ALIAS`/`ROOTMGR_KEY_PASSWORD`.

- Material 3 Expressive APIs are internal in material3 1.4.0 (1.5 needs SDK 37, blocked by D7): expressive look from public shapes/type/motion.
- Added `OpError.NotRunning` (Vector daemon down) and `SettingKey.ROOT_ACCESS` to core.
- Vector CLI is `/data/adb/modules/zygisk_vector/cli` (PLAN section 2 says `bin/cli`).
- Shell destinations: Home, Root, Modules, Xposed, Settings; Discover reached from Modules > Browse.
- Magisk boot-image flows (install/restore/uninstall/fix env) belong to S9.
- `app` uses `androidx-biometric` + `androidx-fragment` (already in the catalog): BiometricPrompt for the require-auth-for-grants switch and boot-image flows needs a `FragmentActivity`. DNS over HTTPS is a small in-app `Dns` over Cloudflare's JSON endpoint (no `okhttp-dnsoverhttps`).
- Home (hero, needs-attention list, reboot menu) lives in `app`, not `ui`; Setup checks, Audit log and Settings too. Deep links: `rootmanager://<home|root[/uid]|denylist|modules[/id]|xposed|scope/<pkg>|discover[/browse|repos|updates|xposed]|engines|settings|setup|audit|ask-preview>`; debug builds also take `demo/on|off`.

## Open contract requests
- none
