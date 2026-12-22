import { OrionKnowledgeItem } from './types';

export interface OrionRagChunk {
  id: string;
  documentTitle: string;
  source: string | null;
  chunkIndex: number;
  startOffset: number;
  endOffset: number;
  text: string;
}

export interface OrionRagHit {
  chunk: OrionRagChunk;
  score: number;
}

function normalize(value: string): string {
  return value
    .toLowerCase()
    .normalize('NFD')
    .replace(/\p{Mn}+/gu, '')
    .replace(/[^\p{L}\p{N} ]/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function tokenize(value: string): Set<string> {
  return new Set(
    normalize(value)
      .split(' ')
      .filter((token) => token.length >= 2)
  );
}

/**
 * Deterministic, zero-LLM document chunker with traceable offsets for RAG retrieval.
 */
export function chunkDocument(
  item: OrionKnowledgeItem,
  options?: { chunkSize?: number; overlap?: number; maxChunks?: number }
): OrionRagChunk[] {
  const chunkSize = Math.max(120, options?.chunkSize ?? 480);
  const overlap = Math.max(0, Math.min(chunkSize - 40, options?.overlap ?? 80));
  const maxChunks = Math.max(1, options?.maxChunks ?? 64);

  const text = item.content.trim();
  if (!text) return [];

  const chunks: OrionRagChunk[] = [];
  const step = chunkSize - overlap;
  let start = 0;
  let index = 0;

  while (start < text.length && index < maxChunks) {
    let end = Math.min(text.length, start + chunkSize);
    // Snap forward/backward lightly to a natural boundary when not at the end.
    if (end < text.length) {
      const boundary = Math.max(
        text.lastIndexOf('\n', end),
        text.lastIndexOf('. ', end),
        text.lastIndexOf(' ', end)
      );
      if (boundary > start + Math.floor(chunkSize * 0.6)) {
        end = boundary + 1;
      }
    }

    const slice = text.slice(start, end).trim();
    if (slice.length > 0) {
      chunks.push({
        id: `${item.source ?? item.title}#${index}`,
        documentTitle: item.title,
        source: item.source ?? null,
        chunkIndex: index,
        startOffset: start,
        endOffset: end,
        text: slice,
      });
      index++;
    }

    if (end >= text.length) break;
    start = Math.max(end - overlap, start + Math.floor(step * 0.5));
  }

  return chunks;
}

/**
 * Traceable lexical passage retrieval across local documents without external API calls.
 */
export function searchDocumentPassages(
  documents: OrionKnowledgeItem[],
  query: string,
  limit = 5
): OrionKnowledgeItem[] {
  if (limit <= 0 || !query.trim() || documents.length === 0) return [];
  const qTokens = tokenize(query);
  if (qTokens.size === 0) return [];

  const hits: Array<OrionRagHit & { totalChunks: number }> = [];

  for (const doc of documents) {
    const titleTokens = tokenize(doc.title);
    const chunks = chunkDocument(doc);
    for (const chunk of chunks) {
      const bodyTokens = tokenize(chunk.text);
      let matched = 0;
      let titleMatches = 0;
      for (const token of qTokens) {
        const inTitle = titleTokens.has(token);
        const inBody = bodyTokens.has(token);
        if (inTitle || inBody) matched++;
        if (inTitle) titleMatches++;
      }
      if (matched === 0) continue;
      const score = (matched / qTokens.size) * 0.75 + (titleMatches / qTokens.size) * 0.25;
      hits.push({ chunk, score, totalChunks: chunks.length });
    }
  }

  // Keep the strongest chunk per document first so results stay diverse and traceable.
  const sorted = hits.sort((a, b) => b.score - a.score || a.chunk.chunkIndex - b.chunk.chunkIndex);
  const seenDocs = new Set<string>();
  const results: OrionKnowledgeItem[] = [];

  for (const hit of sorted) {
    const docKey = `${hit.chunk.source ?? ''}|${hit.chunk.documentTitle}`;
    if (seenDocs.has(docKey)) continue;
    seenDocs.add(docKey);
    const provenance =
      hit.totalChunks > 1
        ? ` [extrait #${hit.chunk.chunkIndex + 1}, car. ${hit.chunk.startOffset}–${hit.chunk.endOffset}]`
        : '';
    results.push({
      title: `${hit.chunk.documentTitle}${provenance}`,
      content: hit.chunk.text,
      source: hit.chunk.source,
    });
    if (results.length >= limit) break;
  }

  return results;
}
