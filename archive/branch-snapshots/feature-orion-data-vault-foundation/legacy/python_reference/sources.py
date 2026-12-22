SOURCES = {
    "encyclopedie": [
        {
            "nom": "Wikipédia",
            "url": "https://fr.wikipedia.org",
            "domaines": ["culture", "histoire", "sciences"]
        },
        {
            "nom": "Britannica",
            "url": "https://www.britannica.com",
            "domaines": ["histoire", "sciences", "culture"]
        }
    ],

    "sciences": [
        {
            "nom": "NASA",
            "url": "https://www.nasa.gov",
            "domaines": ["astronomie", "espace", "physique"]
        },
        {
            "nom": "PubMed",
            "url": "https://pubmed.ncbi.nlm.nih.gov",
            "domaines": ["recherche biomedicale"]
        }
    ],

    "informatique": [
        {
            "nom": "Python",
            "url": "https://docs.python.org",
            "domaines": ["programmation", "informatique"]
        },
        {
            "nom": "MDN",
            "url": "https://developer.mozilla.org",
            "domaines": ["web", "javascript", "html", "css"]
        }
    ],

    "telecommunications": [
        {
            "nom": "UIT",
            "url": "https://www.itu.int",
            "domaines": ["telecommunications", "reseaux"]
        },
        {
            "nom": "IETF",
            "url": "https://www.ietf.org",
            "domaines": ["internet", "protocoles", "reseaux"]
        }
    ],

    "electronique": [
        {
            "nom": "Arduino",
            "url": "https://docs.arduino.cc",
            "domaines": ["electronique", "microcontroleurs"]
        },
        {
            "nom": "Raspberry Pi",
            "url": "https://www.raspberrypi.com/documentation",
            "domaines": ["electronique", "informatique"]
        }
    ]
}


def afficher_sources():
    for categorie, sources in SOURCES.items():
        print(f"\n=== {categorie.upper()} ===")

        for source in sources:
            print("Nom :", source["nom"])
            print("Adresse :", source["url"])
            print("Domaines :", ", ".join(source["domaines"]))


def rechercher_sources(mot_cle):
    mot_cle = mot_cle.lower()
    resultats = []

    for categorie, sources in SOURCES.items():
        for source in sources:
            domaines = " ".join(source["domaines"]).lower()

            if mot_cle in categorie.lower() or mot_cle in domaines:
                resultats.append(source)

    return resultats
