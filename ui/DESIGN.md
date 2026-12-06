# UI design rules

Material 3 with Material You colour on by default (`AppTheme`); only public M3 APIs. The expressive look is round shapes (`AppShapes`), bold type (`AppTypography`) and spring motion (`AppMotion`). Never put the brand name in code; read `core.Brand`.

1. **Glyphs before words.** Status, counts and actions get a glyph (`AppIcons`) with a content description. Status is glyph plus colour (`StatusPill`), never colour alone.
2. **One line of secondary text, at most**, and only if it says something the title does not. A healthy screen stays quiet. Versions are short (`shortVersion`).
3. **Sizes come from `Tokens`.** Chip and pill 32dp (`ChipHeight`, `ChipShape`); button 48dp, primary and danger 56dp (`ButtonShape`); touch target 48dp. Use `heightIn(min = ...)` so 200% text never clips. Spacing only from `Space.*`.
4. **Neutral glyphs, no letter avatars.**

## The one way to do each thing
| Need | Use |
|---|---|
| Title bar | `ScreenHeader` (large title on top level; `onBack` makes it back arrow + title; trailing `HeaderAction`s). The shell handles status-bar and cutout insets. `ScreenTitle` is the old name. |
| Sections in a screen | `SectionTabs(tabs, selectedId, onSelect)` |
| Nothing to show | `EmptyState(title, icon = ..., actionLabel)`: 64dp glyph, one line, one action |
| Setting rows | `ToggleRow` (56dp, optional glyph, caption only if informative); `NavRow` (chevron, optional value) |
| Notices | `Banner(message, kind = Info / Caution / Blocked, actionLabel)`; `StaleBanner` is a Caution banner |
| Buttons | `ActionButton(label, onClick, style = Primary / Tonal / Danger / DangerTonal, glyph)`; side by side in `EqualButtonRow` |
| Filters | `FilterChipRow(options, selectedIds, onToggle)`: one scrolling line, fade at the end, never wraps |
| Dangerous action | `HoldToConfirmButton` (filled error container, 56dp, progress drawn behind the label) |
| Console output | `ConsoleView` (tinted surface, not black) |
| Wide screens | `Modifier.contentWidth()` caps single-column content at 840dp, centred. List-detail stays two panes; the selected row has a primary border. |

## Motion
One system, `Motion` (M3 motion, emphasized easing, 250 ms; Compose follows the system animator scale, so 0 = none). Top-level switch (bar or rail) = `fadeThrough`; opening a deeper place = `sharedAxisX` forward; Back = the same slide reversed, driven by the predictive back gesture.
Never hard-cut between screens: wrap any page switch in `AnimatedContent` with `Motion.drill` (depth decides direction), and keep scroll and selection with `rememberSaveable` or `SaveableStateProvider`.

## Shell and checks
Screens are stateless composables taking core models. Compact: one pane and a bottom bar (labels hide above 130% text). Wide: rail and list-detail (`AdaptiveShell`). Every screen gets Roborazzi snapshots: phone 412x915 and tablets 1358x906 and 906x1358, light and dark, plus 200% font in light. Run `:ui:recordRoborazziDebug` and look at the PNGs.

## Ask window
Remember is ticked by default: buttons read "Always allow" / "Always deny". Unticked: "Allow this time" / "Deny this time". No minutes are shown. Package name sits behind "Details" (+N chip for shared uids).
A plain 400 dp M3 dialog (28 dp corners, 24 dp padding). Header: the app's own 48 dp icon, name, "wants root access". Everything under it (Details, countdown, Remember) starts on the header's text column; the two text-only buttons are right-aligned on the dialog's end edge. No window or brand glyph.

## Words (one term per concept; use exactly these)
- Root access: what apps ask for. Allow / Deny for grants; "Allow this time", "Always allow".
- Turn on / Turn off: modules and settings (never "Enable/Disable" in copy).
- Module (root module), Xposed module, Engine (Magisk, Vector), Repositories (tab label "Repos").
- Scope: shown as "Apps" with a one-line hint "Apps this module changes".
- DenyList: keep the name, with hint "Hide root from these apps".
- Updates: one place (Discover > Updates). Reboot banner text: "Reboot to apply".
- Dangerous actions: "Hold to <verb>". Notices: "Dismiss".
- Every action ends with visible feedback: a result card or snackbar with the one next step.
- Jargon settings (Zygisk, mount namespace, multiuser, dm-verity, forced encryption) get a one-line plain hint.
