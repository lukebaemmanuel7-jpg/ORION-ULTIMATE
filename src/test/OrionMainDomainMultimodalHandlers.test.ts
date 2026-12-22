import { describe, expect, it } from 'vitest';
import { createOrionMainDomain08Handlers } from '../core/OrionMainDomainMultimodalHandlers';
import { vi } from 'vitest';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

const modalities = [
  { kind: 'text', content: 'Le document mentionne Orion.', provenance: 'user-provided-text', authorized: true },
  { kind: 'image', content: 'Titre: Orion; date: 2026.', provenance: 'core-validated-visual-result', authorized: true },
];

describe('main domain 08 — multimodal interpretation', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[7];
  const modelGateway = { generate: vi.fn(async () => ({ answer: 'Analyse multimodale.', provider: 'qwen-local' })) } as never;
  const handlers = createOrionMainDomain08Handlers(modelGateway);

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('fuses at least two authorized modalities and preserves each provenance', async () => {
    const output = await handlers['main-domain-08:Fusion multimodale'](
      { modalities }, { taskId: 'multi-1', requestedBy: 'core' }, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({
      persistence: 'NONE',
      requiresCoreValidation: true,
      engine: 'qwen-local',
    });
    expect(output.alignedEvidence).toHaveLength(2);
  });

  it('extracts literal cross-modal matches without claiming semantic equivalence', async () => {
    const output = await handlers['main-domain-08:Extraction croisée'](
      { modalities, terms: 'Orion,2026,absent' }, { taskId: 'multi-2', requestedBy: 'core' }, domain,
    ) as { matches: Array<{ term: string; foundIn: unknown[] }>; limitation: string };
    expect(output.matches.map((item) => item.foundIn.length)).toEqual([2, 1, 0]);
    expect(output.limitation).toContain('littérale');
  });

  it('rejects missing authorization, forged provenance labels and single-modality fusion', async () => {
    expect(() => handlers['main-domain-08:Contrôle de provenance'](
      { modalities: [{ ...modalities[0], authorized: false }] },
      { taskId: 'multi-3', requestedBy: 'core' }, domain,
    )).toThrow('MODALITY_NOT_AUTHORIZED');
    expect(() => handlers['main-domain-08:Contrôle de provenance'](
      { modalities: [{ ...modalities[0], provenance: 'unknown-source' }] },
      { taskId: 'multi-4', requestedBy: 'core' }, domain,
    )).toThrow('MODALITY_PROVENANCE_INVALID');
    await expect(handlers['main-domain-08:Fusion multimodale'](
      { modalities: [modalities[0]] },
      { taskId: 'multi-5', requestedBy: 'core' }, domain,
    )).rejects.toThrow('MULTIPLE_MODALITIES_REQUIRED');
  });
});
