# Vector v2.2 parity: manager features and `vector-cli` commands

Paths in the table are under `manager/src/main/kotlin/org/matrix/vector/manager/` unless stated. The CLI is root-only and talks to the daemon over a local socket.

## CLI commands (`vector-cli`, source `daemon/src/main/kotlin/org/matrix/vector/daemon/Cli.kt`)

**Read**
- `status`: framework and API version, enabled count. `--json` yes.
- `modules ls [-e] [-d]`: installed modules with status. `--json` yes.
- `scope ls MODULE`: apps in a module's scope. `--json` yes.
- `config get KEY`: `status-notification` or `verbose-log`. `--json` yes.
- `log cat [-v]` and `log tail [-v]`: dump or follow raw log. `--json` no (ignored).

**Write**
- `modules enable|disable PKG...`. `--json` yes.
- `scope add|set|rm MODULE PKG[/uid]...`. `--json` yes.
- `config set KEY true|false`. `--json` yes.
- `log clear [-v]`: starts a new log part. `--json` yes.
- `db backup|restore PATH`: whole-database file copy, not the manager's module backup format. `--json` yes.
- `db reset [-f]`: wipes everything; prompts unless `-f`. `--json` yes.

## Manager features

| id | what it does | upstream file | CLI command | Latch screen | test | status |
|---|---|---|---|---|---|---|
| VX-01 | Framework version, API level, enabled-module count | ui/screens/home/SystemStatusScreen.kt | `status` | Engines | screenshot | ✓ |
| VX-02 | SELinux and dex2oat wrapper health readout | ui/screens/home/HomeViewModel.kt | none: gap | Engines | unit | ✓ |
| VX-03 | Health banner when SELinux or dex2oat is broken | ui/screens/home/HomeScreen.kt | none: gap | Engines | screenshot | ✓ |
| VX-04 | Install framework zip, then reboot | ui/screens/update/FrameworkUpdateScreen.kt | none: gap | Engines | tablet | ✓ |
| VX-05 | Browse and try CI canary framework builds | ui/screens/canary/CanaryScreen.kt | none: gap | Engines | screenshot | waiver: canary builds not offered (D4: official releases) |
| VX-06 | Module list split into running and not running | ui/screens/modules/ModulesScreen.kt | `modules ls` | Xposed modules | tablet | ✓ |
| VX-07 | Turn one or many modules on or off | ui/screens/modules/ModulesViewModel.kt | `modules enable`, `modules disable` | Xposed modules | unit | ✓ |
| VX-08 | Explain why an enabled module fails to load | ui/screens/modules/ModulesViewModel.kt | none: gap | Xposed modules | unit | ✓ |
| VX-09 | Back up all modules and scopes to one file | data/repository/BackupRepository.kt | none: gap | Xposed modules | unit | ✓ |
| VX-10 | Restore modules and scopes from a backup file | data/repository/BackupRepository.kt | none: gap | Xposed modules | unit | ✓ |
| VX-11 | Scope picker: list apps a module hooks | ui/screens/modules/ScopeViewModel.kt | `scope ls` | Scope picker | unit | ✓ |
| VX-12 | Scope picker: tick or untick apps, clear visible | ui/screens/modules/ScopeViewModel.kt | `scope add`, `scope rm` | Scope picker | screenshot | ✓ |
| VX-13 | Scope picker: framework ("system") row in scope | ui/screens/modules/ScopeViewModel.kt | none: gap | Scope picker | unit | ✓ |
| VX-14 | Use recommended scope (what the module asks for) | ui/screens/modules/ScopeViewModel.kt | none: gap | Scope picker | unit | ✓ |
| VX-15 | Recommended-only filter; locked static scope | ui/screens/modules/ScopeScreen.kt | none: gap | Scope picker | screenshot | ✓ |
| VX-16 | Hide system apps, games and other modules | ui/screens/modules/ScopeViewModel.kt | none: gap | Scope picker | screenshot | ✓ |
| VX-17 | Sort five ways, with reverse order | ui/screens/modules/ScopeViewModel.kt | none (view-only) | Scope picker | screenshot | ✓ |
| VX-18 | Auto-add newly installed apps to a module's scope | ui/screens/modules/ScopeViewModel.kt | none: gap | Scope picker | unit | ✓ |
| VX-19 | Back up one module's scope to JSON | ui/screens/modules/ScopeViewModel.kt | none: gap | Scope picker | unit | ✓ |
| VX-20 | Restore one module's scope from JSON | ui/screens/modules/ScopeViewModel.kt | none: gap | Scope picker | unit | ✓ |
| VX-21 | Read verbose and module logs; search, filter, wrap | ui/screens/logs/LogsScreen.kt | `log cat`, `log tail` (no `--json`) | Xposed logs | screenshot | ✓ |
| VX-22 | Start a new log part (rotate) | ui/screens/logs/LogsViewModel.kt | `log clear` | Xposed logs | unit | ✓ |
| VX-23 | Save a bug report zip | ui/screens/logs/LogsViewModel.kt | none: gap | Xposed logs | unit | partial: saves log file, no zip |
| VX-24 | Verbose-logging switch; daemon may force it on | ui/screens/logs/LogsViewModel.kt | `config get verbose-log`, `config set verbose-log` | Xposed settings | unit | ✓ |
| VX-25 | Status notification toggle | ui/screens/home/SystemStatusScreen.kt | `config get status-notification`, `config set status-notification` | Xposed settings | screenshot | ✓ |
| VX-26 | Stop apps hiding their launcher icons | ui/screens/home/SystemStatusScreen.kt | none: gap | Xposed settings | screenshot | waiver: not built (needs Nitin waiver) |
| VX-27 | Pin manager launcher shortcut, asked once | data/repository/LaunchShortcut.kt | none: gap | Xposed settings | unit | waiver: Latch is the manager; no separate shortcut |
| VX-28 | Soft-reboot framework to apply scope changes | ui/screens/modules/ScopeViewModel.kt | none: gap | Engines | unit | ✓ |
| VX-29 | Browse module repo mirrors in the Store tab | ui/screens/repo/RepoScreen.kt | none: gap | Not ported | screenshot | n/a (not ported) |
| VX-30 | Module detail page; install and update from repo | ui/screens/repo/RepoDetailsScreen.kt | none: gap | Not ported | tablet | n/a (not ported) |
| VX-31 | Theme, language and floating-nav appearance | ui/screens/home/HomeAppearanceSheet.kt | none (UI-only) | Not ported | screenshot | n/a (not ported) |
| VX-32 | Troubleshoot guide with one-tap bug report | ui/screens/report/TroubleshootScreen.kt | none: gap | Not ported | screenshot | n/a (not ported) |
