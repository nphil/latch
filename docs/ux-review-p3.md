**Latch UX consistency review (read-only; no edits or builds)**

Sources: `AppRoot.kt`, `Navigator.kt`, `AppGraph.kt`, DESIGN.md, the P3 review, and the tablet-dark and phone-light contact sheets. The tablet-dark sheets are small, so I trusted code over pixels where they conflicted. The Xposed tab still appears in the older phone-light sheet 4 (bottom bar, "Xposed" header tabs), so those tiles are stale.

**app (shell, Home, Settings, Setup, Audit, nav)**
- **P1 Same place, different parent tab.** `Dest.parentTab` fixes each destination's tab. Settings > Repositories opens Discover, so the Modules tab lights up while Back returns to Settings. Settings > Engines highlights Home. Home > Setup highlights Settings. Fix: the parent tab should be the tab you came from (`route.parent`), not fixed per destination.
- **P1 After install, you land on a console with no next step.** `onInstallZip` queues the install and does `navigator.open(Dest.MODULES)`. Modules is a depth-0 tab, so Back from it goes to Discover, which is the wrong direction. The console's end state is Save log / Reboot / Close. Nitin's "Installed – turn on and choose apps" is missing. Fix: after Done, show a result card with one primary action. Root module: Reboot. Xposed module: "Turn on and choose apps" opening Scope. Also use `selectTab` so Back doesn't land on a stale Discover.
- **P1 Home cards show unlabeled pills.** Modules shows a bare "1". Root access shows 4 / 1 / 2 in three colours. Xposed shows "6 on". Fix: a glyph plus one word each ("4 allowed · 1 asks · 2 denied"), or drop the counts and show a single status.
- **P1 Reboot "Recovery?" confirm sits inside the Home scroll** and reflows the page. Fix: a dialog or bottom sheet.
- **P2 Settings lists "Repositories", "Engines", "Setup checks" and "Audit log" as rows.** Discover calls the same place "Repos" and Modules calls it "Browse". Fix: one term in the glossary below.
- **P2 Error and empty states differ.** Tablet Home error is a bare warning glyph with a small Retry. Fix: shared `EmptyState` with a 64dp glyph and a filled Retry.

**ui (shared)**
- **P1 Hold-to-confirm is styled differently per screen.** Modules and Root use an outlined or pink-fill red. The Engines confirm is a darker red, and in dark it is dark on dark (tablet sheet 2). Fix: one filled error-container 56dp style, with the label changed to "Hold to remove".
- **P1 Banners disagree.** Stale is beige. Blacklist is red with an X. Reboot is amber with a Reboot pill. "Refresh" is tiny everywhere. Fix: three roles only (info, caution, blocked), with the action as a 48dp tonal button.
- **P2 Selected-row highlight is faint in dark** (Modules, Scope, Discover). Fix: stronger container tone plus a 2dp primary border everywhere.

**feature/root**
- **P1 Root list: "Refused" card with "Clear" and "Allow" side by side** and no indication of what Clear does. Fix: glyph buttons labelled "Dismiss" and "Allow once".
- **P1 Engine settings jargon.** "Zygisk", "Enforce DenyList", "Mount namespace" ("Inherit"), "Multiuser", "Root access: Apps and ADB" are unexplained and sit under the Root tab, while Vector's equivalents sit under Home > Engines. Fix: a one-line hint under each; rename to "Hide root from listed apps" and "Isolate apps (mount namespace)".
- **P2 Root detail has Allow / Restricted / Notify / Log requests as four equal switches,** plus "10 min / 1 h / Forever" chips with no label saying they set the grant duration. Fix: group as "Access" and "Duration".
- **P2 DenyList shows "2 of 3" with no label, and uses chevrons and switches on the same row.** Fix: "2 of 3 hidden".
- **P2 Tablet: Root, DenyList, Logs and Engine settings are single columns at full width.** Cap at 840dp, or use list-detail for DenyList.

**feature/modules**
- **P1 Install and Browse are button rows above the list,** and the filter chips are clipped. Fix: top-bar Install glyph (or FAB); fold Browse into the search or tab bar.
- **P1 Multi-select is fixed per your feedback.** The "2 selected" bar needs glyph-only actions with tooltips. The dark tile shows ✓ and power glyphs that are unclear. Fix: use labelled "Turn on" and "Turn off" in an overflow menu.
- **P2 Xposed modules show only a blue eye circle** and are titled with a package name. Fix: show the app label, with a "needs scope" hint.
- **P2 Detail screens differ.** Root has Update / Run / Settings buttons. Xposed has only "Scope 4". Fix: one header with name, version and status, then equal glyph buttons.
- **P2 Tablet "Pick a module" pane is empty** and list rows are cramped. Fix: put a summary in the empty pane, or keep it but show the selected row border.

**feature/xposed**
- **P1 Scope's rows have two controls:** a "+" and a checkbox with no legend. "Add new apps automatically" is a bare switch. Apply shows "+4 −0". Fix: one checkbox per row, a legend row ("In scope / Not in scope"), and "Apply 4 changes".
- **P1 Logs and Settings are reached only through Home > Engines > Vector.** Back from Logs goes to Engines, but Settings has no breadcrumb saying it is Vector's. Fix: title "Vector settings" / "Vector logs".
- **P2 Scope and Logs have an unlabeled overflow "⋮"** hiding bulk actions. Fix: a visible "Select all / none" in the list header.

**feature/discover**
- **P1 Install from Discover has no result.** Update on the Module page → jump to a different tab's console. Fix: see app P1. Also, the page should show "Installing…" in place, then the result card.
- **P1 Queue page has two meanings of "Updates":** the tab badge (red "2") and the "Updates 2" section. Fix: one place for updates; Queue sections get a glyph and count.
- **P2 Three tab styles in the app:** Discover (Browse / Repos / Updates / Xposed) is a text tab strip, Modules is chips, Engines is cards. Fix: SectionTabs everywhere, with the repo tab named "Sources".
- **P2 Banner stack** (age, failed repo, blocklist) above the list. Fix: one status row.

**feature/engines**
- **P1 "Install and repair" appears for Magisk and Vector as the same row, but Vector's Update/Repair use a different red banner** and its overview shows "Problem" while Magisk says "Update 31.2". Fix: one status pill plus one primary action per engine ("Update", "Repair", "Up to date").
- **P2 Engine package screen:** "Version 31.2 | 31.1 (tested)" chips, "Keep dm-verity", "Keep forced encryption" and "Recovery mode" have no captions. Fix: each gets a one-line hint ("Keeps the phone bootable").
- **P2 Console actions (Reboot / Soft reboot / Done) differ from the modules console** (Save log / Reboot / Close). Fix: one shared `ConsoleActions` bar.

**feature/ask**
- **P2 Remember is ticked by default and switches the buttons between "Always allow" and "Allow this time".** On tablet the dialog is small in a large scrim. Fix: keep as designed, but give the checkbox a plain label, "Remember my choice".

**feature/webui**
- **P2 Not reachable from the screens I read** except the Modules "Open WebUI" action. I could not see how a user finds it (no tile exists). Fix: a labelled "Open" button on module detail when the module has a UI.

**Proposed glossary**
- Root access → the thing apps ask for; "Root" is the tab and engine name only.
- Allow / Deny → app grants; "Turn on / Turn off" → modules and settings.
- Module → a Magisk-style add-on. "Xposed module" → "Hook module".
- Engine → Magisk or Vector (the root program).
- Sources → repo list (replaces "Repos" / "Repositories").
- Updates → one place only (Queue).
- Hide root from apps → DenyList.
- Choose apps → Scope.
- Reboot to apply → the single reboot banner text.
- Install and repair → engine install action.
- Hold to … → dangerous actions.
- Dismiss → remove a notice.

**Next step:** fix the two P1 navigation items first (parent tab, post-install result), since the other fixes depend on how they end up.