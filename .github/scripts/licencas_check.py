#!/usr/bin/env python3
"""P5.5: every library in the release APK has an entry (with an allowed licence) in componentes.json.

Input: the output of `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.
Each entry of assets/licencas/componentes.json lists the Maven group prefixes it covers ("grupos").
Fails when a dependency group is not covered or an entry has a licence outside Apache/MIT/BSD/OFL.
"""
import json
import re
import sys

ALLOWED = {"Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause", "OFL-1.1"}


def main(deps_txt, componentes):
    groups = set()
    for line in open(deps_txt, encoding="utf-8"):
        m = re.search(r"[+\\]--- ([A-Za-z0-9_.\-]+):([A-Za-z0-9_.\-]+)", line)
        if m:
            groups.add(m.group(1))
    data = json.load(open(componentes, encoding="utf-8"))
    prefixes = []
    bad = []
    for c in data["componentes"]:
        if c["licenca"] not in ALLOWED:
            bad.append(f"licença não permitida: {c['nome']} ({c['licenca']})")
        prefixes += c.get("grupos", [])
    for g in sorted(groups):
        if not any(g == p or g.startswith(p + ".") for p in prefixes):
            bad.append(f"dependência sem entrada em componentes.json: {g}")
    print(f"{len(groups)} grupos de dependências; {len(prefixes)} prefixos declarados")
    if bad:
        print("\n".join(bad))
        return 1
    print("Licenças: todas as dependências estão em componentes.json")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
