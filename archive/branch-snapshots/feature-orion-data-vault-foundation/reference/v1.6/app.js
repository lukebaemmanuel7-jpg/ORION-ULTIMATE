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
        const response = await fetch("http://127.0.0.1:8001/chat", {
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

voiceStatus.textContent = "ORION V0.8 : interface prête.";
