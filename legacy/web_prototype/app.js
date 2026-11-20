const form = document.getElementById("chatForm");
const input = document.getElementById("prompt");
const messages = document.getElementById("messages");
const voiceStatus = document.getElementById("voiceStatus");
const micBtn = document.getElementById("micBtn");

let envoiEnCours = false;

function addMessage(text, who) {
    const row = document.createElement("div");
    row.className = `message ${who === "user" ? "user-message" : "orion-message"}`;

    const avatar = document.createElement("div");
    avatar.className = "avatar";
    avatar.textContent = who === "user" ? "U" : "O";

    const bubble = document.createElement("div");
    bubble.className = "bubble";

    if (who === "orion") {
        const label = document.createElement("strong");
        label.textContent = "ORION";
        bubble.appendChild(label);
    }

    const p = document.createElement("p");
    p.textContent = text;

    bubble.appendChild(p);
    row.append(avatar, bubble);
    messages.appendChild(row);

    messages.scrollTop = messages.scrollHeight;
}

function speak(text) {
    if (!("speechSynthesis" in window)) {
        voiceStatus.textContent = "Lecture vocale indisponible.";
        return;
    }

    window.speechSynthesis.cancel();

    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = "fr-FR";
    utterance.rate = 0.96;

    window.speechSynthesis.speak(utterance);
}

async function envoyerMessage(message) {
    if (envoiEnCours) return;

    envoiEnCours = true;
    voiceStatus.textContent = "ORION réfléchit...";

    try {
        const response = await fetch("/api/chat", {
            method: "POST",
            headers: {
                "Content-Type": "application/json"
            },
            body: JSON.stringify({
                message: message
            })
        });

        const data = await response.json();

        if (!response.ok) {
            throw new Error(data.error || "Erreur du serveur.");
        }

        addMessage(data.reply, "orion");
        speak(data.reply);

        voiceStatus.textContent = "ORION est prêt.";

    } catch (error) {
        addMessage(
            "Impossible de contacter mon cerveau Python. Vérifie que le serveur ORION fonctionne.",
            "orion"
        );

        voiceStatus.textContent = "Connexion au serveur impossible.";
        console.error(error);

    } finally {
        envoiEnCours = false;
    }
}

form.addEventListener("submit", async (event) => {
    event.preventDefault();

    const message = input.value.trim();

    if (!message || envoiEnCours) return;

    addMessage(message, "user");
    input.value = "";

    await envoyerMessage(message);
});

document.getElementById("clearBtn").addEventListener("click", () => {
    messages.replaceChildren();

    addMessage(
        "Conversation effacée de l'interface. Je suis prêt.",
        "orion"
    );
});

micBtn.addEventListener("click", () => {
    input.focus();
    voiceStatus.textContent =
        "Utilise le microphone de Gboard pour dicter ton message en français.";
});

voiceStatus.textContent = "ORION 2.1 : vérification du serveur local…";
fetch("/api/status").then(r => r.json()).then(info => {
    voiceStatus.textContent = info.local_ai
        ? `ORION connecté · IA locale active · ${info.knowledge.connaissances} connaissances`
        : `ORION connecté · ${info.knowledge.connaissances} connaissances locales · IA générative non configurée`;
}).catch(() => { voiceStatus.textContent = "Serveur ORION non détecté. Lance python server.py dans Termux."; });

// Bibliothèque locale : le fichier est envoyé uniquement au serveur localhost ORION.
const bookForm = document.getElementById('bookForm');
if (bookForm) {
  bookForm.addEventListener('submit', async (event) => {
    event.preventDefault();
    const file = document.getElementById('bookFile').files[0];
    const status = document.getElementById('bookStatus');
    if (!file) { status.textContent = 'Choisis d’abord un document.'; return; }
    if (file.size > 20 * 1024 * 1024) { status.textContent = 'Fichier trop volumineux (20 Mo maximum).'; return; }
    status.textContent = 'Importation et indexation…';
    try {
      const bytes = new Uint8Array(await file.arrayBuffer());
      let binary = '';
      for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
      const response = await fetch('/api/books/import', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({filename:file.name, content_base64:btoa(binary)})});
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || data.message || 'Import impossible.');
      status.textContent = `${data.nom} importé : ${data.passages} passages indexés.`;
      bookForm.reset(); loadBooks();
    } catch (err) { status.textContent = err.message; }
  });
}
async function loadBooks() {
  const box = document.getElementById('bookList'); if (!box) return;
  try {
    const data = await (await fetch('/api/books')).json();
    box.replaceChildren();
    (data.documents || []).forEach(doc => { const p=document.createElement('p'); p.textContent=`${doc.nom} — ${doc.statut} — ${doc.nombre_passages || 0} passages`; box.appendChild(p); });
  } catch (_) { box.textContent='Bibliothèque indisponible.'; }
}
const taskForm = document.getElementById('taskForm');
if (taskForm) taskForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  const title=document.getElementById('taskTitle').value.trim();
  const localDue=document.getElementById('taskDue').value;
  let due=null;
  if (localDue) due=new Date(localDue).toISOString();
  const status=document.getElementById('taskStatus');
  try {
    const response=await fetch('/api/tasks',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action:'create',title,due_at:due})});
    const data=await response.json(); if(!response.ok) throw new Error(data.error || 'Création impossible.');
    taskForm.reset(); status.textContent='Tâche enregistrée.'; loadTasks();
  } catch(err) { status.textContent=err.message; }
});
async function loadTasks() {
  const box=document.getElementById('taskList'); if(!box) return;
  try {
    const data=await (await fetch('/api/tasks')).json(); box.replaceChildren();
    (data.tasks || []).forEach(task=>{
      const row=document.createElement('div'); row.className='message';
      const p=document.createElement('p'); p.textContent=task.title + (task.due_at ? ` — échéance ${new Date(task.due_at).toLocaleString()}` : ' — sans échéance');
      const btn=document.createElement('button'); btn.type='button'; btn.textContent='Terminer'; btn.addEventListener('click',async()=>{await fetch('/api/tasks',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action:'complete',id:task.id})});loadTasks();});
      row.append(p,btn); box.appendChild(row);
    });
  } catch (_) { box.textContent='Liste des tâches indisponible.'; }
}
loadBooks(); loadTasks();

// ORION STUDIO : préférences sauvegardées localement par le serveur.
const themeSelect = document.getElementById('themeSelect');
const accentSelect = document.getElementById('accentSelect');
const animationsToggle = document.getElementById('animationsToggle');
const studioStatus = document.getElementById('studioStatus');
function appliquerStudio(prefs) {
  document.body.classList.remove('theme-minimal','theme-cyberpunk','theme-clair','theme-terminal','accent-bleu','accent-violet','accent-vert','accent-ambre','no-animations');
  if (prefs.theme !== 'jarvis') document.body.classList.add(`theme-${prefs.theme}`);
  if (prefs.accent !== 'cyan') document.body.classList.add(`accent-${prefs.accent}`);
  if (!prefs.animations) document.body.classList.add('no-animations');
  if (themeSelect) themeSelect.value = prefs.theme;
  if (accentSelect) accentSelect.value = prefs.accent;
  if (animationsToggle) animationsToggle.checked = prefs.animations;
}
async function chargerStudio() {
  try { const r = await fetch('/api/studio/preferences'); if (!r.ok) throw new Error(); appliquerStudio(await r.json()); }
  catch (_) { if (studioStatus) studioStatus.textContent = 'Préférences indisponibles.'; }
}
const saveStudio = document.getElementById('saveStudio');
if (saveStudio) saveStudio.addEventListener('click', async () => {
  const prefs = {theme:themeSelect.value, accent:accentSelect.value, animations:animationsToggle.checked};
  try { const r=await fetch('/api/studio/preferences',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(prefs)}); const d=await r.json(); if(!r.ok) throw new Error(d.error || 'Enregistrement impossible.'); appliquerStudio(d.preferences); studioStatus.textContent='Apparence enregistrée.'; }
  catch(e) { studioStatus.textContent=e.message; }
});

// ORION CONNECT : registre manuel, sans balayage réseau ni commandes distantes.
const deviceForm = document.getElementById('deviceForm');
async function chargerAppareils() {
  const box=document.getElementById('deviceList'); if(!box) return;
  try {
    const data=await (await fetch('/api/connect/devices')).json(); box.replaceChildren();
    (data.devices || []).forEach(device=>{
      const row=document.createElement('div'); row.className='device-row';
      const label=document.createElement('span'); label.textContent=`${device.nom} · ${device.type} · ${device.etat}`;
      const remove=document.createElement('button'); remove.type='button'; remove.textContent='Retirer';
      remove.addEventListener('click',async()=>{await fetch('/api/connect/devices',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action:'remove',id:device.id})});chargerAppareils();});
      row.append(label,remove); box.appendChild(row);
    });
    if(!(data.devices || []).length) box.textContent='Aucun appareil enregistré.';
  } catch (_) { box.textContent='Registre indisponible.'; }
}
if(deviceForm) deviceForm.addEventListener('submit',async event=>{
  event.preventDefault(); const status=document.getElementById('deviceStatus');
  try {
    const response=await fetch('/api/connect/devices',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action:'register',name:document.getElementById('deviceName').value.trim(),type:document.getElementById('deviceType').value,capabilities:['statut']})});
    const data=await response.json(); if(!response.ok) throw new Error(data.error || 'Enregistrement impossible.');
    status.textContent=data.notice; deviceForm.reset(); chargerAppareils();
  } catch(error) { status.textContent=error.message; }
});

// ORION CORE : diagnostic en lecture seule.
async function chargerCore() {
  const box=document.getElementById('coreReport'); if(!box) return;
  try {
    const r=await fetch('/api/core'); const d=await r.json(); if(!r.ok) throw new Error(); box.replaceChildren();
    const items=[['État',d.etat],['Python',d.python],['Système',`${d.systeme} · ${d.architecture}`],['RAM totale',d.ram_totale_mo ? `${d.ram_totale_mo} Mo` : 'Non disponible'],['Espace libre',`${d.espace_libre_mo} Mo`],['Sécurité',d.mode_diagnostic]];
    items.forEach(([title,value])=>{const item=document.createElement('div');item.className='core-item';const b=document.createElement('b');b.textContent=title;const span=document.createElement('span');span.textContent=value;item.append(b,span);box.appendChild(item);});
  } catch (_) { box.textContent='Diagnostic indisponible.'; }
}
document.getElementById('refreshCore')?.addEventListener('click',chargerCore);
chargerStudio(); chargerAppareils(); chargerCore();
