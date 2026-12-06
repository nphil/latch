**Design review of the Latch screens, grouped by module**

I read all the light phone and tablet sheets (4 each) and skimmed dark phone sheets 1 and 3. I did not open dark phone sheet 2 or any tablet-dark sheet. Tile labels below are module--folder-name.

**app**
- **P1** `app-src--reboot-phone-confirm`: The "Recovery?" confirm card sits inside the Home scroll above "Needs attention", so Home reflows and the user may not notice it. Fix: make it a modal bottom sheet or dialog.
- **P1** `app-src--home-phone-all-good`, `home-phone-ready`: Home cards are cramped. Root's "Update to 31.2" tonal button is nearly the same grey as the card, and the Xposed/Modules/Root access rows show tiny pills (6, 1, 4/1/2) with no labels. Fix: give Root a filled primary button and add a glyph or label to each pill.
- **P2** `app-src--settings-phone-settings`, `app-src-setup-phone-checks`: Settings rows still carry a caption under every title ("Waits 30 seconds, then denies", "Opens the system language page", "What this app changed"). This breaks DESIGN rule 2. Fix: drop the captions that restate the title and keep only the one that carries information.
- **P2** `app-src--reboot-phone-menu`: Every reboot row has a caption, and "Restarts the system, not the whole device." wraps to two lines. The menu is also stacked above "Needs attention", pushing real work off-screen. Fix: use a 2x3 grid of glyph tiles with a short label and no caption.
- **P2** `app-src-states--home-stale`: The stale banner is beige and the "Refresh" link is tiny and low-contrast. Fix: use a tonal button of at least 48dp.
- **P2** `app-src--audit-log` (`filtered`, `log`): The filter chips wrap onto two rows with ragged edges. Fix: use one horizontally scrolling chip row.
- **P2** Tablet Home, Settings and Audit (`tabletL` `app-src`): On tablets the content stretches full width, and the audit log is a thin list with large empty space. Settings uses two columns but ends unevenly. Fix: cap content width at about 840dp, or use a list-detail layout.
- **P3** `app-src--settings`: The theme segmented button is a different shape from the filter chips used elsewhere. Fix: align the shape and height with the other chip and segmented controls.

**ui (shared)**
- **P1** `ui-src-states-phone-components`: The "Remove module" hold-to-confirm button shows a pink fill that stops partway across and overlaps the text. It looks broken in both light and dark. Fix: draw the progress fill behind the label, clipped to the button shape.
- **P2** `ui-src-icons-phone-launcher-ask`: The launcher icon is a small, low-contrast blue-and-orange mark with no clear concept. Fix: use a bolder glyph on a solid tonal background.
- **P3** Status pills (Allowed, Denied, Reboot to apply) are about 24dp tall and sit beside tonal buttons of different heights and radii. Fix: unify the pill height and shape tokens.

**feature/ask**
- **P1** Ask phone tiles (`asking`, `allowed`, `remembered`, `shared-uid`, `user-10`): The dialog floats small in a large grey scrim with big empty areas around it. Detail text is tiny monospace ("com.example.files, com.example..."), truncated and low-contrast. Fix: enlarge the dialog, drop the monospace package line from the main view (move it to detail), and show "+N" for shared UIDs.
- **P1** The countdown ("24 s") is a tiny label at the right end of the slider, and the slider is not a standard track. Fix: use a circular or linear countdown with a larger number.
- **P2** The button pair "Allow for 10 min" / "Deny" has unequal weight (filled vs. outlined with red text) and the Deny label is small. Fix: make both buttons 60dp, with Deny as a tonal-error button.
- **P2** The "Remember" checkbox is a lone control under the countdown. When ticked, the labels become "Always allow" / "Always deny", which changes the meaning of the same buttons. Fix: use a segmented "10 min / Always" selector instead.
- **P2** `asking-icon`: The "Root request" header with a tiny coloured square looks like a placeholder. Fix: drop the header square or use the app's real icon next to the name.
- **P3** `allowed`: "Reopen Probe" is a full-width filled button next to a plain "Done" text link. Their weights are mismatched. Fix: use two equal tonal buttons.

**feature/root**
- **P1** `feature-root--root-phone-list`: The "Refused" card at the top shows a small "Allow" button and an X that isn't clearly a dismiss. Fix: add a glyph and label to the dismiss action and give the card a clear surface colour.
- **P2** `root-phone-detail`: Hold-to-confirm "Revoke root" is outlined red while Allow/Restricted/Notify are plain switch rows with no dividers. The duration chips (Forever, 10 min, 1 h, 24 h) are small. Fix: use 48dp chips and a danger-tonal revoke button.
- **P2** `root-phone-denylist`: Rows mix two styles: the top row (Bank) has an avatar and a "2 of 3" pill, and the child rows are plain text with no indent. Fix: indent the children and add a chevron or collapse control.
- **P2** `root-phone-settings`: The "Mount namespace" and "Root access" segmented controls are wide and visually heavy. "Notification" is clipped at the bottom. Fix: make each segmented control a single row of equal widths, with the label and control on one line.
- **P3** `root-phone-logs`: The log has no timestamps column or severity glyph. Fix: use colour or glyph per line type (ALLOW, DENY, RESTRICT).
- **P3** Tablets: the root list, denylist and logs stretch full width with empty space (`root-tablet-detail` is acceptable). Fix: cap the width.

**feature/modules**
- **P1** `modules-phone-list-*` (all variants): Two inline rows ("Install", "Browse") plus a chip row sit above the list. In `list-reboot` the "Reboot to apply" banner is wedged between the title and those rows, and the chip row is clipped at "Updates". Fix: use a FAB or top-bar Install action and a scrollable chip row with a trailing fade.
- **P2** `modules-phone-list-*`: Row descriptions are truncated at one line ("Status: Mode DM | Threshold: 2...") and titles wrap to two lines. Rows are uneven in height. Fix: titles on one line with ellipsis, and a fixed one-line description.
- **P2** `modules-phone-list-xposed`: Every row shows only a blue eye pill with no name hierarchy. The rows are identical, so you can't tell them apart. Fix: show the package name as the secondary line.
- **P2** `modules-phone-detail-root`: The detail has "Enabled" and three buttons (Update, Run action, Settings). Update is filled and the other two are tonal with different widths and wrapping. "Remove module" is a full-width red outline. Fix: use a 3-up row of equal-width, glyph-led buttons.
- **P2** `modules-phone-detail-xposed`: The screen is almost empty: just "Enabled" and a "Scope" button. Fix: show the module name and version in a header and the scope count on the Scope button.
- **P3** `modules-console-*` (`queue`, `running`, `done`, `failed`): Console screens show a large empty white area. The queue tab strip is tiny and the "Running" pill is cramped. The Save/Reboot/Close bottom bar has three buttons of uneven widths. Fix: tint the console surface, cap its height, and use equal-width buttons.
- **P3** Tablet modules: the detail pane shows "Pick a module" in a mostly empty pane, and the selected row is only subtly shaded. Fix: show a stronger selected-row highlight.

**feature/xposed**
- **P1** `xposed-scope-phone-*`: The scope screen packs chips, a sort dropdown, + / ✓ / ✗ icon buttons and an "Add new apps automatically" row above the list. The ✓ and ✗ bulk icons have no labels. Each row has two controls (a blue ✓ circle and a checkbox) with no legend. The Apply/Discard bar covers the last row (`edited`). Fix: remove the duplicate check indicator, put the bulk actions in an overflow menu, and pad the list so the sticky bar doesn't cover rows.
- **P1** `xposed-scope-*`: The module/log/settings top tabs are small chips above the Back header, which makes two competing nav levels. They sit inside the Xposed tab, but the Browse/Repos/Updates tabs (discover) use a different tab style. Fix: use one tab style app-wide.
- **P2** `xposed-modules-phone-list`: Status pills (Missing, No scope) are text-heavy and sit under the name, giving uneven row heights. Fix: use a glyph-only badge with a tooltip, and keep the row height fixed.
- **P2** `xposed-logs-phone-modules-logs`: The toolbar mixes chips (Modules, Verbose, Wrap) with icons. Fix: use icons for Wrap, refresh and download, and a menu for the rest.
- **P3** `xposed-settings`: Settings is mostly empty. "Back up / Restore" would read better as a card with a glyph. Fix: add a header.

**feature/discover**
- **P1** `discover--browse-phone-*`: Three banners stack (age + "Refresh", "1 repository could not be loaded") above the list. Fix: collapse them into a single status row with a glyph.
- **P2** `browse-phone-detailed`: Rows have three pills (Update v2.2, GPL-3.0, 4.7 MB) that wrap onto a second line, and a one-line description. This breaks rules 2 and 3. Fix: show the update pill only; move licence and size to detail.
- **P2** `discover-page-phone-*`: The page header holds two wrapping pill rows (Update/Verified/Fixture Repo), then two buttons, then an "Update alerts" card. Fix: one pill row, one primary button and a Queue icon button.
- **P2** `discover-queue-*`: Section labels "Updates 2 / Queued 1 / Muted 1" are plain text with a small button beside each. Fix: use consistent section headers with a glyph and count.
- **P2** `discover-repos-*`: The text field plus a disabled "Add" button wastes a row, and the Suggested and Catalogue cards each have their own button style. Fix: put the Add button inside the field and unify the card pattern.
- **P3** `discover-xposed-*`: The info table is fine, but the detail header (eye icon, "Install 1.2" pill button) is cramped. Fix: use a full-width Install button.
- **P3** Tablet discover: the detail pane duplicates the phone page, with the tab strip floating above both panes. The "No repositories" empty state is tiny. Fix: use a bigger empty-state glyph (about 64dp).

**feature/engines**
- **P1** `engines-phone-overview`, `update-available`, `beyond-tested-range`: Each engine card carries a row of 4 to 6 wrapped pills (Zygisk on, Ramdisk, Tested 31.1, Latest 31.2...) and two red/amber warning boxes under them. This is the wall of text the owner objects to. Fix: show one status pill and one primary action; move the tested-version and warning detail to a detail screen.
- **P2** `engines-phone-d4-confirm`, `d4-uninstall`: The screens have dense label/value stacks (Partition, Device, Stock backup, SHA-256, a long monospace hash) and the hold-to-confirm button is outlined red, small and low-contrast. Fix: show the hash only as a short prefix and make the hold button filled danger and 56dp.
- **P2** `engines-phone-package`: The "Version 31.2 | 31.1 (tested)" selector is a small, unclear segmented control and the toggles (Keep dm-verity...) have no captions. Fix: use proper chips with a label.
- **P3** `engines-phone-console`: The Reboot / Soft reboot / Done button trio has uneven widths. Fix: use equal widths.

**feature/ask** and **feature/webui** (no tiles found)
- I found no webui tiles at all, so that module is unreviewed. Say if it needs capturing.

**Cross-screen consistency**
- **P1** There are three different header and tab styles: a large title (Modules, Root), a back arrow plus a small title (Engines, DenyList), and a top tab strip (discover, xposed). Fix: one title bar pattern, with a leading back arrow on drill-down screens only.
- **P2** The Install and Browse buttons in Modules, the pill rows in Discover and the segmented controls in Settings all use different corner radii and heights. Fix: define one chip height (32 or 40dp) and one button shape.
- **P2** Empty states differ: Updates is a small ✓ with text; Repos uses a DB glyph with a tonal button; Modules has a glyph with a caption; Browse is a tiny "Pick a module". Fix: one `EmptyState` composable with a 64dp glyph, a one-line title and one optional action.
- **P2** Banners come in three colours (beige for stale, red for blacklist, grey for sync). Fix: use the M3 container roles consistently: tertiary for caution, error for blocked, surfaceVariant for info.
- **P2** Toggle rows have inconsistent leading glyphs and row heights across Root, Xposed, Modules and Settings. Fix: use a shared `ToggleRow` with a 56dp minimum height.
- **P3 (tablet)** Most tablet screens use a single column at full 1358dp width with 500dp of unused space. Fix: apply the max-width cap or list-detail layout everywhere.

**Dark mode** (only dark phone sheets 1 and 3 were skimmed; sheet 2 and tablet-dark were not opened)
- **P2** The hold-to-confirm danger button is dark on dark, with a barely visible red outline (`modules-detail`, `components`). Fix: use an error-container fill.
- **P2** The scope screen's selected rows are very close in tone to unselected rows. Fix: add a stronger selected-surface tone.
- **P3** The Ask scrim is nearly black, so the dialog surface barely separates from the background. Fix: raise the dialog surface tone.
- **P3** The console and log screens use a pure-black background with orange and red text. Fix: use `surfaceContainerLowest`.
## Nitin's on-device feedback (2026-12-06)
- Multi-select: "3" header with pink Enable/Disable pills was unclear; selection triggered by single taps. -> contextual top bar "N selected", long-press only.
- Remove Xposed tab (merged into Modules + Engines).
- Vector needs Update / Install and repair like Magisk.
- No gradient backdrop; native Material 3 surfaces.
- Root request window: one header, aligned single text column, compact.
- Drop overlay permission check (not needed).
- Never test or design for 200% text.
- After installing an Xposed module from Discover there is no follow-up: show "Installed - turn on and choose apps" with a direct action to the module's page/scope; same pattern after every install (root module: "Reboot to apply").
- Warn before installing a build on the tablet (app closes during install).
