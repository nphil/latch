#!/usr/bin/env python3
"""Fails if the minified release dex lost what the Hardware bridge's hooks need (release 0.1.8 shipped without it).

Usage: check-hooks.py <dir with classes*.dex | one .dex | .apk> <java_init.list>

Checks, on the real dex that ships:
  1. every class named in java_init.list exists, extends XposedModule, and still has its constructor and
     onSystemServerStarting(SystemServerStartingParam);
  2. every class that implements XposedInterface$Hooker still has intercept(Chain) -> Object, and at least one exists;
  3. the module and Hooker classes keep readable names (R8 did not rename them);
  4. every Hooker is in the bridge hook package (a stray lambda Hooker would be R8's to rewrite).
Needs dexdump from the Android SDK build-tools ($ANDROID_HOME or $ANDROID_SDK_ROOT).
"""
import glob
import os
import re
import subprocess
import sys
import tempfile
import zipfile

HOOKER = "Lio/github/libxposed/api/XposedInterface$Hooker;"
CHAIN = "Lio/github/libxposed/api/XposedInterface$Chain;"
MODULE = "Lio/github/libxposed/api/XposedModule;"
START_PARAM = "Lio/github/libxposed/api/XposedModuleInterface$SystemServerStartingParam;"
HOOK_PACKAGE = "Lnet/nateshome/rootmanager/feature/bridge/hook/"
READABLE = re.compile(r"/[A-Za-z][A-Za-z0-9_$]{3,};$")


def find_dexdump():
    for root in (os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), os.path.expanduser("~/.cache/android-sdk")):
        if root:
            found = sorted(glob.glob(os.path.join(root, "build-tools", "*", "dexdump")), key=lambda p: [int(x) for x in re.findall(r"\d+", p.split("build-tools")[1])])
            if found:
                return found[-1]
    sys.exit("check-hooks: dexdump not found (set ANDROID_HOME)")


def dex_files(arg, tmp):
    if os.path.isdir(arg):
        return sorted(glob.glob(os.path.join(arg, "classes*.dex")))
    if arg.endswith(".apk"):
        with zipfile.ZipFile(arg) as z:
            names = [n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)]
            z.extractall(tmp, names)
            return [os.path.join(tmp, n) for n in names]
    return [arg]


def parse(dump):
    """class descriptor -> {super, interfaces, methods: set of (name, type)}"""
    classes, cur, section, name = {}, None, None, None
    for line in dump.splitlines():
        m = re.match(r"\s+Class descriptor\s+: '(.*)'", line)
        if m:
            cur = classes.setdefault(m[1], {"super": None, "ifaces": [], "methods": set()})
            section = None
            continue
        if cur is None:
            continue
        m = re.match(r"\s+Superclass\s+: '(.*)'", line)
        if m:
            cur["super"] = m[1]
            continue
        if re.match(r"\s+Interfaces\s+-", line):
            section = "ifaces"
            continue
        if re.match(r"\s+(Direct|Virtual) methods\s+-", line):
            section = "methods"
            continue
        if re.match(r"\s+(Static|Instance) fields\s+-", line):
            section = None
            continue
        if section == "ifaces":
            m = re.match(r"\s+#\d+\s+: '(.*)'", line)
            if m:
                cur["ifaces"].append(m[1])
        elif section == "methods":
            m = re.match(r"\s+name\s+: '(.*)'", line)
            if m:
                name = m[1]
                continue
            m = re.match(r"\s+type\s+: '(.*)'", line)
            if m and name is not None:
                cur["methods"].add((name, m[1]))
                name = None
    return classes


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    dexdump = find_dexdump()
    errors = []
    classes = {}
    with tempfile.TemporaryDirectory() as tmp:
        files = dex_files(sys.argv[1], tmp)
        if not files:
            sys.exit(f"check-hooks: no dex files in {sys.argv[1]}")
        for f in files:
            classes.update(parse(subprocess.run([dexdump, f], capture_output=True, check=True).stdout.decode("utf-8", "replace")))

    entries = [l.strip() for l in open(sys.argv[2]) if l.strip() and not l.startswith("#")]
    if not entries:
        errors.append("java_init.list names no module class")
    for entry in entries:
        d = "L" + entry.replace(".", "/") + ";"
        c = classes.get(d)
        if c is None:
            errors.append(f"module class {entry} is missing from the dex (renamed or removed)")
            continue
        if c["super"] != MODULE:
            errors.append(f"{entry} no longer extends XposedModule (super is {c['super']})")
        if ("<init>", "()V") not in c["methods"]:
            errors.append(f"{entry} lost its no-argument constructor")
        if ("onSystemServerStarting", f"({START_PARAM})V") not in c["methods"]:
            errors.append(f"{entry} lost onSystemServerStarting(SystemServerStartingParam)")
        if not READABLE.search(d):
            errors.append(f"module class name was obfuscated: {d}")

    hookers = {d: c for d, c in classes.items() if HOOKER in c["ifaces"]}
    if not hookers:
        errors.append("no class implements XposedInterface$Hooker: the hooks would be dropped")
    for d, c in hookers.items():
        if ("intercept", f"({CHAIN})Ljava/lang/Object;") not in c["methods"]:
            errors.append(f"Hooker {d} has no intercept(Chain): Vector would throw AbstractMethodError and skip the hook")
        if not d.startswith(HOOK_PACKAGE):
            errors.append(f"Hooker {d} is outside the bridge hook package")
        if not READABLE.search(d):
            errors.append(f"Hooker class name was obfuscated: {d}")

    if errors:
        print("check-hooks: FAILED", file=sys.stderr)
        for e in errors:
            print("  - " + e, file=sys.stderr)
        sys.exit(1)
    print(f"check-hooks: ok ({len(entries)} module class, {len(hookers)} Hooker class: " + ", ".join(sorted(d[1:-1].rsplit('/', 1)[1] for d in hookers)) + ")")


main()
