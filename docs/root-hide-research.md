**Short answer:** Magisk's built-in DenyList is weak for hiding root. The best practical stack for your Pad is built-in Zygisk, plus HMA-OSS for hiding apps from the app list, plus Play Integrity Fork. On an unlocked bootloader, the best Play Integrity result you can realistically get is BASIC, not DEVICE or STRONG.

**1. What DenyList does and doesn't hide**
- It undoes Magisk's file changes for the apps you list. Alone, with Enforce OFF, it does nothing.
- It does not hide: Zygisk, modules, system properties, the installed-app list, the Magisk or Latch apps, or `su` on the PATH.
- Magisk 31.1 (25 Oct 2026, official changelog) removed app hiding. The Magisk app can no longer be renamed or hidden. Magisk will not reinstall it automatically if you delete it.

**2. Best-in-class layers (as of 14 Dec 2026)**
- **Process hiding (Zygisk):** Built-in Zygisk is fine on Magisk 31.1. Zygisk Next (Dr-TSNG, v1.5.3, 7 Nov 2026) and NeoZygisk (JingMatrix, v2.4, 8 Aug 2026, open source, secondary source) are alternatives, but you must turn built-in Zygisk off for them. Shamiko (LSPosed, v1.2.5, last release June 2025, closed) is stale.
- **App-list hiding:** HMA-OSS (frknkrc44, open source, GPL, Zygisk module, latest oss-179, 11 Dec 2026). It no longer needs LSPosed or Vector. Closed HMA 3.8.3 (Dr-TSNG, 1 Aug 2026) crashes on Vector (JingMatrix/Vector issue #729).
- **Play Integrity:** Play Integrity Fork (osm0sis, v19, 3 Nov 2026, open source). Original PlayIntegrityFix is gone (404).
- **Key attestation (DEVICE verdict):** TEESimulator (JingMatrix, GPL, v4.0 Aug 2026, secondary) needs your own keybox. TrickyStoreOSS (beakthoven, v3.1.0, 25 Aug 2026, open source) is the alternative. Spoofing this is not sanctioned and may breach Google's terms.
- **Kernel hiding (SUSFS):** Requires a SUSFS-patched kernel and is KernelSU-only. Not usable on Magisk. [Unverified against primary source.]
- **Vector (JingMatrix, v2.2, 4 Aug 2026):** Still the Xposed framework you use. Works with HMA-OSS? [Unverified; HMA-OSS does not need it.]

**3. Detector apps to test with**
- **Native Root Detector** (`com.reveny.nativecheck`, v7.7.0, 12 Apr 2026, open source): checks native root traces. Enable its experimental settings first.
- **Duck Detector** (`com.eltavine.duckdetector`, 3 Dec 2026, open source): the strictest of the group.
- **Hunter** (`com.zhenxi.hunter`, v6.72, 30 Aug 2026): broad environment check.
- **Magisk Detector** (`io.github.vvb2060.magiskdetector`, v3.0, 2022): looks for Magisk traces. Old.
- **Key Attestation** (`io.github.vvb2060.keyattestation`, v1.8.4, Feb 2025): checks attestation.
- **Play Integrity API Checker** (`gr.nikolasspyr.integritycheck`, v2.2): shows your verdict.
- **Applist Detector** (`com.tsng.applistdetector`, v2.4, 2022): tests whether apps can see your app list.

**4. Recommendation for this setup**
1. Keep built-in Zygisk ON. Turn DenyList **Enforce ON** (checked 2026-12-15 against PlayIntegrityFork's README: Enforce is wanted with Magisk's built-in Zygisk unless Shamiko, Zygisk Assistant, NoHello or Treat Wheel is installed; Enforce is what makes the DenyList act at all). Keep `com.google.android.gms`, `gsf` and `vending` off the list; PIF itself adds only the DroidGuard process `com.google.android.gms.unstable` when it needs it. HMA-OSS's docs say nothing about the DenyList: it hides apps from app lists only, not Magisk traces.
2. Install HMA-OSS and set it to hide the Magisk and Latch packages, plus apps you want blind.
3. Install Play Integrity Fork. Expect BASIC only. Skip keybox spoofing unless you accept the risk.
4. Build for Latch, in this order:
   - (a) **"Hide root" setup screen:** checks that Zygisk, HMA-OSS and Play Integrity Fork are present and reports the status of each.
   - (b) **Per-app toggle:** one switch that adds an app to both the Magisk DenyList and HMA-OSS together.
   - (c) **"What can this app see" self-test:** runs package-visibility checks like those in the detectors above.
   - (d) **Hiding the manager:** HMA-OSS can hide Latch and the official Magisk app from chosen apps. Trade-off: the official Magisk app is your root-use recorder, so hiding it does not stop the recorder from working, but you lose easy access to its log if you uninstall it.

**Unverified or not checked**
- Latch source code (`feature/root`, `adapter/magisk`) not read.
- Shamiko 1.2.5 year (secondary says June 2025).
- Vector and HMA-OSS coexistence.
- Secondary sources used: droidrooter.com, thecustomrom.com, magisk.dev, privacyportal.co.uk.

**Next step:** nothing needed from you yet. Tell me if you want me to read Latch's root screen next.
## How the app does it now (2026-12-15)
- HMA-OSS status comes from `/data/misc/hide_my_applist_*/status.json` (`workMode` 1 = active), never from `config.json`.
- `config.json` only exists after HMA-OSS's own app saves a setting; its service watches that path, so a file created by anyone else is ignored until a reboot. The Hide root screen therefore shows "Open HMA-OSS once to finish setup" and edits the config only once it exists (hash check, one-time backup, read-back).
- "Needs reboot" is shown only for a pending `modules_update/<id>` or a remove flag.
- Until the config exists, the per-app switch changes the Magisk DenyList only.
