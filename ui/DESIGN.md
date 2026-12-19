# UI design rules

Material 3 with Material You colour on by default (`AppTheme`); only public M3 APIs. The look is Calm Lucent (below): tonal depth, pill shapes (`AppShapes`), a larger and lighter type scale (`AppTypography`) and buttery spring motion (`AppMotion`). Never put the brand name in code; read `core.Brand`.

1. **Glyphs before words.** Status, counts and actions get a glyph (`AppIcons`) with a content description. Status is glyph plus colour (`StatusPill`), never colour alone.
2. **One line of secondary text, at most**, and only if it says something the title does not. A healthy screen stays quiet. Versions are short (`shortVersion`).
3. **Sizes come from `Tokens`.** Chip and pill 32dp (`ChipHeight`, `ChipShape`; 24dp `compact` inside a row); button 48dp, primary and danger 56dp (`ButtonShape`); touch target 48dp. Use `heightIn(min = ...)` so 200% text never clips. Spacing only from `Space.*`.
4. **Neutral glyphs, no letter avatars.**

## The one way to do each thing
| Need | Use |
|---|---|
| Title bar | `ScreenHeader` (large title on top level; `onBack` makes it back arrow + title; trailing `HeaderAction`s). The shell handles status-bar and cutout insets. `ScreenTitle` is the old name. |
| Sections in a screen | `SectionTabs(tabs, selectedId, onSelect)` |
| Nothing to show | `EmptyState(title, icon = ..., actionLabel)`: 24dp glyph on a quiet neutral 48dp tile, one line, one action |
| Setting rows | `ToggleRow` (60dp, optional glyph, caption only if informative); `NavRow` (chevron, optional value) |
| Notices | `Banner(message, kind = Info / Caution / Blocked, actionLabel)`; `StaleBanner` is a Caution banner |
| Buttons | `ActionButton(label, onClick, style = Primary / Tonal / Danger / DangerTonal, glyph)`; side by side in `EqualButtonRow` |
| Filters | `FilterChipRow(options, selectedIds, onToggle)`: one quiet pill, one scrolling line, fade at the end, never wraps; an on segment is raised |
| Dangerous action | `HoldToConfirmButton` (error ink on a faint error tint, 56dp, progress drawn behind the label) |
| Console output | `ConsoleView` (recessed `tones.well`, no outline, not black) |
| Wide screens | `Modifier.contentWidth()` caps single-column content at 840dp, centred. List-detail stays two panes; the selected row is raised by tone (see Look), never outlined. |

## Look: Calm Lucent
Chosen 2026-12-14 (calm Lucent with Expressive's colour kept subtle, plus tinted status pills). Feature screens inherit it from the primitives; do not restyle them.
- **Depth is tone, never a shadow (a shadow under a translucent or same-tone surface draws a jagged halo; `NoShadowTest` fails the build on any `shadow(`/`shadowElevation` outside AskWindow and the reboot dialog). Selected segments, tabs and open rows share one role, `tones.selected`. Nav markers fade 150 ms on both old and new item (`NavMarkerTest`); ripples are clipped to the item's own shape.** Canvas `surface`; groups on `tones.card`; the focused row, dialog and open segment on `tones.raised`; recesses on `tones.well`. No shadows, borders, outlines, underlines or side bars, ever. Selected = raised (`LiftSurface`, `SelectableCard`), never outlined.
- **Roles only.** Colour comes from `colorScheme` roles and `StatusColors`, never a hex, so Material You and the fallback palettes both hold. `ContrastTest` checks every pair (text 4.5:1, glyph 3:1) in every palette.
- **Colour is quiet.** Tinted icon tiles (`IconTile`: primary, secondary or tertiary container at 60%), status pills as the ink at 18% with `softInk` text, section glyphs in accent, a faint `primaryContainer` wash on the open rail item and the Home pills. No colour blocks, no gradients.
- **One filled primary per surface** (`ActionStyle.Primary`); every other action is tonal or text. Shapes: cards 32, rows 28, tiles and buttons pills.
- **Type:** page title `headlineLarge` 34, card title `titleMedium` in `onSurfaceVariant`, body 17/15, numerals `displayMedium` Normal. Rhythm: cards pad `Space.S5`, 16 between cards, rows 60 to 80 dp tall.
- **Motion:** `AppMotion.spatial()` lifts and resizes (about 260 ms, no overshoot), `effects()` recolours. Open rows swell 1% and recolour together.
- **Labels (`LocalShowLabels`, default on; Settings > Appearance > Show labels).** On: the rail is 80 dp (grows to the longest word) with a word under each glyph, the bottom bar likewise (below 130% text), `HeaderAction`s are labelled tonal buttons and the back arrow reads "Back", glyph-only `StatusPill`s and `RowBadge`s show their word. When labelled actions would crowd the title (it keeps 200 dp or 45%) they fold into one labelled "More" menu. Off: glyphs alone, each named by a `LabelTip` tooltip (long-press, hover, focus). Every primitive takes its word from the `contentDescription` it already has, so screens pass nothing extra. Never put a bare glyph button in a feature: use `HeaderAction`, `StatusPill` or `ActionButton`.
- **List pane divider (`ResizableListDetailScaffold`, replaces `NavigableListDetailPaneScaffold` in every list-detail screen).** Drag continuously between 320 dp and 60% of the width; default 40% (at least 420 dp) so titles fit. One share for all screens, remembered through `LocalPaneSizeStore` (the app backs it with `AppSettings.listPaneFraction`; null = default). Double-tap or Home resets; arrows step 2% (Ctrl 10%); screen readers get "Resize list" as an adjustable value. The handle is a 4x40 dp bar in `outlineVariant` centred in a 24 dp strip; pressed or dragged it turns `primary`, grows to 115% and gets a soft primary halo (the one glow in the look; a radial fade drawn behind the bar, not a `shadow`), hover or focus show a lighter version (colour `effects()`, size `spatial()`).
- Home shows two slim engine pills (each opens Engines), one "Needs attention" card, then count tiles.

## Last known content, refreshed in place
Screens open on their last known content; refresh in place. A top-level tab (Home, Root, Modules) is never a "Loading" page after the first run: it draws the values it saved from its last successful read in the first frame, then replaces them as fresh reads arrive.
- **The only sign of a running refresh is a 2 dp progress line on the bottom edge of the header.** It is drawn over the header, so nothing moves when it appears or goes. No spinner, no dimming, no "Refreshing" text.
- **Fresh values cross-fade in** (`Crossfade`, same slot, same size). A value that did not change does not move.
- **Very first run (nothing saved): the real layout with `SkeletonBar` placeholders** where values go, sized like the text they stand in for, still (no shimmer). Never a spinner page. Each part leaves its placeholder as soon as it has been read.
- **Honest states stay.** If the fresh read fails, the saved values stay with `StaleBanner` ("5 min ago"), never shown as current. Only with nothing saved does a failure become `ErrorState` (or "Unavailable" for a single tile).
- Saved content lives in small JSON files in the app's files folder (`home-snapshot.json`, `root-snapshot.json`, `modules-snapshot.json`); a file that cannot be read, or is from another engine, is ignored.
- Start-up order: Home's root-shell reads start from the activity's first line; update feeds, helper sync, orphan sweep and the other shell work wait until Home's reads are done (at most 6 s). Timings: debug builds, or a release with the file `files/startup-trace`, log `+<ms since process start> <event>` under the logcat tag `startup-trace`.

## Motion
One system, `Motion` (M3 motion, emphasized easing, 250 ms; Compose follows the system animator scale, so 0 = none). Top-level switch (bar or rail) = `fadeThrough`; opening a deeper place = `sharedAxisX` forward; Back = the same slide reversed, driven by the predictive back gesture.
Never hard-cut between screens: wrap any page switch in `AnimatedContent` with `Motion.drill` (depth decides direction), and keep scroll and selection with `rememberSaveable` or `SaveableStateProvider`.

## Shell and checks
Screens are stateless composables taking core models. Compact: one pane and a bottom bar (labels hide above 130% text). Wide: a floating rail pill (labelled unless Show labels is off) and list-detail (`AdaptiveShell`). Every screen gets Roborazzi snapshots: phone 412x915 and tablets 1358x906 and 906x1358, light and dark, plus 200% font in light. Run `:ui:recordRoborazziDebug` and look at the PNGs.

## Ask window
Remember is ticked by default: buttons read "Always allow" / "Always deny". Unticked: "Allow this time" / "Deny this time". No minutes are shown. Package name sits behind "Details" (+N chip for shared uids).
A raised 400 dp dialog (32 dp corners, 24 dp padding). Header: the app's own 48 dp icon (a neutral tile if it has none), name, "wants root access". Details, countdown and Remember start on the header's text column; the glyph-led pair (red-ink Deny with a cross, filled Allow with a tick) spans the dialog's inner width and sits on its right edge. No window or brand glyph.

## Words (one term per concept; use exactly these)
- Root access: what apps ask for. Allow / Deny for grants; "Allow this time", "Always allow".
- Turn on / Turn off: modules and settings (never "Enable/Disable" in copy).
- Module (root module), Xposed module, Engine (Magisk, Vector), Repositories (tab label "Repos").
- Scope: shown as "Apps" with a one-line hint "Apps this module changes".
- DenyList: keep the name, with hint "Hide root from these apps".
- Updates: one place (Discover > Updates). Reboot banner text: "Reboot to apply".
- Refresh: the one word for re-checking or reloading (never "Check now", "Check again", "Reload"). Done: leaving a console or finished flow (never "Close"). Open WebUI: a module's web page (never a bare "Open").
- Hardware bridge: the screen's name, with hint "Let Chrome flash USB devices". It reuses Hide root's parts only (header, raised status card, SectionCard, ToggleRow, tonal button): no pills, no extra glyphs. Kinds are MediaTek, Qualcomm EDL, ESP32, Rockchip, Serial adapters (no glyphs on those rows); a device you add joins the same list as a switch (off removes it). Browsers shows only when more than one is installed. "Recently plugged in" says in one plain line what was done ("Chrome allowed, Serial number added, Open-with skipped, Freed from <driver>, Autosuspend off, Chrome and screen kept awake"); unknown devices get one tonal "Add" button, devices it never touches say "Left alone". A hook that is not working gets one Caution banner ("Serial number: not supported on this firmware"); if a core hook is down the status card says "Not fully working". Entry: one row in its own card under the Hide root card on the Root tab.
- One glyph per concept, never reused: Usb (the hardware bridge), Xposed, Engines, HideRoot, Apps (scope), Sources, Updates, Refresh, AddApp, Diagnostics, Root (the terminal prompt), Modules (four squares), Discover (search).
- Dangerous actions: "Hold to <verb>". Notices: "Dismiss".
- Every action ends with visible feedback: a result card or snackbar with the one next step.
- Jargon settings (Zygisk, mount namespace, multiuser, dm-verity, forced encryption) get a one-line plain hint.

## Layout alignment (2026-12-15)
- Every list-detail screen uses `ResizableListDetailScaffold` (shared, remembered width). No fixed-width list panes.
- A screen's title, tabs and header actions share the horizontal bounds of the content below: title starts on the list's inset, actions end on the screen's end inset.
