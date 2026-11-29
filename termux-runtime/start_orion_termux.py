#!/usr/bin/env python3
"""Interactive ORION Termux entry point. Run manually; no background service."""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from orion_termux_runtime import OrionTermuxRuntime


def main() -> int:
    parser = argparse.ArgumentParser(description="ORION — assistant Termux")
    parser.add_argument("--data", default=str(Path.home() / "ORION_DATA" / "data"))
    parser.add_argument("--model-url", default="http://127.0.0.1:8080")
    parser.add_argument("--no-web", action="store_true")
    args = parser.parse_args()

    from orion_termux_runtime import LocalQwenClient
    model = LocalQwenClient(args.model_url)
    runtime = OrionTermuxRuntime(
        args.data, model=model,
        search_provider=OfflineProvider() if args.no_web else None,
    )
    print("O.R.I.O.N. — Comprendre. Anticiper. Analyser. Agir.")
    print("Commandes : /status, /voice on, /voice off, /listen, /speak TEXTE,")
    print("            /search QUESTION, /document CHEMIN, /translate TEXTE, /quit")
    print("La voix reste désactivée tant que /voice on n'a pas été demandé.")
    try:
        while True:
            try:
                line = input("\nVous > ").strip()
            except (EOFError, KeyboardInterrupt):
                print("\nORION : session terminée.")
                break
            if not line:
                continue
            if line in {"/quit", "/exit"}:
                break
            if line == "/status":
                print(json_status(runtime.status()))
                continue
            if line == "/voice on":
                runtime.enable_microphone(True)
                print("Microphone activé à la demande. /listen lance une seule écoute.")
                continue
            if line == "/voice off":
                runtime.enable_microphone(False)
                print("Microphone désactivé.")
                continue
            if line == "/listen":
                try:
                    heard = runtime.listen_once()
                    print("Vous (voix) :", heard)
                    print("ORION :", runtime.respond(heard))
                except Exception as exc:
                    print("Voix indisponible :", type(exc).__name__)
                continue
            if line.startswith("/speak "):
                print("Synthèse vocale :", "OK" if runtime.speak(line[7:]) else "indisponible")
                continue
            if line.startswith("/search "):
                try:
                    execution = runtime.search_web(line[8:])
                    result = execution.response
                    for item in result.results[:8]:
                        print(f"- {item.title}\n  {item.snippet}\n  {item.canonical_url}")
                except Exception as exc:
                    print("Recherche indisponible :", type(exc).__name__)
                continue
            if line.startswith("/document "):
                try:
                    doc = runtime.import_document(line[10:].strip())
                    print(f"Document : {doc.status.value} | {len(doc.chunks)} extraits")
                    print("Pour enregistrer un extrait, utilisez l'API runtime.save_document_chunks(ids).")
                except Exception as exc:
                    print("Import impossible :", type(exc).__name__)
                continue
            if line.startswith("/translate "):
                result = runtime.translate(line[11:], "auto", "fr")
                print("ORION :", getattr(result, "text", str(result)))
                continue
            answer = runtime.respond(line)
            print("\nORION :", answer)
    finally:
        runtime.close()
    return 0


def json_status(status):
    import json
    return json.dumps(status, ensure_ascii=False, indent=2)


class OfflineProvider:
    def search(self, query, limit):
        return []


if __name__ == "__main__":
    raise SystemExit(main())
