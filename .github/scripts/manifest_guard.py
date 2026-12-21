#!/usr/bin/env python3
"""P0 guard: fails if the APK manifest brings back in-app capture (D19).

Reads `aapt2 dump xmltree --file AndroidManifest.xml` output and fails on:
- uses-permission RECORD_AUDIO (anywhere);
- a <service> whose foregroundServiceType has the camera (0x40) or microphone (0x80) bit;
- an <activity>/<activity-alias> with an intent-filter for a camera action (our own camera screen).
<queries> may name camera actions: that is how "Gravar em Samsung Log" finds the Samsung app.
"""
import re
import sys

CAMERA_ACTIONS = {
    "android.media.action.IMAGE_CAPTURE", "android.media.action.IMAGE_CAPTURE_SECURE",
    "android.media.action.VIDEO_CAPTURE", "android.media.action.STILL_IMAGE_CAMERA",
    "android.media.action.STILL_IMAGE_CAMERA_SECURE", "android.media.action.VIDEO_CAMERA",
}
FGS_CAMERA, FGS_MICROPHONE = 0x40, 0x80


def parse(lines):
    """Element tree from the indented xmltree text: (name, attrs, children)."""
    root = ("root", {}, [])
    stack = [(-1, root)]
    for line in lines:
        m = re.match(r"^(\s*)E: ([\w-]+)", line)
        if m:
            depth = len(m.group(1))
            while stack[-1][0] >= depth:
                stack.pop()
            node = (m.group(2), {}, [])
            stack[-1][1][2].append(node)
            stack.append((depth, node))
            continue
        a = re.match(r'^\s*A: (?:\S*:)?(\w+)\(0x[0-9a-f]+\)=(?:"([^"]*)"|(?:\(type [^)]*\))?(@0x[0-9a-fA-F]+|0x[0-9a-fA-F]+|-?\d+|true|false))', line)
        if a and len(stack) > 1:
            stack[-1][1][1][a.group(1)] = a.group(2) if a.group(2) is not None else a.group(3)
    return root


def walk(node, path=()):
    yield node, path
    for c in node[2]:
        yield from walk(c, path + (node[0],))


# P5.4: the only components other apps may reach
EXPORTED_OK = {
    "br.com.projetocamera.app.MainActivity",                          # launcher, Share and Open with
    "androidx.profileinstaller.ProfileInstallReceiver",               # protected by android.permission.DUMP
}
QUERIES_OK = {"com.sec.android.app.camera", "android.media.action.VIDEO_CAMERA", "android.media.action.IMAGE_CAPTURE",
              "android.media.action.STILL_IMAGE_CAMERA"}


def hardening(tree):
    out = []
    for node, parents in walk(tree):
        name, attrs, _ = node
        if name == "application":
            if attrs.get("allowBackup") not in ("0x0", "false", "0"):
                out.append(f"allowBackup deveria ser false (está {attrs.get('allowBackup')})")
            if "dataExtractionRules" not in attrs:
                out.append("falta dataExtractionRules")
            if attrs.get("usesCleartextTraffic") not in (None, "0x0", "false", "0"):
                out.append("usesCleartextTraffic ligado")
        if name in ("activity", "activity-alias", "service", "receiver", "provider"):
            exp = attrs.get("exported")
            if exp not in (None, "0x0", "false", "0") and attrs.get("name") not in EXPORTED_OK:
                out.append(f"{name} exportado sem necessidade: {attrs.get('name')}")
            if attrs.get("name") == "androidx.profileinstaller.ProfileInstallReceiver" and attrs.get("permission") != "android.permission.DUMP":
                out.append("ProfileInstallReceiver sem a permissão DUMP")
        if "queries" in parents and name in ("package", "action"):
            v = attrs.get("name")
            if v not in QUERIES_OK:
                out.append(f"<queries> com item a mais: {v}")
    return out


def main(path):
    tree = parse(open(path, encoding="utf-8").read().splitlines())
    problems = hardening(tree)
    for node, parents in walk(tree):
        name, attrs, children = node
        if name == "uses-permission" and attrs.get("name", "").endswith("RECORD_AUDIO"):
            problems.append("permissão RECORD_AUDIO")
        if name == "service":
            fgs = attrs.get("foregroundServiceType")
            if fgs:
                bits = int(fgs, 16) if fgs.startswith("0x") else int(fgs) if fgs.lstrip("-").isdigit() else 0
                if bits & (FGS_CAMERA | FGS_MICROPHONE):
                    problems.append(f"serviço de câmera/microfone: {attrs.get('name')} ({fgs})")
        if name in ("activity", "activity-alias") and "queries" not in parents:
            for sub, _ in walk(node):
                if sub[0] == "action" and sub[1].get("name") in CAMERA_ACTIONS:
                    problems.append(f"activity de câmera própria: {attrs.get('name')} ({sub[1].get('name')})")
    if problems:
        print("Manifesto com problema (D19 / P5.4):")
        for p in problems:
            print(" -", p)
        return 1
    print("Manifesto sem câmera própria, sem microfone, sem serviço de câmera; exportações, backup e queries mínimos: OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
