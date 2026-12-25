import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain01Handlers, createOrionMainDomain02Handlers, createOrionMainDomain03Handlers, createOrionMainDomain04Handlers, createOrionMainDomain05Handlers } from '../core/OrionMainDomainIntelligenceHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';
import type { OrionModelGateway } from '../core/types';

describe('main domain 01 — linguistic capabilities', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[0];
  const context = { taskId: 'test-task', requestedBy: 'core' as const };

  it('provides a handler for every declared domain-01 capability', () => {
    const handlers = createOrionMainDomain01Handlers({
      generate: vi.fn(async () => ({ answer: 'Analyse structurée.', provider: 'mock-qwen' })),
    });
    for (const capability of domain.capabilities) {
      expect(handlers['main-domain-01:' + capability]).toBeTypeOf('function');
    }
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('routes each capability through the language gateway without memory injection', async () => {
    const generate = vi.fn(async (_input: Parameters<OrionModelGateway['generate']>[0]) => ({
      answer: 'Langue : français. Intention : demander une explication.',
      provider: 'mock-qwen',
      model: 'mock-model',
    }));
    const handlers = createOrionMainDomain01Handlers({ generate });
    for (const capability of domain.capabilities) {
      const result = await handlers['main-domain-01:' + capability](
        { message: 'Explique le fonctionnement de CORE.' },
        context,
        domain,
      );
      expect(result).toMatchObject({
        capability,
        languageEngine: 'mock-qwen',
        source: 'current-request-only',
        requiresCoreValidation: true,
      });
    }
    expect(generate).toHaveBeenCalledTimes(domain.capabilities.length);
    for (const call of generate.mock.calls) {
      expect(call[0].conversation).toEqual([]);
      expect(call[0].memories).toEqual([]);
      expect(call[0].knowledge).toEqual([]);
    }
  });

  it('provides and executes every reasoning capability of main domain 02', async () => {
    const reasoningDomain = ORION_MAIN_DOMAIN_DEFINITIONS[1];
    const generate = vi.fn(async (_input: Parameters<OrionModelGateway['generate']>[0]) => ({
      answer: 'Démarche structurée avec hypothèses et limites.',
      provider: 'mock-qwen',
      model: 'mock-model',
    }));
    const handlers = createOrionMainDomain02Handlers({ generate });
    expect(Object.keys(handlers)).toHaveLength(reasoningDomain.capabilities.length);
    for (const capability of reasoningDomain.capabilities) {
      const result = await handlers['main-domain-02:' + capability](
        { message: 'Analyser ce problème et justifier les étapes.' },
        context,
        reasoningDomain,
      );
      expect(result).toMatchObject({
        capability,
        reasoningEngine: 'mock-qwen',
        source: 'current-task-input-only',
        requiresCoreValidation: true,
      });
    }
    expect(generate).toHaveBeenCalledTimes(reasoningDomain.capabilities.length);
  });

  it('provides and executes every decision-analysis capability of main domain 03', async () => {
    const decisionDomain = ORION_MAIN_DOMAIN_DEFINITIONS[2];
    const generate = vi.fn(async (_input: Parameters<OrionModelGateway['generate']>[0]) => ({
      answer: 'Comparaison conditionnelle, hypothèses explicites et limites.',
      provider: 'mock-qwen',
      model: 'mock-model',
    }));
    const handlers = createOrionMainDomain03Handlers({ generate });
    expect(Object.keys(handlers)).toHaveLength(decisionDomain.capabilities.length);
    for (const capability of decisionDomain.capabilities) {
      const result = await handlers['main-domain-03:' + capability](
        { message: 'Comparer les options selon les contraintes indiquées.' },
        context,
        decisionDomain,
      );
      expect(result).toMatchObject({
        capability,
        analysisEngine: 'mock-qwen',
        source: 'current-task-input-only',
        decisionAuthority: 'CORE_AND_USER',
        requiresCoreValidation: true,
      });
    }
    expect(generate).toHaveBeenCalledTimes(decisionDomain.capabilities.length);
  });

  it('provides and executes every contextual-intelligence capability of main domain 04', async () => {
    const contextDomain = ORION_MAIN_DOMAIN_DEFINITIONS[3];
    const generate = vi.fn(async (_input: Parameters<OrionModelGateway['generate']>[0]) => ({
      answer: 'Contexte analysé avec incertitudes explicites.',
      provider: 'mock-qwen',
      model: 'mock-model',
    }));
    const handlers = createOrionMainDomain04Handlers({ generate });
    expect(Object.keys(handlers)).toHaveLength(contextDomain.capabilities.length);
    for (const capability of contextDomain.capabilities) {
      const result = await handlers['main-domain-04:' + capability](
        { message: 'Adapter la réponse à cet objectif et relever les contradictions.' },
        context,
        contextDomain,
      );
      expect(result).toMatchObject({
        capability,
        contextEngine: 'mock-qwen',
        source: 'current-task-input-only',
        requiresCoreValidation: true,
      });
    }
    expect(generate).toHaveBeenCalledTimes(contextDomain.capabilities.length);
  });

  it('provides and executes every communication capability of main domain 05', async () => {
    const communicationDomain = ORION_MAIN_DOMAIN_DEFINITIONS[4];
    const generate = vi.fn(async (_input: Parameters<OrionModelGateway['generate']>[0]) => ({
      answer: 'Réponse présentée clairement sans ajout de faits.',
      provider: 'mock-qwen',
      model: 'mock-model',
    }));
    const handlers = createOrionMainDomain05Handlers({ generate });
    expect(Object.keys(handlers)).toHaveLength(communicationDomain.capabilities.length);
    for (const capability of communicationDomain.capabilities) {
      const result = await handlers['main-domain-05:' + capability](
        { message: 'Contenu validé par CORE.', format: 'réponse structurée', tone: 'clair' },
        context,
        communicationDomain,
      );
      expect(result).toMatchObject({
        capability,
        communicationEngine: 'mock-qwen',
        sourcePreserved: true,
        persistence: 'NONE',
        externalAction: 'NONE',
        requiresCoreValidation: true,
      });
    }
    expect(generate).toHaveBeenCalledTimes(communicationDomain.capabilities.length);
    for (const call of generate.mock.calls) {
      expect(call[0].memories).toEqual([]);
      expect(call[0].knowledge).toEqual([]);
    }
  });

  it('rejects missing messages and unavailable language engines', async () => {
    const handlers = createOrionMainDomain01Handlers({
      generate: vi.fn(async () => null),
    });
    await expect(
      handlers['main-domain-01:' + domain.capabilities[0]]({}, context, domain),
    ).rejects.toThrow('MESSAGE_REQUIRED');
    await expect(
      handlers['main-domain-01:' + domain.capabilities[0]](
        { message: 'Bonjour ORION.' }, context, domain,
      ),
    ).rejects.toThrow('LINGUISTIC_ENGINE_UNAVAILABLE');
  });
});
