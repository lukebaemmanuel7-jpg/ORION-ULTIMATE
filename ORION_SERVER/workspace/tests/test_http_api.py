import http.client, json, threading, unittest
from http.server import ThreadingHTTPServer
from pathlib import Path
import sys
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from api.http import make_handler
from core.orchestrator import OrionServerCore

class FakeCapabilities:
    def calculate(self, text):
        return {"expression":"2+2","result":"4","verified":True} if text == "2+2" else None
    def knowledge_status(self): return {"available":True,"knowledge_files":0}
class FakeModel:
    available=False
    def generate(self, text): raise RuntimeError("not configured")

class ApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.token="test-token-that-is-long-enough-for-tests"
        cls.core=OrionServerCore(FakeCapabilities(),FakeModel())
        cls.server=ThreadingHTTPServer(("127.0.0.1",0),make_handler(cls.core,cls.token))
        cls.thread=threading.Thread(target=cls.server.serve_forever,daemon=True)
        cls.thread.start()
        cls.port=cls.server.server_address[1]
    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown(); cls.server.server_close(); cls.thread.join(1)
    def request(self, method, path, body=None, token=None):
        conn=http.client.HTTPConnection("127.0.0.1",self.port,timeout=2)
        headers={}
        data=None
        if body is not None:
            data=json.dumps(body)
            headers["Content-Type"]="application/json"
        if token: headers["Authorization"]="Bearer "+token
        conn.request(method,path,body=data,headers=headers)
        response=conn.getresponse(); raw=response.read(); status=response.status; conn.close()
        return status, json.loads(raw) if raw else {}
    def test_health_is_local_liveness(self):
        status,payload=self.request("GET","/health")
        self.assertEqual(status,200); self.assertEqual(payload["status"],"ok")
    def test_private_routes_require_token(self):
        status,_=self.request("GET","/v1/status")
        self.assertEqual(status,401)
    def test_authenticated_status(self):
        status,payload=self.request("GET","/v1/status",token=self.token)
        self.assertEqual(status,200); self.assertEqual(payload["authority"],"ORION_SERVER_CORE")
    def test_task_uses_core_and_deterministic_calculator(self):
        status,payload=self.request("POST","/v1/tasks",{"input":"2+2"},self.token)
        self.assertEqual(status,200); self.assertEqual(payload["result"]["result"],"4")
    def test_rejects_extra_request_fields(self):
        status,_=self.request("POST","/v1/tasks",{"input":"2+2","shell":"whoami"},self.token)
        self.assertEqual(status,400)

if __name__ == "__main__": unittest.main()
