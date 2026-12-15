**Audit of Latch UI redundancies (read-only, from code; nothing built or edited)**

**P1: duplicate entries**
1. **Hide root has 4 entries.** They are the Home "Hide root" button (`app/home/HomeScreen.kt:366`), the Root list card (`feature/root/RootScreens.kt:163-164`), the Settings row (`app/settings/SettingsScreen.kt:530`) and the DenyList header icon (`RootScreens.kt:158`, which leads to a sibling screen). The three Hide entries use different glyphs: Home and Settings use `Hooks`, Root uses `Root`.
   - Fix: the Root tab card is the home for Hide root. Remove the Settings row (:530) and the Home button (:366).
   - Home may keep one status line, "Root hidden from N apps", that links to Hide.
   - Remove `onOpenHide` from `SettingsActions` and `HomeActions`.
2. **DenyList has two doors and Hide has a third.** The Root header icon (`RootScreens.kt:158`) opens the DenyList. `HideScreens.kt:178` has a "DenyList" row, and `:231` has a "Hidden apps" row. Settings has no DenyList entry, but `Dest.DENYLIST` is a deep link only.
   - Fix: DenyList belongs inside Hide root, as "Hidden apps / DenyList" under one label. Drop the Root header icon, and drop `Dest.DENYLIST` and `RootSection.DENYLIST` as separate destinations.
3. **Engines has 4 entries.** Home has two pills (`HomeScreen.kt:209-216`) plus the attention row (:274). Settings has a row at `SettingsScreen.kt:545`.
   - Fix: Home keeps a single pill row (Root and Xposed pills lead to Engines). Move the Settings row's remaining value into the Engines screen.
   - Home's "Needs attention" row "Update" action is the contextual shortcut. Delete the Settings row.
4. **Updates has 4 paths.** They are Home's attention row and the Modules tile badge (`HomeScreen.kt:345`, `:274`), Modules "Browse" (`ModulesContent.kt:228`, which opens Discover's default tab), and the Discover "Updates" tab. Settings "Repositories" (`SettingsScreen.kt:546`) opens Discover's Repos tab.
   - Fix: canonical home is Modules, with segments "Installed | Updates | Browse". Discover is not its own screen. Repos and the Xposed store become sub-pages of Browse, reached by a "Sources" header action.
   - Remove the Settings "Repositories" row (it is the same Repos screen). Keep the Home count as the one shortcut.
5. **Setup checks.** The Home pill (:208) and the attention row (:274) both lead there, and Settings (:531) is a third entry. Audit log appears only under Settings, which is fine.
   - Fix: canonical home is Settings, as "Diagnostics" (Setup checks and Audit log together). Home keeps only the attention row. Make the "No root access" pill open Engines, not Setup.

**P1: same setting in several places**
6. **Notifications are configured in three places:** the global "Root use notices" (`SettingsScreen.kt:521`), the per-app toggle "Notify when it uses root" (`RootScreens.kt:243`), and the engine "Notification" choice (`EngineSettingsScreen.kt:~109`).
   - Fix: keep the global and per-app items, and say "default for apps" on the global one. Move the engine toast/status-bar choice next to the global one, or label it "Magisk-style alert".
7. **Enforce DenyList** can be toggled in Engine settings (`EngineSettingsScreen.kt:90`) and via "Turn on Enforce" in Hide (`HideScreens.kt:184`). Zygisk lives only in Engine settings.
   - Fix: keep Zygisk and Enforce together in Hide root, with Zygisk shown as a prerequisite row there. Delete both from Engine settings.
8. **Xposed logs and settings** are reached from the Engines cards (`EnginesScreen.kt:110-111`), at depth 2 under HOME. Root has its own Logs header icon (`RootScreens.kt:160`) and Root Engine settings (:159). Two "engine settings" screens exist, one for Root and one for Xposed.
   - Fix: group them all under Engines, with one card per engine containing "Settings" and "Logs".
   - Remove the Root header's Logs and Engine-settings icons, and keep per-app logging inside the app detail.

**P2: consistent naming and glyphs**
9. **`AppIcons.Hooks` is overloaded.** It means Xposed pill, Hide root, Engines, DenyList, Hidden apps, "Apps $it" scope (`ModulesContent.kt:343`), "Choose apps" and framework logs. `Root` is used for the Root tile, the Hide row, the DenyList row and the Settings "device lock" toggle (:529).
   - Fix: give each concept one glyph (Engines, Hide, Apps, Xposed) and stop reusing these.
10. **`Discover` glyph is reused as a Material-You toggle** (`SettingsScreen.kt:494`), for the Modules "Browse" button, the Repositories row and "Open module" (`QueueScreen.kt:220`). Use a dedicated glyph for each.
11. **Different words for the same action.** "Check for updates" (Engines, Hide) and "Check now" (Updates) are one action. So are "Check again" (Setup), "Reload" (Xposed) and "Refresh". "Save log" is also repeated across Root, Xposed, Engines and Modules, which is fine. "Done" and "Close" for the same exit (`ConsoleScreen.kt` in engines vs modules). Standardise on "Refresh" and "Done".
12. **Button text differs between spots.** "Install" (Modules, from file) and "Install" (Hide) differ in meaning. Modules "Apps N" is really "Scope". "Open" (WebUI) should say "Open WebUI".

**P2: dead ends and surprising back**
13. **Back from DenyList launched via Hide lands on the Root list, not Hide.** `RootDestinations.kt:60-62` sets `section = ROOT` for the internal back handler, while `AppRoot` expects `nav.back()`. Same for Root engine settings, logs and the picker. Fix: after removing DenyList as a Root section (item 2) this goes away. Make the other sections route Back through the navigator.
14. **Modules "Browse" is a dead end.** It opens Discover in the Modules tab, and the screen's own back is not the tab, so Back returns to a stale scroll state. Depth 1 is shown for what is conceptually a sibling.
15. **Audit and Setup screens only have Back.** They are fine, but Audit has no empty-state action.
16. **"Ask preview" and "demo" destinations** (`Navigator.kt:23-24`) are reachable only by deep link. Keep them out of normal UI, as now.

**P2: unlabelled header icons**
17. **The Root header has four glyph-only buttons:** Add, DenyList, Engine settings, Logs (`RootScreens.kt:157-160`). Fix: keep "Add an app" as a visible labelled "+ Add app" button. Move the other three into a labelled "More" overflow, or drop them per items 2 and 8.
18. **Discover has icon-only Refresh, "Check now" and "Reload"** (`DiscoverDestinations.kt:173-179`). The Xposed logs header has Reload, Save and More (`LogsContent.kt:68-72`). Fix: use one labelled overflow with the same wording everywhere.

**Proposed information architecture (4 tabs)**
- **Home:** status pills (Root, Xposed → Engines); "Needs attention" (update, reboot, setup problem); module and root counts; reboot menu.
- **Root:** app list with grants, "+ Add app", search, and one "Hide root" card; per-app detail (allow, restricted, notice, logging, expiry).
- **Root > Hide root:** Hidden apps/DenyList, Zygisk, Enforce DenyList, Check an app, HMA-OSS, fingerprint.
- **Modules:** Installed | Updates | Browse. Sources (repos, Xposed store) and Install-from-file are header actions. Per-module Apps (scope) and Run, Open WebUI.
- **Engines:** one card per engine, with install, repair, "Settings", "Logs" and the Xposed settings. Engines is a sub-screen of Home, not duplicated elsewhere.
- **Settings > Appearance:** theme, Material You, language.
- **Settings > Notifications and security:** notices default, device-lock confirm, ask timeout.
- **Settings > Updates and downloads:** channel, DoH, download folder, random names.
- **Settings > Data:** backup and restore.
- **Settings > Diagnostics:** Setup checks, Audit log.
- **Settings > About:** version, changelog, credits.
- **Tabs after change:** Home, Root, Modules, Settings (unchanged). Engines, Hide, Audit and Setup are one-step children, each with exactly one canonical entry.