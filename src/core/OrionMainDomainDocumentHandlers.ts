import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

export interface OrionParsedDocument {
  title: string;
  content: string;
  source: string;
}
export interface OrionDocumentRuntimeAdapter {
  parseFile(file: File): Promise<OrionParsedDocument>;
}

function sourceText(input: Readonly<Record<string, unknown>>): string {
  const text = typeof input.content === 'string' ? input.content : '';
  if (!text.trim()) throw new Error('DOCUMENT_TEXT_REQUIRED');
  if (text.length > 100_000) throw new Error('DOCUMENT_TEXT_TOO_LARGE');
  return text;
}
async function readDocument(input: Readonly<Record<string, unknown>>, adapter?: OrionDocumentRuntimeAdapter): Promise<OrionParsedDocument> {
  if (typeof input.content === 'string' && input.content.trim()) {
    return {
      title: typeof input.title === 'string' ? input.title.slice(0, 240) : 'Document fourni',
      content: sourceText(input),
      source: 'user-provided-text-content',
    };
  }
  const candidate = input.file;
  if (!adapter || !candidate || typeof candidate !== 'object' ||
      typeof (candidate as { arrayBuffer?: unknown }).arrayBuffer !== 'function' ||
      typeof (candidate as { size?: unknown }).size !== 'number' ||
      typeof (candidate as { name?: unknown }).name !== 'string') {
    throw new Error('DOCUMENT_FILE_ADAPTER_OR_FILE_REQUIRED');
  }
  const parsed = await adapter.parseFile(candidate as File);
  if (!parsed || typeof parsed.content !== 'string' || !parsed.content.trim() ||
      typeof parsed.title !== 'string' || typeof parsed.source !== 'string') {
    throw new Error('DOCUMENT_ADAPTER_RETURNED_INVALID_RESULT');
  }
  if (parsed.content.length > 100_000) throw new Error('DOCUMENT_TEXT_TOO_LARGE');
  return { title: parsed.title.slice(0, 240), content: parsed.content, source: parsed.source };
}
function csvCell(value: unknown): string {
  const text = String(value ?? '');
  return '"' + text.replace(/"/g, '""') + '"';
}

export function createOrionMainDomain15Handlers(adapter?: OrionDocumentRuntimeAdapter): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-15:Lecture documentaire': async (input) => {
      const document = await readDocument(input, adapter);
      return {
        title: document.title,
        mediaType: typeof input.mediaType === 'string' ? input.mediaType : 'text/plain',
        characterCount: document.content.length,
        lineCount: document.content.split(/\r?\n/).length,
        preview: document.content.slice(0, 4_000),
        content: document.content,
        source: document.source,
        persistence: 'NONE',
        requiresCoreValidation: true,
      };
    },
    'main-domain-15:Extraction structurée': async (input) => {
      const document = await readDocument(input, adapter);
      const content = document.content;
      if (!Array.isArray(input.fields) || input.fields.length > 100) throw new Error('EXTRACTION_FIELDS_REQUIRED');
      const extracted = (input.fields as unknown[]).map((raw) => {
        if (!raw || typeof raw !== 'object') throw new Error('INVALID_EXTRACTION_FIELD');
        const field = raw as Record<string, unknown>;
        if (typeof field.name !== 'string' || typeof field.marker !== 'string' ||
            !field.marker.trim() || field.marker.length > 300) throw new Error('INVALID_EXTRACTION_FIELD');
        const start = content.toLocaleLowerCase().indexOf(field.marker.toLocaleLowerCase());
        const valueStart = start < 0 ? -1 : start + field.marker.length;
        const endMarker = typeof field.endMarker === 'string' ? field.endMarker : '';
        const end = valueStart < 0 ? -1 : endMarker
          ? content.toLocaleLowerCase().indexOf(endMarker.toLocaleLowerCase(), valueStart)
          : content.indexOf('\n', valueStart);
        const value = start < 0 ? null : content.slice(valueStart, end < 0 ? content.length : end).trim();
        return { name: field.name.slice(0, 120), value: value || null, found: Boolean(value) };
      });
      return { title: document.title, extracted, method: 'user-supplied-literal-markers', source: document.source, persistence: 'NONE', requiresCoreValidation: true };
    },
    'main-domain-15:Conversion et génération de documents': (input) => {
      const format = input.format;
      if (format !== 'markdown' && format !== 'txt' && format !== 'csv' && format !== 'json') {
        throw new Error('DOCUMENT_FORMAT_NOT_SUPPORTED_BY_CORE_TEXT_ADAPTER');
      }
      if (format === 'csv') {
        if (!Array.isArray(input.rows) || input.rows.length > 10_000) throw new Error('CSV_ROWS_REQUIRED');
        const rows = input.rows as unknown[];
        const serialized = rows.map((row) => {
          if (Array.isArray(row)) return row.map(csvCell).join(',');
          if (row && typeof row === 'object') return Object.values(row as Record<string, unknown>).map(csvCell).join(',');
          return csvCell(row);
        }).join('\n');
        return { format, content: serialized, mediaType: 'text/csv', generated: true, persistence: 'NONE', requiresCoreValidation: true };
      }
      if (format === 'json') {
        const value = input.data;
        return { format, content: JSON.stringify(value, null, 2), mediaType: 'application/json', generated: true, persistence: 'NONE', requiresCoreValidation: true };
      }
      const content = typeof input.content === 'string' ? input.content : '';
      if (!content.trim()) throw new Error('DOCUMENT_CONTENT_REQUIRED');
      return { format, content, mediaType: format === 'markdown' ? 'text/markdown' : 'text/plain', generated: true, persistence: 'NONE', requiresCoreValidation: true };
    },
  };
}
