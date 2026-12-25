const $ = id => document.getElementById(id);
let bearer = sessionStorage.getItem("orion.server.token") || "";
let connected = false;

function setMessage(value, kind = "") {
  $("message").textContent = value;
  $("message").className = "message " + kind;
}
function addBubble(value, kind) {
  const node = document.createElement("div");
  node.className = "bubble " + kind;
  node.textContent = value;
  $("messages").append(node);
  $("messages").scrollTop = $("messages").scrollHeight;
}
async function api(path, options = {}) {
  const headers = new Headers(options.headers || {});
  headers.set("Authorization", "Bearer " + bearer);
  headers.set("Accept", "application/json");
  if (options.body) headers.set("Content-Type", "application/json");
  const response = await fetch(path, { ...options, headers, cache: "no-store" });
  const raw = await response.text();
  let payload;
  try { payload = JSON.parse(raw); } catch { throw new Error("Réponse serveur non JSON."); }
  if (!response.ok) throw new Error(payload.error || ("HTTP " + response.status));
  return payload;
}
function renderCapabilities(items) {
  const root = $("capabilities");
  root.replaceChildren();
  for (const item of items || []) {
    const card = document.createElement("div");
    card.className = "capability";
    const title = document.createElement("strong");
    title.textContent = item.id || "capacité inconnue";
    const state = document.createElement("span");
    state.textContent = (item.status || "unknown") +
      (item.reason ? " · " + item.reason : "");
    card.append(title, state);
    root.append(card);
  }
  if (!root.children.length) root.textContent = "Aucune capacité annoncée.";
}
async function refreshStatus() {
  const [status, resources, capabilities] = await Promise.all([
    api("/v1/status"), api("/v1/resources"), api("/v1/capabilities")
  ]);
  const scheduler = status.scheduler || {};
  $("core-status").textContent = status.authority || "CORE indisponible";
  const r = resources.resources || {};
  $("resource-status").textContent =
    (r.execution_profile || "unknown") + " · RAM libre " +
    (r.memory_available_mib == null ? "inconnue" : r.memory_available_mib + " Mio") +
    " · CPU " + (r.cpu_count ?? "?") + " · stockage " +
    (r.disk_free_mib == null ? "inconnu" : r.disk_free_mib + " Mio");
  const model = status.model || {};
  $("model-status").textContent = model.active_model ||
    (model.healthy ? "en ligne" :
      (model.status === "unavailable" ? "configuré mais indisponible" :
        (model.configured ? "configuré, démarrage à la demande" : "non configuré")));
  renderCapabilities(capabilities.capabilities);
  const active = scheduler.active || 0;
  $("core-status").textContent += " · tâches actives " + active +
    " · attente " + (scheduler.waiting || 0);
}
async function connect() {
  bearer = $("token").value.trim() || bearer;
  if (!bearer) return setMessage("Jeton requis.", "error");
  try {
    const handshake = await api("/v1/handshake", {
      headers: { "X-ORION-Client": "web" }
    });
    if (handshake.protocol !== "orion.server.v1" ||
        !(handshake.supported_clients || []).includes("web")) {
      throw new Error("Contrat serveur incompatible.");
    }
    sessionStorage.setItem("orion.server.token", bearer);
    connected = true;
    $("connection").textContent = "CONNECTÉ · " + handshake.version;
    $("connection").classList.add("online");
    $("send").disabled = false;
    $("refresh").disabled = false;
    setMessage("Authentification réussie. CORE et capacités en cours de lecture.", "good");
    await refreshStatus();
  } catch (error) {
    connected = false;
    $("connection").textContent = "NON CONNECTÉ";
    $("connection").classList.remove("online");
    $("send").disabled = true;
    $("refresh").disabled = true;
    setMessage("Connexion refusée : " + error.message, "error");
  }
}
$("connect").addEventListener("click", connect);
$("refresh").addEventListener("click", async () => {
  try { await refreshStatus(); setMessage("État actualisé.", "good"); }
  catch (error) { setMessage("Actualisation impossible : " + error.message, "error"); }
});
$("task-form").addEventListener("submit", async event => {
  event.preventDefault();
  if (!connected) return;
  const input = $("prompt").value.trim();
  if (!input) return;
  $("prompt").value = "";
  addBubble(input, "user");
  const pending = document.createElement("div");
  pending.className = "bubble assistant";
  pending.textContent = "CORE analyse la demande…";
  $("messages").append(pending);
  $("send").disabled = true;
  try {
    const result = await api("/v1/tasks", {
      method: "POST",
      body: JSON.stringify({ input })
    });
    if (result.status === "COMPLETED") {
      const answer = result.answer || result.result || result.message || result;
      pending.textContent = typeof answer === "string" ? answer :
        JSON.stringify(answer, null, 2);
    } else {
      pending.textContent = (result.message || result.error ||
        "Capacité indisponible.") + " · " + (result.capability || "CORE");
    }
    await refreshStatus();
  } catch (error) {
    pending.textContent = "Le serveur n'a pas pu traiter cette demande : " + error.message;
  } finally {
    $("send").disabled = !connected;
  }
});
if (bearer) $("token").value = bearer;
