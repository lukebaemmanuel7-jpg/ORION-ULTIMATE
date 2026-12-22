import { afterEach, describe, expect, it, vi } from 'vitest';
import { OrionApiAdapter } from '../core/OrionApiAdapter';
import { OrionCore } from '../core/OrionCore';
import { OrionIntelligentMemory } from '../core/OrionIntelligentMemory';
import { OrionMasterAgent } from '../core/OrionMasterAgent';
import { chunkDocument, searchDocumentPassages } from '../core/OrionRagIndex';
import {
  DEFAULT_PREFERENCES,
  getRegisteredCapabilities,
  loadPreferences,
} from '../core/OrionStorage';
import {
  OrionMemoryFact,
  OrionSearchProvider,
  OrionSpecialistAgent,
  OrionTurnRole,
} from '../core/types';

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

describe('OrionApiAdapter (contrat typé & sécurité loopback)', () => {
  it('refuse une URL HTTP non-loopback afin de ne jamais fuiter le jeton Bearer', async () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal('fetch', fetchSpy);

    const adapter = new OrionApiAdapter({
      baseUrl: 'http://evil.example:8080',
      tokenProvider: () => 'secret-token',
    });
    const result = await adapter.checkHealth();

    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.errorCode).toBe('INVALID_BASE_URL');
      expect(result.retryable).toBe(false);
    }
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it('envoie Authorization: Bearer sur localhost et normalise la réponse /health', async () => {
    const fetchSpy = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ status: 'ok', modelReady: true, runtimeId: 'rt-1' }),
    });
    vi.stubGlobal('fetch', fetchSpy);

    const adapter = new OrionApiAdapter({
      baseUrl: 'http://localhost:8080/',
      tokenProvider: () => 'my-bearer-token',
    });
    const result = await adapter.checkHealth();

    expect(fetchSpy).toHaveBeenCalledTimes(1);
    const [, init] = fetchSpy.mock.calls[0];
    expect(init.headers['Authorization']).toBe('Bearer my-bearer-token');
    expect(result).toEqual({
      ok: true,
      status: 200,
      data: { status: 'ok', modelReady: true, runtimeId: 'rt-1' },
    });
  });

  it('mappe proprement HTTP 401, HTTP 403, HTTP 500, JSON invalide et timeout', async () => {
    const adapter = new OrionApiAdapter({ baseUrl: 'http://127.0.0.1:8080' });

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 401 }));
    let res = await adapter.checkHealth();
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.errorCode).toBe('UNAUTHORIZED');
      expect(res.retryable).toBe(false);
    }

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 403 }));
    res = await adapter.checkHealth();
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.errorCode).toBe('FORBIDDEN');
    }

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }));
    res = await adapter.checkHealth();
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.errorCode).toBe('HTTP_ERROR');
      expect(res.retryable).toBe(true);
    }

    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        json: async () => {
          throw new SyntaxError('invalid json');
        },
      })
    );
    res = await adapter.checkHealth();
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.errorCode).toBe('INVALID_RESPONSE');
    }

    const abortErr = new Error('aborted');
    abortErr.name = 'AbortError';
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(abortErr));
    res = await adapter.checkHealth();
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.errorCode).toBe('TIMEOUT');
      expect(res.retryable).toBe(true);
    }
  });

  it('valide la structure OpenAI-compatible de generateChat', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        json: async () => ({
          model: 'qwen2.5-1.5b',
          choices: [{ message: { content: 'Bonjour depuis Qwen local.' } }],
        }),
      })
    );

    const adapter = new OrionApiAdapter({ baseUrl: 'https://orion.local' });
    const res = await adapter.generateChat({
      userMessage: 'Bonjour',
      conversation: [{ role: OrionTurnRole.USER, content: 'Test' }],
      memories: [],
      knowledge: [],
    });

    expect(res).toEqual({
      ok: true,
      status: 200,
      data: {
        answer: 'Bonjour depuis Qwen local.',
        provider: 'termux-qwen-local',
        model: 'qwen2.5-1.5b',
      },
    });
  });

  it('rejette une réponse generateChat sans contenu texte exploitable', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        json: async () => ({ choices: [{ message: { content: '   ' } }] }),
      })
    );

    const adapter = new OrionApiAdapter();
    const res = await adapter.generateChat({
      userMessage: 'Test',
      conversation: [],
      memories: [],
      knowledge: [],
    });
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.errorCode).toBe('INVALID_RESPONSE');
    }
  });
});

describe('OrionRagIndex (RAG documentaire déterministe & traçable)', () => {
  const longText = [
    'Introduction générale sur la maintenance préventive des serveurs locaux.',
    'Le système ORION conserve ses documents dans un espace dédié et respecte la confidentialité.',
    'La sauvegarde chiffrée ORIONBK1 repose sur PBKDF2-SHA256 avec deux cent dix mille itérations et AES-256-GCM.',
    'En cas de coupure réseau, le mode hors ligne maintient la lecture locale des notes et de la mémoire structurée.',
    'Les mises à jour du manifeste PWA doivent être vérifiées après chaque compilation.',
    'Section technique complémentaire sur le matériel mobile : un Infinix dispose de ressources RAM limitées.',
    'Il faut donc exécuter les tâches lourdes de manière séquentielle afin de préserver la stabilité thermique et mémoire.',
  ].join(' ');

  it('découpe un document long en chunks avec chevauchement et offsets cohérents', () => {
    const chunks = chunkDocument(
      { title: 'Guide ORION', content: longText, source: 'file:guide.md' },
      { chunkSize: 220, overlap: 40 }
    );
    expect(chunks.length).toBeGreaterThan(2);
    expect(chunks[0].startOffset).toBe(0);
    expect(chunks[0].endOffset).toBeGreaterThan(100);
    expect(chunks[1].startOffset).toBeLessThan(chunks[0].endOffset);
  });

  it('retrouve le bon extrait sans accents et annote la provenance sur un document multi-chunks', () => {
    const hits = searchDocumentPassages(
      [
        { title: 'Manuel Architecture', content: longText, source: 'file:manuel.md' },
        { title: 'Vide', content: '   ', source: 'file:vide.txt' },
      ],
      'materiel mobile sequentielle thermique',
      3
    );

    expect(hits).toHaveLength(1);
    expect(hits[0].source).toBe('file:manuel.md');
    expect(hits[0].title).toMatch(/\[extrait #\d+, car\. \d+–\d+\]/);
    expect(hits[0].content.toLowerCase()).toContain('séquentielle');
  });
});

describe('OrionMasterAgent (exécution séquentielle par défaut)', () => {
  function makeTimedSpecialist(events: string[], delayMs: number): OrionSpecialistAgent {
    return async ({ task }) => {
      events.push(`start:${task.id}`);
      await new Promise((resolve) => setTimeout(resolve, delayMs));
      events.push(`end:${task.id}`);
      return {
        success: true,
        content: `ok:${task.id}`,
      };
    };
  }

  it('exécute les tâches prêtes strictement séquentiellement par défaut (maxParallelism = 1)', async () => {
    const events: string[] = [];
    const agent = new OrionMasterAgent({
      worker: makeTimedSpecialist(events, 20),
    });

    const result = await agent.execute('double tâche séquentielle', {
      tasks: [
        { id: 't1', agentId: 'worker', instruction: 'Tâche 1' },
        { id: 't2', agentId: 'worker', instruction: 'Tâche 2' },
      ],
    });
    expect(result.success).toBe(true);
    expect(events).toEqual(['start:t1', 'end:t1', 'start:t2', 'end:t2']);
  });

  it('maintient une exécution strictement séquentielle même si maxParallelism > 1 est demandé', async () => {
    const events: string[] = [];
    const agent = new OrionMasterAgent(
      { worker: makeTimedSpecialist(events, 30) },
      { maxParallelism: 2 }
    );

    const result = await agent.execute('double tâche parallèle', {
      tasks: [
        { id: 't1', agentId: 'worker', instruction: 'Tâche 1' },
        { id: 't2', agentId: 'worker', instruction: 'Tâche 2' },
      ],
    });
    expect(result.success).toBe(true);
    expect(events).toEqual(['start:t1', 'end:t1', 'start:t2', 'end:t2']);
  });
});

describe('Portées mémoire & garde-fou de consentement externe', () => {
  it('enregistre personal par défaut, mission explicitement, et préserve la compatibilité des faits hérités', () => {
    const memory = new OrionIntelligentMemory();
    const p = memory.remember({
      subject: 'Utilisateur',
      predicate: 'ville',
      value: 'Lyon',
      content: 'Habite à Lyon',
      source: 'manual:user',
    });
    const m = memory.remember({
      subject: 'Mission',
      predicate: 'objectif',
      value: 'Audit PWA',
      content: 'Valider le mode hors ligne',
      source: 'manual:mission',
      scope: 'mission',
    });

    expect(p.storedFact.scope).toBe('personal');
    expect(m.storedFact.scope).toBe('mission');

    const legacyFact: OrionMemoryFact = {
      id: 'legacy-1',
      subject: 'Utilisateur',
      predicate: 'langue',
      value: 'français',
      content: 'Parle français',
      source: 'backup:legacy',
      confidence: 0.9,
      createdAtMillis: Date.now(),
      tags: [],
    };
    memory.restore([legacyFact]);
    expect(memory.snapshot()[0].scope).toBeUndefined();
  });

  it('n’appelle jamais le fournisseur de recherche externe lorsque externalSearchEnabled() retourne false', async () => {
    const searchSpy = vi.fn().mockResolvedValue([
      { title: 'Externe', content: 'Résultat distant', source: 'https://fr.wikipedia.org/wiki/Test' },
    ]);
    const provider: OrionSearchProvider = {
      id: 'wiki-mock',
      label: 'Wikipédia Mock',
      search: searchSpy,
    };

    const core = new OrionCore({
      modelGateway: { generate: async () => null },
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider: provider,
      masterAgent: new OrionMasterAgent({}),
      externalSearchEnabled: () => false,
    });

    const reply = await core.respond('Explique la photosynthèse', []);
    expect(searchSpy).not.toHaveBeenCalled();
    expect(reply.references).toHaveLength(0);
  });

  it('sanitise externalSearchEnabled et personalMemoryEnabled dans loadPreferences et reflète le consentement dans les capacités', () => {
    localStorage.setItem(
      'orion.preferences.v1',
      JSON.stringify({
        theme: 'FUTURISTE',
        externalSearchEnabled: 'oui',
        personalMemoryEnabled: 123,
      })
    );

    const prefs = loadPreferences();
    expect(prefs.theme).toBe('FUTURISTE');
    expect(prefs.externalSearchEnabled).toBe(DEFAULT_PREFERENCES.externalSearchEnabled);
    expect(prefs.personalMemoryEnabled).toBe(DEFAULT_PREFERENCES.personalMemoryEnabled);

    const capsDenied = getRegisteredCapabilities(true, false);
    const searchCap = capsDenied.find((c) => c.id === 'search.web');
    expect(searchCap?.granted).toBe(false);
  });
});
