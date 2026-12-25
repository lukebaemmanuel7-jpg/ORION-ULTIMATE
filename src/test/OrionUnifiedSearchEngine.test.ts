import { describe, expect, it } from 'vitest';
import { OrionUnifiedSearchEngine } from '../core/OrionUnifiedSearchEngine';
import type { OrionKnowledgeItem, OrionSearchProvider } from '../core/types';

class StaticSearchProvider implements OrionSearchProvider {
  readonly id = 'static-test';
  readonly label = 'Static test provider';

  constructor(private readonly items: OrionKnowledgeItem[]) {}

  async search(): Promise<OrionKnowledgeItem[]> {
    return this.items;
  }
}

describe('OrionUnifiedSearchEngine relevance and provenance', () => {
  it('matches French accents without returning unrelated zero-score results', async () => {
    const provider = new StaticSearchProvider([
      {
        title: 'Énergie solaire',
        content: 'Production électrique à partir du rayonnement solaire.',
        source: 'https://example.org/energie',
      },
      {
        title: 'Histoire maritime',
        content: 'Navigation et commerce au Moyen Âge.',
        source: 'https://example.net/histoire',
      },
    ]);
    const engine = new OrionUnifiedSearchEngine([provider]);

    const results = await engine.search('energie solaire', 5);

    expect(results).toHaveLength(1);
    expect(results[0].title).toBe('Énergie solaire');
  });

  it('deduplicates tracking variants and rejects credential-bearing source URLs', async () => {
    const provider = new StaticSearchProvider([
      {
        title: 'Réseaux mobiles',
        content: 'Étude des réseaux mobiles.',
        source: 'https://example.org/reseaux?utm_source=mail#section',
      },
      {
        title: 'Réseaux mobiles — copie',
        content: 'Étude des réseaux mobiles.',
        source: 'https://example.org/reseaux?utm_campaign=launch',
      },
      {
        title: 'Réseaux mobiles — URL non fiable',
        content: 'Étude des réseaux mobiles.',
        source: 'https://user:secret@example.org/reseaux',
      },
    ]);
    const engine = new OrionUnifiedSearchEngine([provider]);

    const results = await engine.search('réseaux mobiles', 5);

    expect(results).toHaveLength(1);
    expect(results[0].title).toBe('Réseaux mobiles');
  });
});
