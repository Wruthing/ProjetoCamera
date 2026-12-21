#!/usr/bin/env python3
"""P1.4 guard: fails the build when a composable of a main screen takes an UNSTABLE parameter.

Reads the Compose compiler reports (<module>/build/compose_compiler/<module>-composables.txt,
produced with -PcomposeReports=true). With strong skipping an unstable parameter is compared by
identity, so a state object rebuilt with copy() on every tick (slider, scopes, progress) would
recompose the whole panel each time. Exceptions below are inherent to the framework and listed
with the reason.
"""
import pathlib
import re
import sys

MODULES = ["core-ui", "studio", "photo", "gallery", "probe", "app"]
ALLOWED = {
    # AnimatedVisibilityScope comes from AnimatedContent/SharedTransition; Compose itself marks it unstable.
    ("Thumb", "avs"), ("GridView", "avs"), ("DetailView", "avs"), ("FullImage", "avs"), ("ZoomableImage", "avs"),
    # NavHostController is created once by rememberNavController() and lives for the whole activity.
    ("AppNavHost", "nav"),
    # The LUT preview frame (FloatArray) is captured once per opened video; arrays cannot be declared stable.
    ("rememberLutThumb", "frame"), ("LutLibraryContent", "frame"), ("LutCard", "frame"),
}


def main(root):
    bad, seen = [], 0
    for m in MODULES:
        f = pathlib.Path(root, m, "build", "compose_compiler", f"{m}-composables.txt")
        if not f.exists():
            bad.append(f"relatório ausente: {f} (rode com -PcomposeReports=true)")
            continue
        seen += 1
        fn = None
        for line in f.read_text().splitlines():
            h = re.search(r"fun (?:[\w.]+\.)?(\w+)\(", line)
            if h:
                fn = h.group(1)
                continue
            p = re.match(r"\s+unstable (\w+):", line)
            if p and fn and (fn, p.group(1)) not in ALLOWED:
                bad.append(f"{m}: {fn}({p.group(1)}) instável")
    if bad:
        print("Parâmetros instáveis em telas principais:")
        print("\n".join(" - " + b for b in bad))
        return 1
    print(f"Compose: nenhum parâmetro instável fora da lista justificada ({seen} módulos)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "."))
