# UI design rules

Material 3 with Material You colour on by default (`AppTheme`); use only public M3 APIs. Expressive look comes from round shapes (`AppShapes`), bold type (`AppTypography`) and spring motion (`AppMotion`).

1. **Glyphs before words.** A status, count or action that a glyph makes clear gets a glyph (`AppIcons`) with a content description, not a sentence. Status is always glyph plus colour (`StatusPill`), never colour alone.
2. **One line of secondary text, at most.** No captions that restate the title ("Enable, update or remove"). A healthy screen stays quiet; words appear when something needs doing.
3. **Short facts.** Versions are short (`shortVersion`: "5.2.2", not "5.2.2 (1571-47cdb70-main)"). Lists show name, version, one description line, glyph badges. Author and long text belong in detail.
4. **Touch targets.** 48dp minimum; primary buttons and link rows 52 to 56dp; Ask window buttons 60dp. Use `heightIn(min = ...)`, never a fixed height, so 200% text never clips.
5. **Whitespace.** Cards inset 20dp (`Space.S5`, never below `Space.Inset`), 20dp between cards, 16dp between list rows. Use `Space.*` only.
6. **Actions.** Buttons are tonal or filled, glyph first. Paired buttons share a row, equal height and weight. Destructive actions use `HoldToConfirmButton` (danger style plus hold).
7. **Adaptive.** Screens are stateless composables taking core models. Compact: one pane and a bottom bar (labels hide above 130% text). Wide: rail and list-detail panes (`AdaptiveShell`).
8. **No letter avatars.** Use a neutral glyph. Never put the brand name in code; read `core.Brand`.
9. **Every new screen gets Roborazzi snapshots**: phone 412x915 and tablets 1358x906 and 906x1358, light and dark, plus 200% font in light. Run `:ui:recordRoborazziDebug` and look at the PNGs.
