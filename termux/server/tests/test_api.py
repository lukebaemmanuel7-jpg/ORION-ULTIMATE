import http.client
import json
import os
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch

import api
from modules.security_gateway import gateway


class FakeLlmHandler(BaseHTTPRequestHandler):
    last_payload = {}

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        FakeLlmHandler.last_payload = json.loads(self.rfile.read(length).decode("utf-8"))
        body = json.dumps({
            "choices": [{"message": {"content": "Réponse locale de test."}}]
        }).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_args):
        pass


class ApiContractTests(unittest.TestCase):
    def test_login_chat_and_logout_contract(self):
        with tempfile.TemporaryDirectory(dir=Path.home()) as temp:
            root = Path(temp)
            with patch.object(gateway, "DB_PATH", root / "users.sqlite3"), \
                 patch.object(gateway, "DATA_DIR", root / "security"), \
                 patch.dict(os.environ, {
                     "ORION_ADMIN_USER": "orion-test",
                     "ORION_ADMIN_PASSWORD": "correct-horse-battery-staple",
                 }):
                gateway.ensure_bootstrap_user()

                upstream = ThreadingHTTPServer(("127.0.0.1", 0), FakeLlmHandler)
                upstream_thread = threading.Thread(target=upstream.serve_forever, daemon=True)
                upstream_thread.start()
                api_server = api.LocalThreadingHTTPServer(("127.0.0.1", 0), api.OrionHandler)
                api_thread = threading.Thread(target=api_server.serve_forever, daemon=True)
                api_thread.start()
                try:
                    with patch.object(api, "UPSTREAM",
                                      f"http://127.0.0.1:{upstream.server_port}/v1/chat/completions"), \
                         patch.object(api, "search_memories", return_value=[{
                             "score": 12, "title": "Souvenir test",
                             "content": "mémoire locale de test",
                         }]), \
                         patch.object(api, "search_documents", return_value=[{
                             "score": 16, "nom": "cours.txt", "numero": 1,
                             "contenu": "document local de test",
                         }]), \
                         patch.object(api, "save_memory", return_value={
                             "status": "success", "id": 42, "updated": False,
                         }), \
                         patch.object(api, "planifier", return_value={
                             "status": "success", "plan": {"id": "task-test", "status": "planned"},
                         }), \
                         patch.object(api, "list_tasks", return_value=[
                             {"id": "task-test", "status": "planned"},
                         ]), \
                         patch.object(api, "confirm_task", return_value={
                             "status": "success", "message": "Autorisation enregistrée sans exécution.",
                         }), \
                         patch.object(api, "import_document", return_value={
                             "succes": True, "document_id": 77, "message": "Document importé.",
                         }), \
                         patch.object(api, "list_documents", return_value=[
                             {"id": 77, "nom": "sample.txt", "format": ".txt", "taille": 20,
                              "date_importation": "2026-11-28", "statut": "TRAITE",
                              "nombre_passages": 1, "domaine": "general", "chemin": "/private/path",
                              "empreinte": "private-hash"},
                         ]), \
                         patch.object(api, "delete_document", return_value=True):
                        connection = http.client.HTTPConnection("127.0.0.1", api_server.server_port, timeout=5)

                        login_body = json.dumps({
                            "username": "orion-test",
                            "password": "correct-horse-battery-staple",
                        })
                        connection.request("POST", "/auth/login", login_body,
                                           {"Content-Type": "application/json"})
                        response = connection.getresponse()
                        login = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        token = login["access_token"]

                        chat_body = json.dumps({"message": "Bonjour ORION"})
                        connection.request("POST", "/chat", chat_body, {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        answer = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(answer["reply"], "Réponse locale de test.")
                        self.assertEqual(len(FakeLlmHandler.last_payload["messages"]), 2)
                        system_context = FakeLlmHandler.last_payload["messages"][0]["content"]
                        self.assertIn("mémoire locale de test", system_context)
                        self.assertIn("document local de test", system_context)
                        self.assertIn("NON FIABLES", system_context)
                        self.assertIn('"[MÉMOIRE ORION — Souvenir test]', system_context)

                        connection.request("POST", "/memory/save", json.dumps({
                            "content": "Retenir cette information de test.",
                            "title": "Test mémoire",
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        saved = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(saved["id"], 42)

                        connection.request("POST", "/memory/search", json.dumps({
                            "query": "test", "limit": 3,
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        searched = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(searched["results"][0]["title"], "Souvenir test")

                        source_file = root / "sample.txt"
                        source_file.write_text("Document de test ORION", encoding="utf-8")
                        connection.request("POST", "/documents/import", json.dumps({
                            "path": str(source_file),
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        imported = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(imported["document_id"], 77)

                        connection.request("POST", "/documents/search", json.dumps({
                            "query": "document local",
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        doc_search = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(doc_search["results"][0]["nom"], "cours.txt")
                        self.assertNotIn("chemin", doc_search["results"][0])

                        connection.request("POST", "/documents/list", "{}", {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        doc_list = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertNotIn("chemin", doc_list["documents"][0])

                        connection.request("POST", "/documents/delete", json.dumps({
                            "id": 77,
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        deleted = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertIn("source original est conservé", deleted["message"])

                        connection.request("POST", "/tasks/plan", json.dumps({
                            "request": "Préparer un rapport",
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        planned = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(planned["plan"]["id"], "task-test")

                        connection.request("POST", "/tasks/list", "{}", {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        task_list = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertEqual(task_list["tasks"][0]["id"], "task-test")

                        connection.request("POST", "/tasks/confirm", json.dumps({
                            "task_id": "task-test", "confirmed": True,
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        confirmed = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertIn("sans exécution", confirmed["message"])

                        connection.request("POST", "/chat", json.dumps({"message": "Et ensuite ?"}), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        response.read()
                        self.assertEqual(response.status, 200)
                        self.assertEqual(len(FakeLlmHandler.last_payload["messages"]), 4)

                        # Une deuxième session du même compte ne doit pas
                        # recevoir l'historique de la première session.
                        connection.request("POST", "/auth/login", login_body, {
                            "Content-Type": "application/json",
                        })
                        response = connection.getresponse()
                        second_login = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        second_token = second_login["access_token"]
                        connection.request("POST", "/chat", chat_body, {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + second_token,
                        })
                        response = connection.getresponse()
                        response.read()
                        self.assertEqual(response.status, 200)
                        self.assertEqual(len(FakeLlmHandler.last_payload["messages"]), 2)

                        connection.request("POST", "/auth/logout", "{}", {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        response.read()
                        self.assertEqual(response.status, 200)

                        connection.request("POST", "/chat", chat_body, {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + token,
                        })
                        response = connection.getresponse()
                        response.read()
                        self.assertEqual(response.status, 401)

                        # La déconnexion de la première session ne révoque
                        # pas la seconde session du même compte.
                        connection.request("POST", "/chat", chat_body, {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + second_token,
                        })
                        response = connection.getresponse()
                        response.read()
                        self.assertEqual(response.status, 200)
                        self.assertEqual(len(FakeLlmHandler.last_payload["messages"]), 4)

                        connection.request("POST", "/chat", json.dumps({
                            "message": "ORION, souviens-toi que le serveur local utilise Termux.",
                        }), {
                            "Content-Type": "application/json",
                            "Authorization": "Bearer " + second_token,
                        })
                        response = connection.getresponse()
                        remembered = json.loads(response.read().decode("utf-8"))
                        self.assertEqual(response.status, 200)
                        self.assertTrue(remembered["memory_saved"])
                        self.assertEqual(remembered["memory_id"], 42)
                        self.assertIn("Information enregistrée", remembered["reply"])
                        connection.close()
                finally:
                    api_server.shutdown()
                    api_server.server_close()
                    upstream.shutdown()
                    upstream.server_close()
                    api_thread.join(timeout=2)
                    upstream_thread.join(timeout=2)


if __name__ == "__main__":
    unittest.main()
