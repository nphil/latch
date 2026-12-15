# Information architecture (decided 2026-12-15, after Nitin's "no redundant entries" feedback)

Rule: every destination has ONE canonical home and at most one contextual shortcut. One glyph and one label per concept.

Tabs: Home, Root, Modules, Settings.
- Home: status pills (Root, Xposed) -> Engines; Needs attention (each row = the one shortcut to its fix); counts. No "Hide root" button, no Setup pill.
- Root: app list, labelled "Add app" button, search, ONE "Hide root" card. No DenyList / Engine settings / Logs header icons. App detail keeps per-app allow, restricted, notice, logging, duration.
- Root > Hide root (feature/hide): Hidden apps (single list, drives DenyList + HMA), Protection status rows, Enforce DenyList lives ONLY here, Zygisk shown as a prerequisite row linking to Engines, Check an app. "Advanced: DenyList processes" opens the old per-process DenyList screen.
- Modules: SectionTabs "Installed | Updates | Browse". Header actions: Install from file; on Browse: "Sources" (repositories) and "Xposed store". No separate Discover destination in normal navigation.
- Engines (child of Home): one card per engine with Update/Repair, "Settings", "Logs". Magisk Settings = the former Root engine settings (Zygisk etc., without Enforce DenyList); Magisk Logs = former Root logs; Vector Settings/Logs as today.
- Settings: Appearance; Root requests (ask timeout, notices default, device-lock confirm); Updates and downloads (channel, DoH, folder, random names); Data (backup/restore); Diagnostics (Setup checks, Audit log); About. No Engines row, no Repositories row, no Hide root row.

Words: "Refresh" (never Check now/Check again/Reload), "Done" (never Close) for leaving a console, "Open WebUI", "Apps" for scope. Glyphs: one each for Engines, Hide root, Apps (scope), Xposed, Sources, Updates; no reuse across concepts.
Back always goes through the app navigator to where the user came from.
Deep links keep working: `denylist` -> Hide root > Advanced DenyList; `discover[/updates|/repos|/xposed]` -> Modules tab segment / header action; `xposed`, `engines` -> Engines.
