import { describe, expect, it, vi } from 'vitest';
import { searchDocumentPassages, searchDocumentPassagesHybrid } from '../core/OrionRagIndex';
import type { OrionKnowledgeItem } from '../core/types';

const documents: OrionKnowledgeItem[] = [
  {
    title: 'Ondes radio',
    content: 'Les ondes radio transportent des informations dans les télécommunications.',
    source: 'https://example.org/radio',
  },
  {
    title: 'Ondes lumineuses',
    content: 'Les ondes lumineuses sont étudiées en optique et en physique.',
    source: 'https://example.org/light',
  },
];

describe('ORION hybrid RAG retrieval', () => {
  it('retains deterministic lexical retrieval when embeddings are unavailable', async () => {
    const lexical = searchDocumentPassages(documents, 'ondes', 2);
    const embed = vi.fn(async () => null);
    const result = await searchDocumentPassagesHybrid(documents, 'ondes', embed, 2);
    expect(result).toEqual(lexical);
    expect(embed).toHaveBeenCalledTimes(1);
  });

  it('uses local semantic vectors to rerank lexical candidates', async () => {
    const embed = vi.fn(async () => [
      [1, 0], // query
      [0, 1], // first lexical candidate: lower semantic match
      [1, 0], // second lexical candidate: higher semantic match
    ]);
    const result = await searchDocumentPassagesHybrid(documents, 'ondes', embed, 2);
    expect(result[0].source).toBe('https://example.org/light');
    expect(result).toHaveLength(2);
  });

  it('falls back to lexical order when vector dimensions are inconsistent', async () => {
    const lexical = searchDocumentPassages(documents, 'ondes', 2);
    const result = await searchDocumentPassagesHybrid(
      documents,
      'ondes',
      async () => [[1, 0], [1], [1, 0, 0]],
      2
    );
    expect(result).toEqual(lexical);
  });

  it('returns no passages for an empty query without calling the embedding service', async () => {
    const embed = vi.fn(async () => null);
    expect(await searchDocumentPassagesHybrid(documents, ' ', embed, 3)).toEqual([]);
    expect(embed).not.toHaveBeenCalled();
  });
});
