# Magisk v31.1 feature parity map for Latch

| id | what it does | upstream file | Latch screen | test | status |
|---|---|---|---|---|---|
| MG-01 | Shows Magisk install state, version and not-installed status | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Home | screenshot | ✓ |
| MG-02 | Status card shows Zygisk enabled and ramdisk presence | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Engines | screenshot | ✓ |
| MG-03 | Install, update or reinstall Magisk based on its state | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeViewModel.kt | Home | unit | ✓ |
| MG-04 | Install method: patch image, direct install or inactive slot | app/apk/src/main/java/com/topjohnwu/magisk/ui/install/InstallDialog.kt | Home | screenshot | ✓ |
| MG-05 | Inactive-slot install warns it forces boot to that slot | app/apk/src/main/java/com/topjohnwu/magisk/ui/install/InstallDialog.kt | Home | screenshot | ✓ |
| MG-06 | Options: preserve dm-verity, force encryption, recovery mode | app/apk/src/main/java/com/topjohnwu/magisk/ui/install/InstallDialog.kt | Home | unit | ✓ |
| MG-07 | Live terminal output while patching, flashing or installing | app/apk/src/main/java/com/topjohnwu/magisk/ui/flash/FlashScreen.kt | Home | screenshot | ✓ |
| MG-08 | Uninstall Magisk: disables modules, removes root, re-encrypts storage | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Home | screenshot | ✓ |
| MG-09 | Restore stock boot images from backup in uninstall dialog | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeViewModel.kt | Home | unit | ✓ |
| MG-10 | Fix environment when Magisk requires additional setup | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeViewModel.kt | Home | unit | ✓ |
| MG-11 | Manager card: installed vs latest app version, update button | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Home | screenshot | waiver: Latch replaces the Magisk app (D1) |
| MG-12 | Download and install a newer Magisk manager app | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeViewModel.kt | Home | unit | waiver: Latch replaces the Magisk app (D1) |
| MG-13 | Dismissable notice to download Magisk only from GitHub | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Home | screenshot | waiver: Magisk-app notice |
| MG-14 | Support and follow links: donate, social accounts, source | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Home | screenshot | waiver: Magisk donation links |
| MG-15 | Reboot menu: reboot, soft reboot when supported, recovery, bootloader, download | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Reboot menu | screenshot | partial: no Download mode (not in the ticket) |
| MG-16 | Reboot menu: safe mode, shown on Magisk 28+ | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Reboot menu | unit | ✓ |
| MG-17 | Reboot to EDL (decision D12, not ported) | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Not ported | unit | n/a (not ported) |
| MG-18 | Root list grid of apps that asked for root, shared-UID badge | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserScreen.kt | Root list | tablet | ✓ |
| MG-19 | Empty state: no apps have asked for root yet | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserScreen.kt | Root list | screenshot | ✓ |
| MG-20 | Per-app allow/deny switch, gated by user authentication | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserViewModel.kt | Root list | unit | partial: allow switch not auth-gated |
| MG-21 | Grant Superuser to a new app via the add button | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserGrantScreen.kt | Root list | screenshot | ✓ |
| MG-22 | Grant picker: search, sort, show system or core apps | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserGrantViewModel.kt | Root list | unit | ✓ |
| MG-23 | Root detail: app icon, title, package name, UID | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserDetailScreen.kt | Root detail | screenshot | ✓ |
| MG-24 | Per-app restrict switch, shown when restrict mode is on | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserDetailScreen.kt | Root detail | unit | partial: restricted shown whenever supported |
| MG-25 | Per-app notifications switch for grant and deny events | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserDetailScreen.kt | Root detail | unit | ✓ |
| MG-26 | Per-app logging switch for root requests | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserDetailScreen.kt | Root detail | unit | ✓ |
| MG-27 | Revoke an app's root, with confirmation or authentication | app/apk/src/main/java/com/topjohnwu/magisk/ui/superuser/SuperuserDetailScreen.kt | Root detail | unit | ✓ |
| MG-28 | Grant and deny notifications for root requests | app/core/src/main/java/com/topjohnwu/magisk/core/view/Notifications.kt | Ask | unit | ✓ |
| MG-29 | Root user authentication via biometric or device credential | app/core/src/main/java/com/topjohnwu/magisk/core/Config.kt | Settings | unit | ✓ |
| MG-30 | Multiuser mode: owner only, owner managed, user independent | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-31 | Mount namespace: global, inherit or isolated | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-32 | Restrict root for new apps by default, Magisk 30.1+ | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-33 | Superuser notification mode dropdown | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-34 | Logs: switch between Superuser and Magisk tabs | app/apk/src/main/java/com/topjohnwu/magisk/ui/log/LogScreen.kt | Logs | screenshot | ✓ |
| MG-35 | Logs: save log to file, clear log | app/apk/src/main/java/com/topjohnwu/magisk/ui/log/LogViewModel.kt | Logs | unit | ✓ |
| MG-36 | Superuser log rows: granted or denied, SELinux context, groups | app/apk/src/main/java/com/topjohnwu/magisk/ui/log/MagiskLogParser.kt | Logs | unit | ✓ |
| MG-37 | Zygisk on/off switch, with reboot-to-apply notice | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Engine settings | unit | ✓ |
| MG-38 | Denylist on/off switch, shown when Zygisk is supported | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Engine settings | unit | ✓ |
| MG-39 | Systemless hosts: create a hosts module for ad blocking | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Engine settings | unit | ✓ |
| MG-40 | Denylist app list with search, system and core app filters | app/apk/src/main/java/com/topjohnwu/magisk/ui/deny/DenyListScreen.kt | DenyList | unit | ✓ |
| MG-41 | Denylist sort: name, package, install or update time, reverse | app/apk/src/main/java/com/topjohnwu/magisk/ui/deny/DenyListViewModel.kt | DenyList | unit | ✓ |
| MG-42 | Denylist: toggle apps and their processes on or off | app/apk/src/main/java/com/topjohnwu/magisk/ui/deny/DenyListViewModel.kt | DenyList | unit | ✓ |
| MG-43 | Modules empty state: "No module installed" | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleScreen.kt | Modules | screenshot | ✓ |
| MG-44 | Module enable/disable switch | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleViewModel.kt | Modules | unit | ✓ |
| MG-45 | Module remove, or restore (undo) button | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleViewModel.kt | Modules | unit | ✓ |
| MG-46 | Module action button runs the module's action script | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleScreen.kt | Modules | unit | ✓ |
| MG-47 | Action output screen: exit warning, save log | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ActionScreen.kt | Module detail | screenshot | ✓ |
| MG-48 | Module update button when a newer version is ready | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleViewModel.kt | Modules | unit | partial: via Discover update feed |
| MG-49 | Install module from storage after confirmation | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleScreen.kt | Modules | screenshot | ✓ |
| MG-50 | Browse and download online modules | app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleScreen.kt | Modules | screenshot | partial: Browse opens Discover |
| MG-51 | Update channel: stable, beta, debug, or custom URL | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsViewModel.kt | Settings | unit | ✓ |
| MG-52 | Background update checks, needs notification permission | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | waiver: check on open and while open, no background job |
| MG-53 | DNS over HTTPS for downloads | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-54 | Download path for saved files | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-55 | Randomize output file names of patched images and tar files | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | unit | ✓ |
| MG-56 | Language picker, or system locale settings | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | screenshot | ✓ |
| MG-57 | Color mode: light, dark, follow system, dynamic color | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | screenshot | ✓ |
| MG-58 | Two-column Settings layout on wide screens | app/apk/src/main/java/com/topjohnwu/magisk/ui/settings/SettingsScreen.kt | Settings | tablet | ✓ |
| MG-59 | Two-column Home layout on wide screens | app/apk/src/main/java/com/topjohnwu/magisk/ui/home/HomeScreen.kt | Home | tablet | ✓ |

Not in the v31.1 app UI (grep found none): tapjack, auto response, request timeout, hide app.