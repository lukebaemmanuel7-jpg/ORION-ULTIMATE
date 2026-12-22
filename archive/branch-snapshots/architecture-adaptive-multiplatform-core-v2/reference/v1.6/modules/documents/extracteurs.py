from pathlib import Path
from pypdf import PdfReader
from docx import Document
from bs4 import BeautifulSoup
import csv
import io

TAILLE_MAX = 20 * 1024 * 1024
FORMATS = {".pdf", ".docx", ".txt", ".html", ".htm", ".csv"}


def extraire(chemin):
    fichier = Path(chemin)

    if not fichier.is_file():
        raise FileNotFoundError("Document introuvable.")

    if fichier.suffix.lower() not in FORMATS:
        raise ValueError("Format non autorisé.")

    if fichier.stat().st_size > TAILLE_MAX:
        raise ValueError("Document trop volumineux : limite de 20 Mo.")

    extension = fichier.suffix.lower()

    if extension == ".pdf":
        lecteur = PdfReader(str(fichier), strict=True)

        if lecteur.is_encrypted:
            raise ValueError("PDF protégé par mot de passe.")

        textes = []
        for page in lecteur.pages:
            textes.append(page.extract_text() or "")

        return "\n".join(textes)

    if extension == ".docx":
        document = Document(str(fichier))
        textes = [p.text for p in document.paragraphs]

        for tableau in document.tables:
            for ligne in tableau.rows:
                textes.append(" | ".join(
                    cellule.text for cellule in ligne.cells
                ))

        return "\n".join(textes)

    if extension == ".txt":
        donnees = fichier.read_bytes()

        for encodage in ("utf-8-sig", "utf-16", "cp1252", "latin-1"):
            try:
                return donnees.decode(encodage)
            except UnicodeDecodeError:
                continue

        raise ValueError("Encodage du fichier non reconnu.")

    if extension in (".html", ".htm"):
        html = fichier.read_text(
            encoding="utf-8", errors="replace"
        )
        soup = BeautifulSoup(html, "html.parser")

        for element in soup(["script", "style", "noscript"]):
            element.decompose()

        return soup.get_text(separator="\n", strip=True)

    if extension == ".csv":
        donnees = fichier.read_bytes()

        try:
            contenu = donnees.decode("utf-8-sig")
        except UnicodeDecodeError:
            contenu = donnees.decode("cp1252", errors="replace")

        lignes = csv.reader(io.StringIO(contenu))
        return "\n".join(" | ".join(ligne) for ligne in lignes)

    raise ValueError("Format non pris en charge.")
