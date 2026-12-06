# MMRL + WebUI X + KernelSU WebUI parity map

| id | what it does | upstream file | Latch screen | test |
|---|---|---|---|---|
| MM-01 | Adds a repository from a URL. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/RepositoriesViewModel.kt (`insert`); mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repositories/RepositoriesScreen.kt | Discover | unit |
| MM-02 | Deletes a repository after a confirmation dialog. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repositories/RepositoriesList.kt | Discover | screenshot |
| MM-03 | Refreshes all repositories and reports success. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/RepositoriesViewModel.kt (`getUpdate`); strings `repo_update_service` | Discover | unit |
| MM-04 | Per-repo options: update, delete, website, donate, support. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repositories/RepositoriesList.kt; mmrl:app/src/main/res/values/strings.xml (`repo_options_*`) | Discover | screenshot |
| MM-05 | Browses the curated repository catalogue. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/exploreRepositories/ExploreRepositoriesScreen.kt | Discover | screenshot |
| MM-06 | Browses one repository's module list. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repository/RepositoryScreen.kt | Discover | screenshot |
| MM-07 | Switches module rows between compact and detailed layouts. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repository/ModuleItemCompact.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repository/ModuleItemDetailed.kt | Discover | tablet |
| MM-08 | Searches modules across all repositories. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/search/SearchScreen.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/SearchViewModel.kt | Discover | unit |
| MM-09 | Sorts modules by name, updated time or size. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repository/RepositoryMenu.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/ModulesViewModel.kt (`comparator`) | Discover | unit |
| MM-10 | Pins installed, updatable or has-root modules to the top. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repository/RepositoryMenu.kt (`menu_pin_*`) | Discover | unit |
| MM-11 | Toggles icons, covers, licence, verified badges and system apps. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repository/RepositoryMenu.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesMenu.kt (`menu_show_*`) | Discover | screenshot |
| MM-12 | Shows the module readme as rendered markdown. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/DescriptionScreen.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/AboutModule.kt | Module page | screenshot |
| MM-13 | Lists versions with per-version install or update. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/items/VersionsItem.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/VersionSelectBottomSheet.kt | Module page | unit |
| MM-14 | Opens a per-version changelog sheet from the changelog URL. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/component/VersionItemBottomSheet.kt (`ChangelogItem`) | Module page | unit |
| MM-15 | Opens screenshots in a full-screen preview. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Screenshots.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/activity/ScreenshotsPreviewScreen.kt | Module page | tablet |
| MM-16 | Lists anti-features with a description for each. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Information0.kt; mmrl:docs/ANTI-FEATURES.md | Module page | unit |
| MM-17 | Shows requirements: minimum root version and Android OS. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Information.kt | Module page | unit |
| MM-18 | Warns before install on unsupported device, arch or root. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Alerts.kt | Module page | unit |
| MM-19 | Install confirm lists required dependency modules. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/items/InstallConfirmDialog.kt | Module page | screenshot |
| MM-20 | Module info: id, licence, size, dates, provider, links. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Information.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Information0.kt | Module page | screenshot |
| MM-21 | Feature tags (service, zygisk, webui, action) with help text. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/items/TagItem.kt; mmrl:app/src/main/res/values/strings.xml (`view_module_features_*`) | Module page | unit |
| MM-22 | Sets notify or ignore for a module's update checks. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/moduleView/sections/Toolbar0.kt (`view_module_update_notify`) | Module detail | unit |
| MM-23 | Adds a module from a repo page to the bulk queue. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/BulkInstallViewModel.kt (`addBulkModule`); mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/repositories/items/BulkBottomSheet.kt | Update queue | unit |
| MM-24 | Downloads queued modules with progress, skips existing, reports failure. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/BulkInstallViewModel.kt (`downloadMultiple`, `getProgress`) | Update queue | unit |
| MM-25 | Checks installed modules for updates on a timer. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/ModuleViewModel.kt (`setUpdatesTag`); strings `settings_check_modules_update*` | Settings | unit |
| MM-26 | Updates all installed modules at once (not found upstream). | None: MMRL only has a per-module Update button | Update queue | unit |
| MM-27 | Per-module Update button on the installed list. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesList.kt (`UpdateButton`) | Modules | screenshot |
| MM-28 | Enable or disable switch on each installed row. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesList.kt (`isModuleEnabled`) | Modules | unit |
| MM-29 | Removes a module, or restores one marked for removal. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesList.kt (`RemoveOrRestore`) | Modules | unit |
| MM-30 | Action button runs the module's action script. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesList.kt (`ActionButton`); mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/ActionViewModel.kt | Modules | unit |
| MM-31 | Installed row shows version, author, last updated, state. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModuleItem.kt | Modules | screenshot |
| MM-32 | Sorts, filters and pins the installed list (pin WebUI, action, enabled). | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesMenu.kt (`menu_pin_*`) | Modules | unit |
| MM-33 | Installs a local module zip from the system file picker. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/modules/ModulesScreen.kt (`GetMultipleContents`); mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/InstallViewModel.kt (`installModules`) | Update queue | unit |
| MM-34 | Install console streams flashing output live. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/activity/terminal/install/InstallScreen.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/InstallViewModel.kt (`onStdout`, `onStderr`) | Console | screenshot |
| MM-35 | Action console streams script output live. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/activity/terminal/action/ActionScreen.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/ActionViewModel.kt | Console | screenshot |
| MM-36 | Saves console or log output to a chosen file. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/TerminalViewModel.kt (`writeLogsTo`) | Console | unit |
| MM-37 | Asks to reboot after install, with confirm or dismiss. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/activity/terminal/install/InstallScreen.kt (`install_screen_reboot_*`) | Console | screenshot |
| MM-38 | Blacklisted module: install disabled and warning shown. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/repository/LocalRepository.kt (`getBlacklistById`); mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/InstallViewModel.kt | Module page | unit |
| MM-39 | Blacklist-alerts switch in Security settings. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/security/SecurityScreen.kt | Settings | unit |
| MM-40 | WebUI engine choice: WX, KernelSU, or prefer-module. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/modules/ModulesScreen.kt | Settings | unit |
| MM-41 | Settings hub linking appearance, security, updates, modules, other. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/SettingsScreen.kt | Settings | screenshot |
| MM-42 | Updates settings: check app updates, include pre-releases. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/updates/UpdatesScreen.kt | Settings | unit |
| MM-43 | Other settings: DNS-over-HTTPS, download path, WebUI X package. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/other/OtherScreen.kt | Settings | unit |
| MM-44 | App changelog list with pre-release tag. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/changelogs/ChangelogScreen.kt | Settings | screenshot |
| MM-45 | Appearance: palette, dark mode, app theme. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/appearance/AppearanceScreen.kt | Settings | screenshot |
| MM-46 | Home: app-update card and module analytics. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/home/HomeScreen.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/viewmodel/HomeViewModel.kt | Not ported | screenshot |
| MM-47 | Built-in shell terminal screen. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/terminal/TerminalScreen.kt | Not ported | screenshot |
| MM-48 | Log viewer for app logcat output. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/logviewer/LogScreen.kt | Not ported | screenshot |
| MM-49 | Developer settings and module ID display. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/developer/DeveloperScreen.kt | Not ported | unit |
| MM-50 | SU enable toggle and KernelSU advanced API switches. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/screens/settings/security/SecurityScreen.kt (`KsuNative`) | Not ported | unit |
| MM-51 | Crash handler and first-run setup screens. | mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/activity/CrashHandlerScreen.kt; mmrl:app/src/main/kotlin/com/dergoogler/mmrl/ui/activity/SetupScreen.kt | Not ported | unit |
| MM-52 | Serves module webroot files to the WebUI. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/pathHandlers/WebrootPathHandler.kt | WebUI | unit |
| MM-53 | Reads webroot config.json and bundle.mx env flags. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/model/module/WebrootConfig.kt; webuix:app/src/main/java/com/dergoogler/mmrl/wx/model/module/ModulePaths.kt | WebUI | unit |
| MM-54 | Injects custom head JS and CSS from the module config dir. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/pathHandlers/WebrootPathHandler.kt (`customJsHead`) | WebUI | unit |
| MM-55 | Remote URL override for WebUI debugging. | mmrl:app/src/main/res/values/strings.xml (`settings_webui_remote_url*`) | Not ported | unit |
| MM-56 | `ksu.exec(cmd)`: runs as root, returns stdout. | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt (`exec`) | WebUI | unit |
| MM-57 | `ksu.exec(cmd, options, cb)`: cwd and env, callback gets code, out, err. | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt (`exec`, `processOptions`) | WebUI | unit |
| MM-58 | `ksu.spawn`: streams stdout and stderr, then exit or error events. | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt (`spawn`) | WebUI | unit |
| MM-59 | `ksu.toast(msg)`: shows a short toast. | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt (`toast`) | WebUI | screenshot |
| MM-60 | `ksu.fullScreen` and `enableEdgeToEdge`: hide system bars, inset handling. | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt (`fullScreen`, `enableEdgeToEdge`) | WebUI | tablet |
| MM-61 | `ksu.moduleInfo()`: returns module directory and metadata. | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt (`moduleInfo`) | WebUI | unit |
| MM-62 | `ksu.pm()`: listPackages, getPackagesInfo (top-level versions deprecated). | kernelsu:app/src/main/java/me/weishu/kernelsu/ui/webui/WebViewInterface.kt; webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/ksu/KsuPm.kt | WebUI | unit |
| MM-63 | `ksu.io()`: File, FileInputStream, FileOutputStream, RandomAccessFile. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/ksu/KsuIO.kt | WebUI | unit |
| MM-64 | `ksu.execBool(cmd)` and `ksu.mmrl()` identity check. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/ksu/KernelSUInterface.kt | WebUI | unit |
| MM-65 | WX `fs`: readFile, writeFile, rm, rename, streams (permission-gated). | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/FileSystemInterface.kt | WebUI | unit |
| MM-66 | WX `localStorage` per module: getItem, setItem, removeItem, key. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/LocalStorageInterface.kt | WebUI | unit |
| MM-67 | WX `prompt`, `confirm`, and biometric `protectedConfirm` dialogs. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/DialogInterface.kt | WebUI | screenshot |
| MM-68 | WX `webui`: getCurrentRootManager, createShortcut, launchOverlay. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/ApplicationInterface.kt | WebUI | unit |
| MM-69 | WX legacy `mod`: getManager, getMmrl, createShortcut, hasShortcut. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/interfaces/legacy/ModuleInterface.kt | WebUI | unit |
| MM-70 | Permission gate on each JS API before first use. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/util/Permissions.kt | WebUI | unit |
| MM-71 | Non-root module manager: WebUI without su. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/util/NonRootModuleManager.kt | Not ported | unit |
| MM-72 | Launches WebUI in an existing or new process. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/activity/ExistingProcessWebUIActivity.kt; webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/webui/activity/NewProcessWebUIActivity.kt | WebUI | tablet |
| MM-73 | Blob downloads triggered from WebUI pages. | kernelsu:app/src/main/assets/webview/download.js | WebUI | unit |
| MM-74 | WX dev tools: file explorer, config editor, response headers. | webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/screens/modules/screens/ConfigEditorScreen.kt; webuix:app/src/main/java/com/dergoogler/mmrl/wx/ui/screens/fileexplorer/FileExplorerScreen.kt | Not ported | screenshot |