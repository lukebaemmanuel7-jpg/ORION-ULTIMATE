import JSZip from 'jszip';
import { beforeEach, describe, expect, it } from 'vitest';
import { parseImportedDocument, TEXT_MAX_BYTES } from '../core/OrionDocumentParser';
import {
  formatBytes,
  getRegisteredCapabilities,
  isValidSha256Hex,
  isValidTermuxBridgeToken,
  loadConversationHistory,
  loadKnowledgeItems,
  loadMemoryFacts,
  loadPreferences,
  savePreferences,
} from '../core/OrionStorage';

function makeFile(data: BlobPart | Uint8Array, name: string, type = ''): File {
  return new File([data as BlobPart], name, { type });
}

describe('parseImportedDocument', () => {
  it('parses UTF-8 text documents and strips null bytes', async () => {
    const file = makeFile('Bonjour\u0000 ORION !', 'notes.md', 'text/markdown');
    const parsed = await parseImportedDocument(file);
    expect(parsed.title).toBe('notes.md');
    expect(parsed.content).toBe('Bonjour ORION !');
    expect(parsed.source).toBe('document-local-import:md');
  });

  it('rejects empty, oversized, invalid UTF-8, and PDF/image OCR files honestly', async () => {
    await expect(parseImportedDocument(makeFile('', 'empty.txt'))).rejects.toThrow(/vide/);
    await expect(
      parseImportedDocument(makeFile('a'.repeat(TEXT_MAX_BYTES + 1), 'big.txt'))
    ).rejects.toThrow(/256 Kio/);
    await expect(
      parseImportedDocument(makeFile(new Uint8Array([0xff, 0xfe, 0xfd]), 'bad.txt'))
    ).rejects.toThrow(/UTF-8/);
    await expect(
      parseImportedDocument(makeFile('%PDF-1.4 mock', 'scan.pdf', 'application/pdf'))
    ).rejects.toThrow(/PDF_PARSE_FAILED/);
  });

  it('extracts paragraphs from DOCX, slides from PPTX, and cells from XLSX', async () => {
    const docxZip = new JSZip();
    docxZip.file(
      'word/document.xml',
      '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Premier paragraphe</w:t></w:r></w:p><w:p><w:r><w:t>Second paragraphe</w:t></w:r></w:p></w:body></w:document>'
    );
    const docx = await parseImportedDocument(
      makeFile(await docxZip.generateAsync({ type: 'uint8array' }), 'rapport.docx')
    );
    expect(docx.content).toBe('Premier paragraphe\nSecond paragraphe');

    const pptxZip = new JSZip();
    pptxZip.file(
      'ppt/slides/slide1.xml',
      '<p:sld xmlns:p="urn:p" xmlns:a="urn:a"><a:p><a:r><a:t>Diapo 1</a:t></a:r></a:p></p:sld>'
    );
    pptxZip.file(
      'ppt/slides/slide2.xml',
      '<p:sld xmlns:p="urn:p" xmlns:a="urn:a"><a:p><a:r><a:t>Diapo 2</a:t></a:r></a:p></p:sld>'
    );
    const pptx = await parseImportedDocument(
      makeFile(await pptxZip.generateAsync({ type: 'uint8array' }), 'slides.pptx')
    );
    expect(pptx.content).toBe('Diapo 1\n\nDiapo 2');

    const xlsxZip = new JSZip();
    xlsxZip.file(
      'xl/sharedStrings.xml',
      '<sst xmlns="urn:s"><si><t>Produit</t></si></sst>'
    );
    xlsxZip.file(
      'xl/worksheets/sheet1.xml',
      '<worksheet xmlns="urn:s"><sheetData><row><c r="A1" t="s"><v>0</v></c><c r="B1"><v>42</v></c></row></sheetData></worksheet>'
    );
    const xlsx = await parseImportedDocument(
      makeFile(await xlsxZip.generateAsync({ type: 'uint8array' }), 'data.xlsx')
    );
    expect(xlsx.content).toContain('A1: Produit | B1: 42');
  });
});

describe('OrionStorage validation and recovery', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('validates 32-byte Base64 URL-safe Termux bridge tokens strictly', () => {
    const raw = new Uint8Array(32);
    for (let i = 0; i < 32; i++) raw[i] = i + 1;
    const valid = btoa(String.fromCharCode(...raw))
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');
    expect(valid.length).toBe(43);
    expect(isValidTermuxBridgeToken(valid)).toBe(true);
    expect(isValidTermuxBridgeToken('too-short')).toBe(false);
    expect(isValidTermuxBridgeToken(valid.slice(0, 42) + '=')).toBe(false);
  });

  it('validates SHA-256 hex fingerprints and formats byte sizes', () => {
    expect(isValidSha256Hex('a'.repeat(64))).toBe(true);
    expect(isValidSha256Hex('g'.repeat(64))).toBe(false);
    expect(isValidSha256Hex('abc')).toBe(false);
    expect(formatBytes(null)).toBe('Non disponible');
    expect(formatBytes(512)).toBe('512 o');
    expect(formatBytes(2048)).toBe('2.0 Kio');
    expect(formatBytes(5 * 1024 * 1024)).toBe('5.0 Mio');
  });

  it('recovers gracefully from corrupt localStorage JSON', () => {
    localStorage.setItem('orion.preferences.v1', '{broken-json');
    localStorage.setItem('orion.memory.facts.v1', 'not-array');
    localStorage.setItem('orion.knowledge.items.v1', '{}');
    localStorage.setItem('orion.conversations.history.v1', '{bad');

    expect(loadPreferences().theme).toBe('JARVIS');
    expect(loadMemoryFacts()).toEqual([]);
    expect(loadKnowledgeItems()).toEqual([]);
    expect(loadConversationHistory()).toEqual([]);

    // Non-object JSON like "null" or invalid theme ID
    localStorage.setItem('orion.preferences.v1', 'null');
    expect(loadPreferences().theme).toBe('JARVIS');
    localStorage.setItem('orion.preferences.v1', JSON.stringify({ theme: 'UNKNOWN_THEME' }));
    expect(loadPreferences().theme).toBe('JARVIS');

    savePreferences({ ...loadPreferences(), theme: 'MINIMALISTE' });
    expect(loadPreferences().theme).toBe('MINIMALISTE');
  });

  it('rejects malformed DOCX archives missing word/document.xml', async () => {
    const emptyDocx = new JSZip();
    emptyDocx.file('[Content_Types].xml', '<Types/>');
    await expect(
      parseImportedDocument(
        makeFile(await emptyDocx.generateAsync({ type: 'uint8array' }), 'invalid.docx')
      )
    ).rejects.toThrow(/word\/document\.xml/);
  });

  it('reports real registered capabilities', () => {
    const caps = getRegisteredCapabilities(false);
    expect(caps.length).toBeGreaterThanOrEqual(7);
    const voice = caps.find((c) => c.id === 'voice.speech');
    expect(voice?.granted).toBe(false);
  });
});
