from modules.conversation.analyseur import analyser


QUESTIONS = {
    "domaine": "Dans quel domaine se trouve cette connaissance ?",
    "sujet": "Quel est le sujet précis ?",
    "information": "Quelle information souhaites-tu enregistrer ?",
    "contenu": "Quel sujet souhaites-tu rechercher ?"
}


class GestionDialogue:
    """Gère les demandes nécessitant une clarification."""

    def __init__(self):
        self.demande_en_attente = None
        self.champs_en_attente = []
        self.intention_en_attente = None
        self.parametres_en_attente = {}

    def commencer(self, message):
        """Commence l'analyse d'une nouvelle demande."""

        resultat = analyser(message)

        if not resultat["clarification_requise"]:
            self.annuler()
            return {
                "statut": "TERMINE",
                "analyse": resultat,
                "question": None
            }

        self.demande_en_attente = str(message)
        self.intention_en_attente = resultat["intention"]
        self.champs_en_attente = []
        self.parametres_en_attente = {}

        if self.intention_en_attente == "apprendre":
            parametres = resultat["parametres"]

            parties = parametres.get("parties", [])

            champs = ["domaine", "sujet", "information"]

            for index, champ in enumerate(champs):
                if index < len(parties) and parties[index].strip():
                    self.parametres_en_attente[champ] = parties[index].strip()

            self.champs_en_attente = [
                champ for champ in champs
                if champ not in self.parametres_en_attente
            ]

        else:
            self.parametres_en_attente = resultat["parametres"].copy()
            self.champs_en_attente = resultat["champs_manquants"][:]

        question = self._question_suivante()

        if resultat["statut"] == "NON_COMPRIS":
            question = (
                "Je n'ai pas compris ta demande. "
                "Peux-tu la reformuler ?"
            )

        return {
            "statut": "CLARIFICATION",
            "analyse": resultat,
            "question": question,
            "informations_recues": self.parametres_en_attente.copy()
        }

    def repondre(self, precision):
        """Ajoute une précision au champ actuellement demandé."""

        if self.demande_en_attente is None:
            return {
                "statut": "AUCUNE_DEMANDE_EN_ATTENTE",
                "message": "Aucune demande ne nécessite de précision."
            }

        precision = str(precision).strip()

        if not precision:
            return {
                "statut": "PRECISION_VIDE",
                "question": self._question_suivante()
            }

        if self.intention_en_attente == "apprendre":
            champs = self.champs_en_attente[:]
            valeurs = [v.strip() for v in precision.split("|")]

            for champ, valeur in zip(champs, valeurs):
                if valeur:
                    self.parametres_en_attente[champ] = valeur

            self.champs_en_attente = [
                champ for champ in champs
                if champ not in self.parametres_en_attente
            ]

            if self.champs_en_attente:
                return {
                    "statut": "CLARIFICATION",
                    "question": self._question_suivante(),
                    "informations_recues": self.parametres_en_attente.copy(),
                    "champs_manquants": self.champs_en_attente[:]
                }

            demande = (
                "Apprends que "
                + self.parametres_en_attente["domaine"]
                + " | "
                + self.parametres_en_attente["sujet"]
                + " | "
                + self.parametres_en_attente["information"]
            )

            resultat = analyser(demande)
            self.annuler()

            return {
                "statut": "TERMINE",
                "analyse": resultat,
                "message": "La demande est maintenant suffisamment précise."
            }

        ancienne_demande = self.demande_en_attente
        nouvelle_demande = ancienne_demande + " " + precision

        resultat = analyser(nouvelle_demande)

        if resultat["clarification_requise"]:
            self.demande_en_attente = nouvelle_demande
            self.champs_en_attente = resultat["champs_manquants"][:]

            return {
                "statut": "CLARIFICATION",
                "analyse": resultat,
                "question": self._question_suivante()
            }

        self.annuler()

        return {
            "statut": "TERMINE",
            "analyse": resultat,
            "message": "La demande est maintenant suffisamment précise."
        }

    def annuler(self):
        """Efface la demande temporaire en attente."""

        self.demande_en_attente = None
        self.champs_en_attente = []
        self.intention_en_attente = None
        self.parametres_en_attente = {}

        return "Demande en attente annulée."

    def _question_suivante(self):
        """Retourne la question correspondant au prochain champ."""

        if not self.champs_en_attente:
            return None

        champ = self.champs_en_attente[0]

        return QUESTIONS.get(
            champ,
            "Peux-tu apporter une précision supplémentaire ?"
        )
