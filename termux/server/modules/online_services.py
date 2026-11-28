"""Services en ligne facultatifs : recherche Web et traduction locale."""
from __future__ import annotations

import re
from html.parser import HTMLParser
from urllib.parse import quote_plus, urlparse, parse_qs
from urllib.request import Request, urlopen
from urllib.error import URLError, HTTPError
import json
import os

class _DuckParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.items = []
        self.current = None
        self.capture = None
        self.buffer = []

    def _flush(self):
        if self.current and self.current["title"] and self.current["url"]:
            if self.current not in self.items:
                self.items.append(self.current)
        self.current = None
        self.capture = None
        self.buffer = []

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        classes = set((attrs.get("class") or "").split())
        if tag == "a" and "result__a" in classes:
            self._flush()
            href = attrs.get("href", "")
            parsed = urlparse(href)
            if "duckduckgo.com" in (parsed.hostname or ""):
                href = parse_qs(parsed.query).get("uddg", [href])[0]
            self.current = {"title": "", "url": href, "snippet": ""}
            self.capture = "title"
            self.buffer = []
        elif self.current and ("result__snippet" in classes or "result-snippet" in classes):
            self.capture = "snippet"
            self.buffer = []

    def handle_data(self, data):
        if self.current and self.capture:
            self.buffer.append(data)

    def handle_endtag(self, tag):
        if not self.current:
            return
        if tag == "a" and self.capture == "title":
            self.current["title"] = " ".join("".join(self.buffer).split())
            self.capture = None
            self.buffer = []
        elif self.capture == "snippet" and tag in {"a", "td", "div"}:
            snippet = " ".join("".join(self.buffer).split())
            if snippet:
                self.current["snippet"] = snippet
            self.capture = None
            self.buffer = []

    def close(self):
        super().close()
        self._flush()

def rechercher_web(query: str, limit: int=5) -> list[dict]:
    if not isinstance(query,str) or not 2 <= len(query.strip()) <= 300:
        raise ValueError("La recherche doit contenir entre 2 et 300 caractères.")
    try: limit=max(1,min(int(limit),8))
    except (TypeError,ValueError): limit=5
    url="https://html.duckduckgo.com/html/?q="+quote_plus(query.strip())
    req=Request(url,headers={"User-Agent":"Mozilla/5.0 (compatible; ORION/1.0)","Accept":"text/html"})
    with urlopen(req,timeout=12) as response:
        raw=response.read(1_500_000).decode("utf-8","replace")
    parser=_DuckParser()
    parser.feed(raw)
    parser.close()
    results=[]
    for item in parser.items:
        parsed=urlparse(item["url"])
        if parsed.scheme not in {"http","https"} or not parsed.netloc:
            continue
        results.append(item)
        if len(results)>=limit: break
    return results

def traduire_local(text: str, source: str="auto", target: str="fr") -> str:
    if not isinstance(text,str) or not 1 <= len(text.strip()) <= 2500:
        raise ValueError("Le texte à traduire doit contenir entre 1 et 2500 caractères.")
    allowed={"auto","fr","en"}
    if source not in allowed or target not in {"fr","en"} or source==target:
        raise ValueError("Langues prises en charge : français et anglais.")
    endpoint=os.environ.get("ORION_QWEN_CHAT_URL","http://127.0.0.1:8080/v1/chat/completions")
    prompt=("Traduis fidèlement le texte suivant de "+("la langue détectée" if source=="auto" else source)+
            " vers "+("le français" if target=="fr" else "l'anglais")+
            ". Garde le sens, les noms propres et la mise en forme. Réponds uniquement avec la traduction.\n\n"+text.strip())
    body=json.dumps({"model":os.environ.get("ORION_MODEL_NAME","local-model"),
        "messages":[{"role":"system","content":"Tu es un traducteur français-anglais précis."},
                    {"role":"user","content":prompt}],
        "temperature":0.1,"max_tokens":1200,"stream":False}).encode()
    req=Request(endpoint,data=body,headers={"Content-Type":"application/json","Accept":"application/json"},method="POST")
    with urlopen(req,timeout=90) as response:
        data=json.loads(response.read(1_000_000).decode("utf-8"))
    choices=data.get("choices",[])
    answer=choices[0].get("message",{}).get("content","") if choices else ""
    if isinstance(answer,list):
        answer="".join(part.get("text","") for part in answer if isinstance(part,dict))
    if not isinstance(answer,str) or not answer.strip():
        raise RuntimeError("Le moteur local n'a pas fourni de traduction.")
    return answer.strip()
