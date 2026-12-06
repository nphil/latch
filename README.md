# Latch

Root, modules and updates in one place: one Android app that drives stock root tools (Magisk and Vector today). See `PLAN.md`.

Licence: GPL-3.0 (see `LICENSE`). Releases are signed APKs published to GitHub; install and update through Obtainium.

## Build

`./gradlew assembleDebug testDebugUnitTest`. The release keystore never lives in the repo: `tools/make-keystore.sh` makes one, and CI reads it from the secrets `ANDROID_KEYSTORE_BASE64` and `ANDROID_KEYSTORE_PASSWORD`.

## Credits

Code and ideas are ported from these GPL-3.0 projects, with their copyright notices kept on ported files:

- [Magisk](https://github.com/topjohnwu/Magisk) (topjohnwu)
- [KernelSU](https://github.com/tiann/KernelSU) manager
- [MMRL](https://github.com/MMRLApp/MMRL)
- [Vector](https://github.com/JingMatrix/Vector) (JingMatrix)
