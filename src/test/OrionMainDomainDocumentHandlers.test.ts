import { describe, expect, it } from 'vitest';
import { createOrionMainDomain15Handlers } from '../core/OrionMainDomainDocumentHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 15 — document processing', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[14];
  const handlers = createOrionMainDomain15Handlers();
  const context = { taskId: 'document-test', requestedBy: 'core' as const };

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('reads supplied text without persisting it', async () => {
    const output = await handlers['main-domain-15:Lecture documentaire'](
      { title: 'Note', content: 'Ligne 1\nLigne 2' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ characterCount: 15, lineCount: 2, persistence: 'NONE' });
  });

  it('parses a user-selected Office file through the injected local parser', async () => {
    const file = { name: 'note.docx', size: 128, arrayBuffer: async () => new ArrayBuffer(0) } as File;
    const fileHandlers = createOrionMainDomain15Handlers({
      parseFile: async () => ({ title: 'note.docx', content: 'Texte extrait', source: 'document-local-import:docx' }),
    });
    const output = await fileHandlers['main-domain-15:Lecture documentaire']({ file }, context, domain) as Record<string, unknown>;
    expect(output).toMatchObject({ title: 'note.docx', preview: 'Texte extrait', source: 'document-local-import:docx' });
  });

  it('extracts structured fields from explicit patterns', async () => {
    const output = await handlers['main-domain-15:Extraction structurée'](
      { content: 'Référence: ABC-123', fields: [{ name: 'reference', marker: 'Référence:' }] },
      context, domain,
    ) as { extracted: Array<{ name: string; value: string }> };
    expect(output.extracted[0]).toMatchObject({ name: 'reference', value: 'ABC-123' });
  });

  it('generates CSV with escaped values and rejects unsupported formats', () => {
    const output = handlers['main-domain-15:Conversion et génération de documents'](
      { format: 'csv', rows: [['nom', 'note'], ['A "B"', 12]] }, context, domain,
    ) as { content: string; mediaType: string };
    expect(output.content).toContain('"A ""B"""');
    expect(output.mediaType).toBe('text/csv');
    expect(() => handlers['main-domain-15:Conversion et génération de documents'](
      { format: 'pdf', content: 'test' }, context, domain,
    )).toThrow('DOCUMENT_FORMAT_NOT_SUPPORTED_BY_CORE_TEXT_ADAPTER');
  });
});
