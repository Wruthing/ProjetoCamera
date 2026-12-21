#!/usr/bin/env python3
"""Notes for the `ultimo` pre-release (P0): version, date, short hash and the last 5 commits in
plain Portuguese. Commits are in English (Conventional Commits); each one may carry a trailer
`Resumo: <frase em pt-BR>` (D21), which is used when present. Otherwise the type is translated
and the English subject is kept."""
import datetime
import subprocess
import sys

TYPES = {
    "feat": "Novidade", "fix": "Correção", "perf": "Desempenho", "docs": "Documentação",
    "test": "Testes", "refactor": "Reorganização do código", "ci": "Automação do GitHub",
    "build": "Build", "chore": "Manutenção", "style": "Estilo", "revert": "Desfeito",
}


def commits(n=5):
    out = subprocess.run(["git", "log", f"-{n}", "--format=%h%x1f%s%x1f%b%x1e"], capture_output=True, text=True, check=True).stdout
    for rec in out.split("\x1e"):
        rec = rec.strip("\n")
        if not rec:
            continue
        h, subject, body = (rec.split("\x1f") + ["", ""])[:3]
        yield h, subject, body


def plain(subject, body):
    for line in body.splitlines():
        if line.lower().startswith("resumo:"):
            return line.split(":", 1)[1].strip()
    head, sep, rest = subject.partition(":")
    if not sep:
        return subject
    kind = head.split("(")[0].rstrip("!").strip().lower()
    return f"{TYPES.get(kind, 'Mudança')}: {rest.strip()}"


def main(version, sha):
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%d/%m/%Y %H:%M UTC")
    print(f"**Versão:** {version}  ")
    print(f"**Data do build:** {now}  ")
    print(f"**Commit:** {sha[:7]}")
    print()
    print("Esta pré-release é refeita pelo CI a cada mudança que passa em todos os testes. É sempre o APK mais novo.")
    print()
    print("## O que mudou (últimos 5 commits)")
    for h, s, b in commits():
        print(f"- {plain(s, b)} ({h})")
    print()
    print("## Como instalar")
    print("1. No celular, baixe o arquivo `.apk` desta página.")
    print("2. Toque nele e instale por cima da versão atual.")
    print("3. Se aparecer erro de assinatura diferente, desinstale o ProjetoCamera e instale de novo.")
    print("4. Em Mais > Sobre, confira se o hash do build é o mesmo do commit acima.")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
