import { describe, expect, it } from 'vitest';
import JSZip from 'jszip';
import { parseImportedDocument } from '../core/OrionDocumentParser';

describe('OrionDocumentParser hostile Office XML depth', () => {
  it('extracts deeply nested DOCX text without recursive stack traversal', async () => {
    const zip = new JSZip();
    const nestedRuns = 2500;
    const documentXml =
      '<?xml version="1.0" encoding="UTF-8"?>' +
      '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">' +
      '<w:body><w:p>' +
      '<w:r>'.repeat(nestedRuns) +
      '<w:t>Résultat contrôlé</w:t>' +
      '</w:r>'.repeat(nestedRuns) +
      '</w:p></w:body></w:document>';
    zip.file('word/document.xml', documentXml);
    const blob = await zip.generateAsync({ type: 'blob' });
    const file = new File([blob], 'depth-test.docx', {
      type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    });

    const parsed = await parseImportedDocument(file);

    expect(parsed.content).toBe('Résultat contrôlé');
    expect(parsed.source).toBe('document-local-import:docx');
  });
});
