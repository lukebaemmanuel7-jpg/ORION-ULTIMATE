"""Connecteur Ollama local, limite au téléphone/ordinateur courant."""
import ipaddress
import json
import os
import re
import urllib.error
import urllib.parse
import urllib.request


def _configuration_url():
    valeur = os.environ.get(
        "ORION_OLLAMA_URL", "http://127.0.0.1:11434/api/chat"
    ).strip()
    try:
        parsed = urllib.parse.urlsplit(valeur)
        hote = (parsed.hostname or "").lower()
        adresse_locale = hote == "localhost"
        if hote:
            try:
                adresse_locale = adresse_locale or ipaddress.ip_address(hote).is_loopback
            except ValueError:
                pass
        if (
            parsed.scheme != "http"
            or not adresse_locale
            or parsed.username is not None
            or parsed.password is not None
            or parsed.port != 11434
            or parsed.path != "/api/chat"
            or parsed.query
            or parsed.fragment
        ):
            raise ValueError
        return valeur.rstrip("/")
    except (ValueError, TypeError):
        # Une configuration invalide ne doit jamais provoquer de requête distante.
        return "http://127.0.0.1:11434/api/chat"


OLLAMA_URL = _configuration_url()
OLLAMA_MODEL = os.environ.get("ORION_OLLAMA_MODEL", "qwen2.5:3b").strip()
try:
    TIMEOUT = min(45.0, max(2.0, float(os.environ.get("ORION_OLLAMA_TIMEOUT", "20"))))
except (TypeError, ValueError):
    TIMEOUT = 20.0
MAX_RESPONSE_BYTES = 1_000_000
SYSTEM_PROMPT = (
    "Tu es ORION, assistant personnel numérique francophone, fiable, clair et prudent. "
    "Tu n'affirmes jamais être conscient. Tu distingues les faits, hypothèses et incertitudes. "
    "Tu ne prétends jamais avoir exécuté une action sur un appareil si aucun outil ne l'a fait. "
    "Tu demandes une confirmation avant toute action externe ou irréversible. "
    "Tu protèges les données privées et ne demandes jamais de mots de passe ou secrets. "
    "Réponds dans la langue de l'utilisateur, avec des étapes concrètes."
)


def _modele_valide():
    return bool(OLLAMA_MODEL and re.fullmatch(r"[A-Za-z0-9_.:/-]{1,100}", OLLAMA_MODEL))


def _lire_json_limite(response):
    donnees = response.read(MAX_RESPONSE_BYTES + 1)
    if len(donnees) > MAX_RESPONSE_BYTES:
        raise RuntimeError("Réponse du moteur local trop volumineuse.")
    return json.loads(donnees.decode("utf-8"))


def disponible():
    """Indique si le modèle configuré est déjà présent dans Ollama local."""
    if not _modele_valide():
        return False
    url = OLLAMA_URL.rsplit("/api/", 1)[0] + "/api/tags"
    try:
        with urllib.request.urlopen(url, timeout=2) as response:
            if response.status != 200:
                return False
            donnees = _lire_json_limite(response)
        modeles = [str(item.get("name", "")) for item in donnees.get("models", [])]
        return OLLAMA_MODEL in modeles or any(
            nom.split(":", 1)[0] == OLLAMA_MODEL.split(":", 1)[0]
            for nom in modeles
        )
    except (OSError, urllib.error.URLError, json.JSONDecodeError, AttributeError, RuntimeError):
        return False


def _historique_limite(historique):
    messages = []
    for item in (historique or [])[-6:]:
        if not isinstance(item, dict):
            continue
        question = str(item.get("question", ""))[:1500].strip()
        reponse = str(item.get("reponse", ""))[:2500].strip()
        if question:
            messages.append({"role": "user", "content": question})
        if reponse:
            messages.append({"role": "assistant", "content": reponse})
    return messages


def repondre(message, historique=None):
    """Génère une réponse sans transmettre les données à un service distant."""
    if not _modele_valide():
        raise RuntimeError("Nom du modèle local invalide.")
    message = str(message or "").strip()
    if not message:
        raise RuntimeError("Le message est vide.")
    messages = [{"role": "system", "content": SYSTEM_PROMPT}]
    messages.extend(_historique_limite(historique))
    messages.append({"role": "user", "content": message[:5000]})
    payload = json.dumps({
        "model": OLLAMA_MODEL,
        "messages": messages,
        "stream": False,
        "options": {"temperature": 0.4, "num_ctx": 2048}
    }).encode("utf-8")
    request = urllib.request.Request(
        OLLAMA_URL, data=payload,
        headers={"Content-Type": "application/json"}, method="POST"
    )
    try:
        with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
            if response.status != 200:
                raise RuntimeError("Le moteur local a renvoyé un statut inattendu.")
            data = _lire_json_limite(response)
        contenu = data.get("message", {}).get("content", "").strip()
        if not contenu:
            raise RuntimeError("Le modèle local a renvoyé une réponse vide.")
        return contenu[:12000]
    except (OSError, urllib.error.URLError, json.JSONDecodeError, KeyError) as exc:
        raise RuntimeError("Moteur IA local indisponible : " + str(exc)[:300]) from exc
