const form = document.getElementById("chatForm");
const input = document.getElementById("prompt");
const messages = document.getElementById("messages");
const voiceStatus = document.getElementById("voiceStatus");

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

function demoReply(message) {
  const m = message.toLowerCase();
  if (/(bonjour|salut|bonsoir|hello)/.test(m)) return "Bonjour ! Ravi de reprendre avec toi. Que souhaites-tu explorer aujourd'hui ?";
  if (/(ton nom|qui es-tu|présente)/.test(m)) return "Je suis ORION, ton assistant personnel en cours de développement. Cette version est un prototype et mes capacités seront ajoutées progressivement.";
  if (/(heure|date|jour)/.test(m)) return "Je ne suis pas encore connecté à un service d'heure ou de calendrier. Ce module pourra être ajouté dans une prochaine version.";
  if (/(aide|peux-tu faire|fonction)/.test(m)) return "Pour l'instant, je peux échanger dans cette interface et lire mes réponses à voix haute. La prochaine étape sera de connecter un véritable moteur IA de manière sécurisée.";
  return "J'ai bien reçu ton message. Mon interface fonctionne, mais mon moteur d'intelligence artificielle n'est pas encore connecté. Cette réponse est une démonstration, pas une réponse générée par un véritable modèle IA.";
}

function speak(text) {
  if (!("speechSynthesis" in window)) {
    voiceStatus.textContent = "La lecture vocale n'est pas prise en charge par ce navigateur.";
    return;
  }
  window.speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance(text);
  utterance.lang = "fr-FR";
  utterance.rate = 0.96;
  window.speechSynthesis.speak(utterance);
}

form.addEventListener("submit", (event) => {
  event.preventDefault();
  const message = input.value.trim();
  if (!message) return;
  addMessage(message, "user");
  input.value = "";
  const reply = demoReply(message);
  window.setTimeout(() => {
    addMessage(reply, "orion");
    speak(reply);
  }, 350);
});

document.getElementById("clearBtn").addEventListener("click", () => {
  messages.replaceChildren();
  addMessage("Conversation effacée. Je suis prêt pour une nouvelle discussion.", "orion");
});

const micBtn = document.getElementById("micBtn");
const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
if (SpeechRecognition) {
  const recognition = new SpeechRecognition();
  recognition.lang = "fr-FR";
  recognition.interimResults = false;
  recognition.onstart = () => voiceStatus.textContent = "Je t'écoute…";
  recognition.onresult = (event) => {
    input.value = event.results[0][0].transcript;
    voiceStatus.textContent = "Message reconnu. Appuie sur Envoyer.";
  };
  recognition.onerror = () => voiceStatus.textContent = "Reconnaissance vocale indisponible ou autorisation refusée.";
  recognition.onend = () => {
    if (voiceStatus.textContent === "Je t'écoute…") voiceStatus.textContent = "Microphone arrêté.";
  };
  micBtn.addEventListener("click", () => recognition.start());
} else {
  micBtn.disabled = true;
  micBtn.title = "Reconnaissance vocale non prise en charge";
  voiceStatus.textContent = "La dictée vocale n'est pas prise en charge par ce navigateur. La lecture vocale peut rester disponible.";
}

if ("serviceWorker" in navigator && location.protocol.startsWith("http")) {
  window.addEventListener("load", () => navigator.serviceWorker.register("./sw.js").catch(() => {}));
}
