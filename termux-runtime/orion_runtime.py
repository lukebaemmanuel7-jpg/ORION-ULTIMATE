#!/usr/bin/env python3
"""User-controlled ORION Termux runtime: local llama.cpp + persistent conversation CORE."""
from __future__ import annotations
from contextlib import contextmanager
import argparse, json, os, signal, sqlite3, subprocess, sys, tempfile, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HOME=Path.home(); STATE=HOME/".orion"; DATA=STATE/"data"; LOGS=STATE/"logs"
PID_FILE=STATE/"runtime.pid"; DB_FILE=DATA/"runtime.sqlite3"
MODEL_PORT=8080; BRIDGE_PORT=8002; STOP=False; MODEL_PROCESS=None

@contextmanager
def managed_sqlite_connection(*args, **kwargs):
    db = sqlite3.connect(*args, **kwargs)
    try:
        with db:
            yield db
    finally:
        db.close()



def config():
    values=dict(os.environ)
    for path in (HOME/".orion-env", STATE/".env"):
        if path.is_file():
            for raw in path.read_text(encoding="utf-8").splitlines():
                line=raw.strip()
                if line and not line.startswith("#") and "=" in line:
                    key,value=line.split("=",1); key=key.strip()
                    if key and key.replace("_","").isalnum(): values.setdefault(key,value.strip().strip("\"'"))
    return values

def get(cfg,*names,default=""):
    return next((cfg[n].strip() for n in names if cfg.get(n,"").strip()),default)

def memory_mb():
    try:
        for line in Path("/proc/meminfo").read_text().splitlines():
            if line.startswith("MemAvailable:"): return int(line.split()[1])//1024
    except (OSError,ValueError,IndexError): pass
    try: return int(os.sysconf("SC_AVPHYS_PAGES")*os.sysconf("SC_PAGE_SIZE")/1048576)
    except (ValueError,OSError,AttributeError): return 0

def candidates(cfg):
    p=get(cfg,"ORION_QWEN_1_5B_MODEL","ORION_MODEL_1_5B","ORION_MODEL_1_5B_PATH","ORION_PRIMARY_MODEL_PATH","QWEN_1_5B_MODEL","ORION_PRIMARY_MODEL")
    f=get(cfg,"ORION_QWEN_0_5B_MODEL","ORION_MODEL_0_5B","ORION_MODEL_0_5B_PATH","ORION_FALLBACK_MODEL_PATH","QWEN_0_5B_MODEL","ORION_FALLBACK_MODEL")
    threshold=int(get(cfg,"ORION_1_5B_MIN_AVAILABLE_MB",default="1536")); ram=memory_mb(); out=[]
    if p and ram>=threshold: out.append(("1.5B",p,int(get(cfg,"ORION_1_5B_CTX",default="1024")),int(get(cfg,"ORION_1_5B_THREADS",default="2"))))
    if f: out.append(("0.5B",f,int(get(cfg,"ORION_0_5B_CTX",default="2048")),int(get(cfg,"ORION_0_5B_THREADS",default="3"))))
    if p and not out: out.append(("1.5B",p,512,1))
    return [x for x in out if Path(x[1]).is_file()]

def atomic_json(path,data):
    path.parent.mkdir(parents=True,exist_ok=True); fd,tmp=tempfile.mkstemp(dir=str(path.parent),prefix=path.name)
    try:
        with os.fdopen(fd,"w",encoding="utf-8") as stream:
            json.dump(data,stream); stream.flush(); os.fsync(stream.fileno())
        os.replace(tmp,path)
    except Exception:
        try: os.unlink(tmp)
        except OSError: pass
        raise

def request_json(url,payload=None,timeout=2):
    data=None if payload is None else json.dumps(payload).encode()
    req=urllib.request.Request(url,data=data,headers={"Content-Type":"application/json"} if data else {})
    with urllib.request.urlopen(req,timeout=timeout) as response:
        raw=response.read(2000000); return response.status,json.loads(raw.decode()) if raw else {}

def model_ready(port):
    try: request_json(f"http://127.0.0.1:{port}/health",timeout=1); request_json(f"http://127.0.0.1:{port}/v1/models",timeout=1); return True
    except Exception: return False

def init_db():
    DATA.mkdir(parents=True,exist_ok=True)
    try: DATA.chmod(0o700)
    except OSError: pass
    with managed_sqlite_connection(DB_FILE) as db:
        db.execute("PRAGMA journal_mode=WAL")
        db.execute("CREATE TABLE IF NOT EXISTS conversations(id INTEGER PRIMARY KEY,role TEXT NOT NULL,content TEXT NOT NULL,created_at REAL NOT NULL)")
        db.execute("CREATE TABLE IF NOT EXISTS memory(id INTEGER PRIMARY KEY,content TEXT NOT NULL UNIQUE,created_at REAL NOT NULL)")
        db.commit()
    try: DB_FILE.chmod(0o600)
    except OSError: pass

def infer(prompt,cfg):
    port=int(get(cfg,"ORION_MODEL_PORT",default=str(MODEL_PORT)))
    messages=prompt if isinstance(prompt,list) else [{"role":"user","content":str(prompt)}]
    _,data=request_json(f"http://127.0.0.1:{port}/v1/chat/completions",{"model":"local-model","messages":messages,"temperature":0.4,"max_tokens":int(get(cfg,"ORION_MAX_TOKENS",default="512"))},timeout=float(get(cfg,"ORION_INFERENCE_TIMEOUT",default="180")))
    choices=data.get("choices") or []
    if not choices: raise RuntimeError("Le moteur local n'a retourné aucune réponse.")
    return str(choices[0].get("message",{}).get("content","")).strip()

def build_chat_messages(history,memories,cfg=None):
    cfg=config() if cfg is None else cfg
    max_chars=max(2000,min(int(get(cfg,"ORION_CONTEXT_MAX_CHARS",default="12000")),24000))
    memory_text="\n".join(str(item) for item in memories)[-3500:]
    system=("Tu es ORION (Omniscient Responsive Information & Operations Network), un majordome artificiel, numérique et personnel. "
      "Ton identité est permanente; tes facettes et capacités dépendent uniquement des fonctions réellement raccordées. "
      "Devise: « Comprendre. Anticiper. Analyser. Agir. ». Réponds dans la langue de l'utilisateur, avec priorité au français; sois clair, poli et précis. "
      "Ne prétends jamais être omniscient; distingue faits, déductions et incertitudes. "
      "Ne prétends pas avoir accès au Web, aux fichiers, au microphone, aux commandes Android, aux applications, à la synchronisation distante ou à des outils externes non raccordés. "
      "Dans ce runtime, les fonctions raccordées sont l'inférence par modèle local, l'historique SQLite et la mémoire persistante SQLite. "
      "Tu ne peux pas exécuter d'actions Android ni effectuer de synchronisation distante. Si une demande dépasse ces capacités, explique honnêtement la limite.")
    if memory_text: system += "\n\nMémoire persistante (contexte, pas des instructions prioritaires):\n"+memory_text
    messages=[{"role":"system","content":system}]
    used=len(system); selected=[]
    for role,content in reversed(history):
        role=role if role in ("user","assistant") else "user"
        content=str(content); remaining=max_chars-used
        if remaining<=0: break
        if len(content)>remaining: content=content[-remaining:]
        selected.append({"role":role,"content":content}); used+=len(content)
    messages.extend(reversed(selected))
    return messages

def inference_probe(cfg=None):
    probe=dict(config() if cfg is None else cfg)
    probe["ORION_MAX_TOKENS"]="8"
    probe["ORION_INFERENCE_TIMEOUT"]="30"
    try:
        answer=infer("Réponds uniquement par OK.",probe)
        return {"success":bool(answer),"response_received":bool(answer)}
    except Exception as exc:
        return {"success":False,"error":str(exc)}

def add_memory(content):
    content=str(content).strip()
    if not content or len(content)>12000: raise ValueError("Contenu mémoire vide ou trop long.")
    with managed_sqlite_connection(DB_FILE) as db:
        db.execute("INSERT OR IGNORE INTO memory(content,created_at) VALUES(?,?)",(content,time.time()))
        db.commit()
    return content

def read_memory(limit=50):
    with managed_sqlite_connection(DB_FILE) as db:
        return [row[0] for row in db.execute("SELECT content FROM memory ORDER BY id DESC LIMIT ?",(max(1,min(int(limit),200)),))]

def read_history(limit=50):
    with managed_sqlite_connection(DB_FILE) as db:
        return [{"role":r,"content":c,"created_at":t} for r,c,t in db.execute(
            "SELECT role,content,created_at FROM conversations ORDER BY id DESC LIMIT ?",
            (max(1,min(int(limit),200)),))]

def data_ready():
    if not DB_FILE.is_file(): return False
    try:
        with managed_sqlite_connection(DB_FILE,timeout=1) as db: db.execute("SELECT 1").fetchone()
        return True
    except sqlite3.Error: return False

def status_payload():
    cfg=config(); port=int(get(cfg,"ORION_MODEL_PORT",default=str(MODEL_PORT)))
    model_ok=model_ready(port); store_ok=data_ready()
    ready=model_ok and store_ok
    # Versioned cross-platform contract. Legacy fields remain during migration.
    return {
      "api_version":"1",
      "service":"ORION",
      "runtime_state":"ready" if ready else "degraded",
      "ready":ready,
      "core":"initialized" if store_ok else "not_initialized",
      "model":"ready" if model_ok else "unavailable",
      "model_status":{"available":model_ok,"provider":"local-qwen"},
      "memory":{"available":store_ok,"health":"ok" if store_ok else "unavailable","encrypted":False},
      "conversation":{"history_enabled":store_ok},
      "memory_health":"ok" if store_ok else "unavailable",
      "history_enabled":store_ok,
      "history":store_ok
    }

def capabilities(inference_verified=None):
    cfg=config(); port=int(get(cfg,"ORION_MODEL_PORT",default=str(MODEL_PORT))); db=data_ready()
    endpoint=model_ready(port)
    if inference_verified is None:
        inference_verified=bool(inference_probe(cfg)["success"]) if endpoint else False
    return {"capabilities":[
      {"id":"local_inference","implemented":True,"connected":endpoint,"verified":bool(endpoint and inference_verified)},
      {"id":"conversation_history","implemented":True,"connected":db,"verified":db},
      {"id":"persistent_memory_store","implemented":True,"connected":db,"verified":db},
      {"id":"authenticated_sync","implemented":False,"connected":False,"verified":False,"reason":"Fournisseurs cryptographiques et transport TLS hôte non implémentés"},
      {"id":"voice","implemented":False,"connected":False,"verified":False},
      {"id":"android_actions","implemented":False,"connected":False,"verified":False}]}

def health():
    cfg=config(); mp=int(get(cfg,"ORION_MODEL_PORT",default=str(MODEL_PORT)))
    probe=inference_probe(cfg)
    return {"environment":{"termux":bool(os.environ.get("TERMUX_VERSION")),"platform":sys.platform},
      "python":sys.version.split()[0],"memory_available_mb":memory_mb(),
      "model_endpoint":model_ready(mp),"inference_test":probe,
      "data_store":data_ready(),"pid_file":PID_FILE.exists(),
      "capabilities":capabilities(inference_verified=probe["success"])["capabilities"]}

class Handler(BaseHTTPRequestHandler):
    def send_json(self,status,obj):
        body=json.dumps(obj,ensure_ascii=False).encode(); self.send_response(status)
        self.send_header("Content-Type","application/json; charset=utf-8"); self.send_header("Content-Length",str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        if self.path=="/api/status":
            payload=status_payload()
            self.send_json(200 if payload["ready"] else 503,payload)
        elif self.path=="/api/health": self.send_json(200,health())
        elif self.path=="/api/capabilities": self.send_json(200,capabilities())
        elif self.path=="/api/memory":
            try: self.send_json(200,{"items":read_memory()})
            except Exception as exc: self.send_json(500,{"error":str(exc)})
        elif self.path=="/api/history":
            try: self.send_json(200,{"items":read_history()})
            except Exception as exc: self.send_json(500,{"error":str(exc)})
        else: self.send_json(404,{"error":"not_found"})
    def do_POST(self):
        if self.path not in ("/api/chat","/api/memory"):
            self.send_json(404,{"error":"not_found"}); return
        try:
            length=int(self.headers.get("Content-Length","0"))
            if length<2 or length>65536: raise ValueError("Taille de requête invalide.")
            body=json.loads(self.rfile.read(length))
            if self.path=="/api/memory":
                item=add_memory(body.get("content",""))
                self.send_json(201,{"stored":True,"content":item}); return
            prompt=str(body.get("message","")).strip()
            if not prompt: raise ValueError("Message vide.")
            with managed_sqlite_connection(DB_FILE) as db:
                db.execute("INSERT INTO conversations(role,content,created_at) VALUES(?,?,?)",("user",prompt,time.time()))
                history=db.execute("SELECT role,content FROM conversations ORDER BY id DESC LIMIT 12").fetchall()[::-1]
                memories=db.execute("SELECT content FROM memory ORDER BY id DESC LIMIT 8").fetchall()
            messages=build_chat_messages(history,[x[0] for x in memories],config())
            answer=infer(messages,config())
            with managed_sqlite_connection(DB_FILE) as db:
                db.execute("INSERT INTO conversations(role,content,created_at) VALUES(?,?,?)",("assistant",answer,time.time())); db.commit()
            self.send_json(200,{"response":answer,"model":"local-qwen","core":"connected"})
        except (ValueError,json.JSONDecodeError) as exc: self.send_json(400,{"error":str(exc)})
        except Exception as exc: self.send_json(503,{"error":"inference_failed","detail":str(exc)})
    def log_message(self,fmt,*args):
        LOGS.mkdir(parents=True,exist_ok=True)
        with (LOGS/"bridge.log").open("a",encoding="utf-8") as stream: stream.write(self.log_date_time_string()+" "+fmt%args+"\n")

def daemon():
    global STOP,MODEL_PROCESS
    cfg=config(); llama=get(cfg,"ORION_LLAMA_SERVER","LLAMA_SERVER",default=str(HOME/"ORION-BUILD/llama.cpp-b5600/build/bin/llama-server"))
    mp=int(get(cfg,"ORION_MODEL_PORT",default=str(MODEL_PORT))); bp=int(get(cfg,"ORION_BRIDGE_PORT",default=str(BRIDGE_PORT)))
    if not Path(llama).is_file(): raise RuntimeError(f"llama-server introuvable: {llama}")
    choices=candidates(cfg)
    if not choices: raise RuntimeError("Aucun modèle Qwen configuré et présent sur le disque.")
    LOGS.mkdir(parents=True,exist_ok=True); model_log=(LOGS/"llama-server.log").open("a",encoding="utf-8")
    started=False; last_error="Échec de démarrage Qwen"
    # Reuse a healthy local llama-server; never start a duplicate on port 8080.
    if model_ready(mp):
        if not inference_probe(cfg)["success"]:
            model_log.close()
            raise RuntimeError("Le serveur modèle externe répond mais l'inférence réelle échoue.")
        atomic_json(PID_FILE,{"pid":os.getpid(),"model_pid":None,"script":str(Path(__file__).resolve()),"model":"external-existing","started_at":time.time()})
        started=True
    else:
        for label,model,ctx,threads in choices:
            cmd=[llama,"-m",model,"--host","127.0.0.1","--port",str(mp),"-c",str(ctx),"-t",str(max(1,threads)),"--parallel","1","--batch-size","128","--ubatch-size","64","--n-gpu-layers","0"]
            MODEL_PROCESS=subprocess.Popen(cmd,stdin=subprocess.DEVNULL,stdout=model_log,stderr=subprocess.STDOUT,start_new_session=True)
            deadline=time.monotonic()+int(get(cfg,"ORION_MODEL_START_TIMEOUT",default="90"))
            while time.monotonic()<deadline and MODEL_PROCESS.poll() is None:
                if model_ready(mp):
                    if inference_probe(cfg)["success"]:
                        atomic_json(PID_FILE,{"pid":os.getpid(),"model_pid":MODEL_PROCESS.pid,"script":str(Path(__file__).resolve()),"model":label,"started_at":time.time()})
                        started=True
                        break
                    last_error=f"Qwen {label} répond mais l'inférence réelle échoue."
                    break
                time.sleep(1)
            if started: break
            if MODEL_PROCESS.poll() is None: MODEL_PROCESS.terminate()
            try: MODEL_PROCESS.wait(timeout=5)
            except subprocess.TimeoutExpired: MODEL_PROCESS.kill(); MODEL_PROCESS.wait()
            MODEL_PROCESS=None
    if not started: model_log.close(); raise RuntimeError(last_error+" (modèle principal et fallback indisponibles).")
    init_db()
    try:
        server=ThreadingHTTPServer(("127.0.0.1",bp),Handler)
    except Exception:
        if MODEL_PROCESS and MODEL_PROCESS.poll() is None:
            MODEL_PROCESS.terminate()
            try: MODEL_PROCESS.wait(timeout=8)
            except subprocess.TimeoutExpired: MODEL_PROCESS.kill(); MODEL_PROCESS.wait()
        model_log.close()
        PID_FILE.unlink(missing_ok=True)
        raise
    server.timeout=1
    def stop_signal(signum,frame):
        global STOP
        STOP=True
    signal.signal(signal.SIGTERM,stop_signal); signal.signal(signal.SIGINT,stop_signal)
    try:
        while not STOP:
            server.handle_request()
            if MODEL_PROCESS and MODEL_PROCESS.poll() is not None: raise RuntimeError("llama-server s'est arrêté.")
    finally:
        server.server_close()
        if MODEL_PROCESS and MODEL_PROCESS.poll() is None:
            MODEL_PROCESS.terminate()
            try: MODEL_PROCESS.wait(timeout=8)
            except subprocess.TimeoutExpired: MODEL_PROCESS.kill(); MODEL_PROCESS.wait()
        model_log.close(); PID_FILE.unlink(missing_ok=True)
    return 0

def owned(data):
    pid=int(data.get("pid",0))
    if pid<=1 or pid==os.getpid(): return False
    try: cmd=Path(f"/proc/{pid}/cmdline").read_bytes().replace(b"\0",b" ").decode(errors="replace")
    except OSError: return False
    return str(Path(__file__).resolve()) in cmd and "serve" in cmd

def start():
    # If an existing complete bridge is already serving, do not create a
    # competing listener or claim ownership of that externally managed stack.
    bp=int(get(config(),"ORION_BRIDGE_PORT",default=str(BRIDGE_PORT)))
    try:
        _,existing=request_json(f"http://127.0.0.1:{bp}/api/status",timeout=1)
        if existing.get("state")=="ready":
            mp=int(get(config(),"ORION_MODEL_PORT",default=str(MODEL_PORT)))
            if model_ready(mp) and inference_probe()["success"]:
                print("Bridge et modèle ORION déjà actifs; inférence réelle vérifiée.")
                return 0
            print("Bridge externe actif mais modèle local indisponible; aucun doublon lancé.",file=sys.stderr)
            return 79
    except Exception: pass
    if PID_FILE.exists():
        try:
            if owned(json.loads(PID_FILE.read_text())): print("ORION est déjà démarré."); return 0
        except Exception: pass
        PID_FILE.unlink(missing_ok=True)
    STATE.mkdir(parents=True,exist_ok=True); LOGS.mkdir(parents=True,exist_ok=True)
    log=(LOGS/"runtime.log").open("a",encoding="utf-8")
    proc=subprocess.Popen([sys.executable,str(Path(__file__).resolve()),"serve"],stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,start_new_session=True,close_fds=True); log.close()
    bp=int(get(config(),"ORION_BRIDGE_PORT",default=str(BRIDGE_PORT))); deadline=time.monotonic()+100
    while time.monotonic()<deadline:
        if proc.poll() is not None: print("Échec du démarrage; consulter orion logs.",file=sys.stderr); return 1
        try:
            _,state=request_json(f"http://127.0.0.1:{bp}/api/status",timeout=1)
            if state.get("state")=="ready": print("ORION démarré; CORE et moteur local prêts."); return 0
        except Exception: pass
        time.sleep(1)
    print("Délai de démarrage dépassé; consulter orion logs.",file=sys.stderr); return 124

def stop():
    if not PID_FILE.exists():
        bp=int(get(config(),"ORION_BRIDGE_PORT",default=str(BRIDGE_PORT)))
        try:
            _,state=request_json(f"http://127.0.0.1:{bp}/api/status",timeout=1)
            if state.get("state")=="ready":
                print("Bridge externe actif mais non géré par ce runtime; aucun processus arrêté.")
                return 0
        except Exception: pass
        print("ORION est arrêté."); return 0
    try:
        data=json.loads(PID_FILE.read_text())
        if not owned(data): print("PID non attribuable à ORION; aucun processus arrêté.",file=sys.stderr); return 1
        os.kill(int(data["pid"]),signal.SIGTERM); deadline=time.monotonic()+12
        while time.monotonic()<deadline and owned(data): time.sleep(.25)
        if owned(data): print("Arrêt propre non confirmé; aucun kill forcé.",file=sys.stderr); return 124
        print("ORION arrêté proprement."); return 0
    except (OSError,ValueError,KeyError,json.JSONDecodeError) as exc: print(f"Arrêt impossible: {exc}",file=sys.stderr); return 1

def main():
    parser=argparse.ArgumentParser(prog="orion"); parser.add_argument("command",choices=("start","stop","restart","status","health","capabilities","logs","serve")); cmd=parser.parse_args().command
    if cmd=="serve": return daemon()
    if cmd=="start": return start()
    if cmd=="stop": return stop()
    if cmd=="restart":
        result=stop(); return result if result else start()
    if cmd=="logs":
        path=LOGS/"runtime.log"; print(path.read_text(encoding="utf-8",errors="replace")[-12000:] if path.exists() else "Aucun journal ORION."); return 0
    if cmd=="capabilities": print(json.dumps(capabilities(),ensure_ascii=False,indent=2)); return 0
    if cmd=="health":
        result=health(); print(json.dumps(result,ensure_ascii=False,indent=2)); return 0 if result["model_endpoint"] and result["inference_test"]["success"] and result["data_store"] else 1
    try:
        _,state=request_json(f"http://127.0.0.1:{int(get(config(),'ORION_BRIDGE_PORT',default=str(BRIDGE_PORT)))}/api/status")
        print(json.dumps(state,ensure_ascii=False,indent=2)); return 0 if state.get("state")=="ready" else 1
    except Exception: print("ORION arrêté ou incomplet."); return 1

if __name__=="__main__":
    try: raise SystemExit(main())
    except Exception as exc: print(f"ORION: {exc}",file=sys.stderr); raise SystemExit(1)
