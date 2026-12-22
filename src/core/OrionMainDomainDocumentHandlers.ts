import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

function sourceText(input: Readonly<Record<string, unknown>>): string {
  const text = typeof input.content === 'string' ? input.content : '';
  if (!text.trim()) throw new Error('DOCUMENT_TEXT_REQUIRED');
  if (text.length > 100_000) throw new Error('DOCUMENT_TEXT_TOO_LARGE');
  return text;
}
function csvCell(value: unknown): string {
  const text = String(value ?? '');
  return '"' + text.replace(/"/g, '""') + '"';
}

export function createOrionMainDomain15Handlers(): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-15:Lecture documentaire': (input) => {
      const content = sourceText(input);
      return {
        title: typeof input.title === 'string' ? input.title.slice(0, 240) : 'Document fourni',
        mediaType: typeof input.mediaType === 'string' ? input.mediaType : 'text/plain',
        characterCount: content.length,
        lineCount: content.split(/\r?\n/).length,
        preview: content.slice(0, 4_000),
        source: 'user-provided-text-content',
        persistence: 'NONE',
        requiresCoreValidation: true,
      };
    },
    'main-domain-15:Extraction structurée': (input) => {
      const content = sourceText(input);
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
          : content.indexOf('\\n', valueStart);
        const value = start < 0 ? null : content.slice(valueStart, end < 0 ? content.length : end).trim();
        return { name: field.name.slice(0, 120), value: value || null, found: Boolean(value) };
      });
      return { extracted, method: 'user-supplied-literal-markers', source: 'user-provided-text-content', persistence: 'NONE', requiresCoreValidation: true };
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
