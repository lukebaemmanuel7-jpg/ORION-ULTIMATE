import json
import urllib.request
import urllib.parse

def rechercher(question):
    print("\nORION : Recherche en cours sur Internet...\n")

    url = "https://fr.wikipedia.org/w/api.php?"

    parametres = {
        "action": "query",
        "generator": "search",
        "gsrsearch": question,
        "gsrlimit": 3,
        "prop": "extracts",
        "exintro": 1,
        "explaintext": 1,
        "format": "json",
        "utf8": 1
    }

    adresse = url + urllib.parse.urlencode(parametres)

    requete = urllib.request.Request(
        adresse,
        headers={"User-Agent": "ORION-Assistant/0.5"}
    )

    try:
        with urllib.request.urlopen(requete, timeout=15) as reponse:
            donnees = json.loads(reponse.read().decode("utf-8"))

        pages = donnees.get("query", {}).get("pages", {})

        if not pages:
            return "Je n'ai trouvé aucun résultat."

        resultats = []

        for page in sorted(pages.values(), key=lambda p: p["index"]):
            titre = page.get("title", "Sans titre")
            extrait = page.get("extract", "Aucun résumé disponible.")

            resultats.append(
                "TITRE : " + titre + "\n" +
                "INFORMATION : " + extrait[:1200]
            )

        return "\n\n".join(resultats)

    except Exception as erreur:
        return "Recherche impossible. Vérifie ta connexion Internet. " + str(erreur)


if __name__ == "__main__":
    question = input("Que dois-je rechercher ? ")
    print("\nORION :\n")
    print(rechercher(question))
