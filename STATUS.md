# Latch status

Updated 2026-12-05 20:20 EST. Resume point: **Phase 1** (dispatch 1A core and 1B ui/app shell).

## Done
- G1 granted (repo, installs over SSH, root grant over SSH, one announced reboot per checkpoint).
- Phase 0: refs in `~/.cache/latch-ref/` (magisk v31.1, vector v2.2, mmrl v34410, kernelsu HEAD, webuix HEAD); scaffold (buildSrc plugins `rootmgr.android.{library,compose,application}`, all section-4 modules empty); fixtures in `core/src/test/resources/fixtures/` (Magisk 31.1, Vector CLI at `/data/adb/modules/zygisk_vector/cli`); `docs/parity/{magisk,mmrl,vector}.md`; empty app builds; brand check passes.

## In flight
- nothing

## Next
- Phase 1: 1A core, 1B ui + app shell, then join (full build, contact sheets), then G2.

## Decisions
- Builds run on this server (`nice`), not `run_on_worker`: workers have no Android SDK (Proxmox) or failed to write `$HOME/.cache` (unRAID worker). Command: `JAVA_HOME=/data/home/toolchains/jdk21 ANDROID_HOME=/data/home/.cache/android-sdk nice -n 10 ./gradlew assembleDebug testDebugUnitTest`.
- Catalog: AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2025.12.01, libsu 6.0.0, material3-adaptive 1.1.0, Roborazzi 1.52.0, Robolectric 4.14.1 (Robolectric is needed by Roborazzi).
- Brand seed colour #3D6A8A (placeholder until G2).
- Release signing env: `ROOTMGR_KEYSTORE`, `ROOTMGR_KEYSTORE_PASSWORD`, optional `ROOTMGR_KEY_ALIAS`/`ROOTMGR_KEY_PASSWORD`.

## Open contract requests
- none
