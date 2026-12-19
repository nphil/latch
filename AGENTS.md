# Latch: standing rules

Latch is one Android app for root access, modules and updates. It is a shell over stock tools (Magisk and Vector today). The plan is `PLAN.md`; progress and the resume point are in `STATUS.md`. Read `STATUS.md` and only the phase in progress; do not re-read or re-verify the rest.

**Sync first.** Work can land on `origin/main` from other chats (for example through a worktree such as `/data/home/Latch-bridge-fix`). Start every session with `git fetch` and `git status -sb`; when the checkout is behind `origin/main` and clean, fast-forward it (`git pull --ff-only`) before reading `STATUS.md` or editing. If the workspace refuses the pull, say so to Nitin and read `git show origin/main:STATUS.md` instead of the stale copy.

## Tablet hardware rules (Xiaomi Pad 8 Pro, `piano`; these travel with the device)

Preserve the ability to enter **bootloader Fastboot with physical buttons**, even if Android and recovery no longer boot. This applies to every experiment on Nitin's tablet, regardless of tool or connection.

- **Avoid Fastboot for routine work.** Prefer Android/ADB or a working recovery. If Fastboot is needed for a write, explain why the safer route is insufficient and obtain approval for the exact partition and slot. Permission for one image, slot, or attempt is not blanket permission.
- **Do not modify the bootloader or its supporting boot chain by default, through any interface.** Treat bootloader firmware (for example Qualcomm `abl`, `xbl`, `xbl_config`), the partition table, and unidentified early-boot firmware as protected. No blanket firmware flashes, erase-all scripts, or bootloader relocking. Inspect the targets of installers and update packages; stop if their write scope is unknown.
- **Keep a way back.** Re-read the actual model, active slot and target before writing. Leave the other slot untouched. Distinguish a device backup from a matching factory image, and an acknowledged write from verified readback. Do not replay an uncertain write after reconnect.
- **Exceptions require a separate decision** with Nitin's explicit approval; nothing in `PLAN.md` grants one.
- **Do not count on Qualcomm EDL/9008.** No EDL writes or destructive tests to establish recoverability.

For this project that means:
- No task in `PLAN.md` writes a boot image on the tablet. Running Latch's engine install, update, restore or uninstall flow on the tablet is gate G5: Nitin's approval for the exact partition and slot, each time.
- Agents never reboot the tablet to bootloader, recovery or EDL, and never uninstall the Magisk app, MMRL or WebUI X before gate G4.
- Always keep a second way to root: Termux's grant (SSH) stays in place.

Wireless access while Android runs: `ssh -i ~/.ssh/cody_xiaomipad -p 8022 -o UserKnownHostsFile=~/.ssh/known_hosts_xiaomipad u0_a350@192.168.1.35`, then `su -c '<cmd>'` for root. `sshd` must be started in Termux after a reboot; the address can change.

## Project rules

- Gates G1 to G5 in `PLAN.md` section 5 need Nitin's answer. A signed release is published only after his OK for that release (G3).
- The brand name appears only under `brand/` and in the README. App id `net.nateshome.rootmanager` and module id `rootmanager_helper` never change.
- Raw captures from the tablet (package lists, logs, databases) stay in `fixtures-private/` and out of git. The repository is public.
- Never print, commit or copy the release keystore or its password.
- The Hardware bridge hooks are loaded by name by Vector. A release build must pass `:app:checkReleaseHooks` (`tools/check-hooks.py`, part of `assembleRelease`). Never use a Kotlin lambda as an Xposed `Hooker`; use `ChainHooker`.
- Features depend on `core` and `ui` only. Root commands go through `RootShell` with the shared quoting helper. `RootShell.run` puts every command in a subshell (`Subshell`), so `exit`, `cd`, `set -e` and traps in a command cannot touch the shared root shell; a dead shared shell is reopened once.
- Reference source is in `~/.cache/latch-ref/`; read it there. Builds and tests go through `run_on_worker`; helpers run only their own module's tests.
- Licence GPL-3.0; keep upstream copyright notices on ported files.
