from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from brain import repondre


class OrionHandler(BaseHTTPRequestHandler):

    def envoyer_entetes(self, statut, contenu):
        self.send_response(statut)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Access-Control-Allow-Origin", "http://127.0.0.1:8000")
        self.send_header("Access-Control-Allow-Methods", "POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Content-Length", str(len(contenu)))
        self.end_headers()

    def do_OPTIONS(self):
        self.envoyer_entetes(204, b"")

    def do_POST(self):
        if self.path != "/chat":
            self.send_error(404)
            return

        try:
            longueur = int(self.headers.get("Content-Length", 0))
            donnees = json.loads(self.rfile.read(longueur))
            message = donnees.get("message", "").strip()

            if not message:
                raise ValueError("Message vide")

            reponse = repondre(message)

            resultat = json.dumps(
                {"reply": reponse},
                ensure_ascii=False
            ).encode("utf-8")

            self.envoyer_entetes(200, resultat)
            self.wfile.write(resultat)

        except Exception as erreur:
            resultat = json.dumps(
                {"error": str(erreur)},
                ensure_ascii=False
            ).encode("utf-8")

            self.envoyer_entetes(500, resultat)
            self.wfile.write(resultat)

    def log_message(self, format, *args):
        print("[ORION SERVER]", format % args)


serveur = HTTPServer(("127.0.0.1", 8001), OrionHandler)

print("================================")
print("       ORION SERVER V0.8")
print("================================")
print("Serveur actif sur le port 8001")
print("En attente des messages...")

serveur.serve_forever()
