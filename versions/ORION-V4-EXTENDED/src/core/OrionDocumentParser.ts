import JSZip from 'jszip';

export const TEXT_MAX_BYTES = 256 * 1024;
export const TEXT_MAX_CHARACTERS = 24_000;
export const OFFICE_MAX_COMPRESSED_BYTES = 10 * 1024 * 1024;
export const OFFICE_MAX_EXPANDED_BYTES = 2 * 1024 * 1024;
export const OFFICE_MAX_ENTRIES = 512;

function parseXmlDocument(xmlText: string): Document {
  const parser = new DOMParser();
  const doc = parser.parseFromString(xmlText, 'application/xml');
  if (doc.querySelector('parsererror')) {
    throw new Error('Contenu XML invalide dans le document Office.');
  }
  return doc;
}

function collectTextNodes(node: Node, out: string[]): void {
  if (node.nodeType === Node.ELEMENT_NODE && (node as Element).localName === 't') {
    out.push(node.textContent ?? '');
    return;
  }
  for (let i = 0; i < node.childNodes.length; i++) {
    collectTextNodes(node.childNodes[i], out);
  }
}

function collectText(node: Node): string {
  const values: string[] = [];
  collectTextNodes(node, values);
  return values.join('').replace(/\s+/g, ' ').trim();
}

async function extractDocx(xmlMap: Map<string, string>): Promise<string> {
  const raw = xmlMap.get('word/document.xml');
  if (!raw) throw new Error('Document DOCX sans word/document.xml.');
  const xml = parseXmlDocument(raw);
  const paragraphs = xml.getElementsByTagNameNS('*', 'p');
  const lines: string[] = [];
  for (let i = 0; i < paragraphs.length; i++) {
    const text = collectText(paragraphs[i]);
    if (text) lines.push(text);
  }
  return lines.join('\n');
}

async function extractPptx(xmlMap: Map<string, string>): Promise<string> {
  const slideNames = Array.from(xmlMap.keys())
    .filter((name) => /^ppt\/slides\/slide[0-9]+\.xml$/.test(name))
    .sort((a, b) => {
      const na = parseInt(a.match(/slide([0-9]+)\.xml$/)?.[1] ?? '0', 10);
      const nb = parseInt(b.match(/slide([0-9]+)\.xml$/)?.[1] ?? '0', 10);
      return na - nb;
    });
  if (slideNames.length === 0) throw new Error('Présentation PPTX sans diapositives.');
  const slides: string[] = [];
  for (const name of slideNames) {
    const xml = parseXmlDocument(xmlMap.get(name)!);
    const paragraphs = xml.getElementsByTagNameNS('*', 'p');
    const lines: string[] = [];
    for (let i = 0; i < paragraphs.length; i++) {
      const text = collectText(paragraphs[i]);
      if (text) lines.push(text);
    }
    if (lines.length > 0) slides.push(lines.join('\n'));
  }
  return slides.join('\n\n');
}

async function extractXlsx(xmlMap: Map<string, string>): Promise<string> {
  const sharedStringsRaw = xmlMap.get('xl/sharedStrings.xml');
  const sharedStrings: string[] = [];
  if (sharedStringsRaw) {
    const xml = parseXmlDocument(sharedStringsRaw);
    const items = xml.getElementsByTagNameNS('*', 'si');
    for (let i = 0; i < items.length; i++) {
      sharedStrings.push(collectText(items[i]));
    }
  }

  const sheetNames = Array.from(xmlMap.keys())
    .filter((name) => /^xl\/worksheets\/sheet[0-9]+\.xml$/.test(name))
    .sort((a, b) => {
      const na = parseInt(a.match(/sheet([0-9]+)\.xml$/)?.[1] ?? '0', 10);
      const nb = parseInt(b.match(/sheet([0-9]+)\.xml$/)?.[1] ?? '0', 10);
      return na - nb;
    });
  if (sheetNames.length === 0) throw new Error('Classeur XLSX sans feuilles.');

  const lines: string[] = [];
  for (let sIdx = 0; sIdx < sheetNames.length; sIdx++) {
    const xml = parseXmlDocument(xmlMap.get(sheetNames[sIdx])!);
    const rows = xml.getElementsByTagNameNS('*', 'row');
    for (let rIdx = 0; rIdx < rows.length; rIdx++) {
      const row = rows[rIdx];
      const cells = row.getElementsByTagNameNS('*', 'c');
      const values: string[] = [];
      for (let cIdx = 0; cIdx < cells.length; cIdx++) {
        const cell = cells[cIdx];
        const ref = cell.getAttribute('r') || `cell-${cIdx + 1}`;
        const type = cell.getAttribute('t');
        let value = '';
        if (type === 's') {
          const vNode = cell.getElementsByTagNameNS('*', 'v')[0];
          const idx = vNode?.textContent ? parseInt(vNode.textContent, 10) : NaN;
          if (!Number.isNaN(idx) && sharedStrings[idx]) {
            value = sharedStrings[idx];
          }
        } else if (type === 'inlineStr') {
          const isNode = cell.getElementsByTagNameNS('*', 'is')[0];
          if (isNode) value = collectText(isNode);
        } else {
          value = cell.getElementsByTagNameNS('*', 'v')[0]?.textContent ?? '';
        }
        if (value.trim()) values.push(`${ref}: ${value.trim()}`);
      }
      if (values.length > 0) {
        lines.push(`Feuille ${sIdx + 1}, ligne ${rIdx + 1} — ${values.join(' | ')}`);
      }
    }
  }
  return lines.join('\n');
}

function resolveExtension(file: File): string {
  const fromName = file.name.includes('.') ? file.name.split('.').pop()?.toLowerCase() ?? '' : '';
  if (fromName) return fromName;
  switch (file.type.toLowerCase()) {
    case 'application/vnd.openxmlformats-officedocument.wordprocessingml.document':
      return 'docx';
    case 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet':
      return 'xlsx';
    case 'application/vnd.openxmlformats-officedocument.presentationml.presentation':
      return 'pptx';
    case 'application/pdf':
      return 'pdf';
    case 'image/jpeg':
      return 'jpg';
    case 'image/png':
      return 'png';
    case 'image/webp':
      return 'webp';
    default:
      return 'txt';
  }
}

/**
 * Port of OrionOfficeDocumentParser.kt and OrionTextDocumentPolicy.kt.
 * Handles TXT/MD/CSV/JSON/XML and DOCX/XLSX/PPTX directly in the browser.
 */
export async function parseImportedDocument(file: File): Promise<{
  title: string;
  content: string;
  source: string;
}> {
  if (file.size === 0) {
    throw new Error('Le document sélectionné est vide.');
  }
  if (file.size > OFFICE_MAX_COMPRESSED_BYTES) {
    throw new Error('Document trop volumineux : limite de 10 Mio.');
  }

  const ext = resolveExtension(file);
  const title = (file.name.trim() || 'Document importé').slice(0, 180);

  if (ext === 'pdf' || ext === 'jpg' || ext === 'jpeg' || ext === 'png' || ext === 'webp') {
    throw new Error(
      `L'extraction OCR locale pour les fichiers .${ext.toUpperCase()} utilisait Google ML Kit sur Android. Dans la version Web, importez un fichier texte, Markdown, CSV, JSON, XML, DOCX, XLSX ou PPTX.`
    );
  }

  const buffer = await file.arrayBuffer();
  const bytes = new Uint8Array(buffer);

  if (ext === 'docx' || ext === 'xlsx' || ext === 'pptx') {
    const zip = await JSZip.loadAsync(bytes);
    const entryNames = Object.keys(zip.files).filter((n) => !zip.files[n].dir);
    if (entryNames.length > OFFICE_MAX_ENTRIES) {
      throw new Error("Trop d'entrées dans l'archive Office.");
    }
    let totalExpanded = 0;
    const xmlMap = new Map<string, string>();
    const readXmlSafely = async (key: string, entry: JSZip.JSZipObject): Promise<void> => {
      const content = await entry.async('uint8array');
      totalExpanded += content.byteLength;
      if (totalExpanded > OFFICE_MAX_EXPANDED_BYTES) {
        throw new Error('Archive Office décompressée trop volumineuse.');
      }
      xmlMap.set(key, new TextDecoder('utf-8', { fatal: false }).decode(content));
    };
    let extracted = '';
    if (ext === 'docx') {
      const docEntry = zip.file('word/document.xml');
      if (!docEntry) throw new Error('Document DOCX sans word/document.xml.');
      await readXmlSafely('word/document.xml', docEntry);
      extracted = await extractDocx(xmlMap);
    }
    if (ext === 'xlsx') {
      const ss = zip.file('xl/sharedStrings.xml');
      if (ss) await readXmlSafely('xl/sharedStrings.xml', ss);
      for (const name of entryNames.filter((n) => /^xl\/worksheets\/sheet[0-9]+\.xml$/.test(n))) {
        await readXmlSafely(name, zip.files[name]);
      }
      extracted = await extractXlsx(xmlMap);
    }
    if (ext === 'pptx') {
      for (const name of entryNames.filter((n) => /^ppt\/slides\/slide[0-9]+\.xml$/.test(n))) {
        await readXmlSafely(name, zip.files[name]);
      }
      extracted = await extractPptx(xmlMap);
    }
    const clean = extracted.trim();
    if (!clean) {
      throw new Error('Aucun texte exploitable trouvé dans le document.');
    }
    if (clean.length > OFFICE_MAX_EXPANDED_BYTES) {
      throw new Error('Texte extrait trop volumineux.');
    }
    return {
      title,
      content: clean.slice(0, TEXT_MAX_CHARACTERS),
      source: `document-local-import:${ext}`,
    };
  }

  // Strict UTF-8 text policy matching OrionTextDocumentPolicy.kt
  if (bytes.byteLength > TEXT_MAX_BYTES) {
    throw new Error('Document trop volumineux : limite de 256 Kio.');
  }
  const decoder = new TextDecoder('utf-8', { fatal: true });
  let decoded = '';
  try {
    decoded = decoder.decode(bytes);
  } catch {
    throw new Error("Le fichier n'est pas encodé en UTF-8 valide.");
  }
  const text = decoded.replace(/\u0000/g, '').trim().slice(0, TEXT_MAX_CHARACTERS);
  if (!text) {
    throw new Error('Le document ne contient aucun texte exploitable.');
  }

  return {
    title,
    content: text,
    source: `document-local-import:${ext}`,
  };
}
