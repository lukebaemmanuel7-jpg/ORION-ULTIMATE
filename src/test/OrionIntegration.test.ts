import { describe, expect, it } from 'vitest';
import { OrionCore, OrionModelGatewayRouter, extractExplicitMemoryText } from '../core/OrionCore';
import { OrionIntelligentMemory } from '../core/OrionIntelligentMemory';
import { OrionMasterAgent, createBuiltInSpecialists } from '../core/OrionMasterAgent';
import { OrionUnifiedSearchEngine } from '../core/OrionUnifiedSearchEngine';
import { exportEncryptedDataArchive, importEncryptedDataArchive } from '../core/OrionDataBackup';
import { OrionKnowledgeItem, OrionReplyState, OrionTurnRole } from '../core/types';

describe('ORION end-to-end integration', () => {
  it('connects memory capture, Master Agent orchestration, search caching, failover, and encrypted backup/restore', async () => {
    const memory = new OrionIntelligentMemory();
    const knowledge: OrionKnowledgeItem[] = [];

    const searchProvider = {
      id: 'wiki-mock',
      label: 'Wiki Mock',
      search: async (query: string) => [
        {
          title: `Article sur ${query}`,
          content: 'Synthèse documentaire vérifiée sur Orion.',
          source: 'https://fr.wikipedia.org/wiki/Orion_(constellation)',
        },
      ],
    };
    const searchEngine = new OrionUnifiedSearchEngine([searchProvider]);

    const router = new OrionModelGatewayRouter([
      {
        id: 'termux-qwen-local',
        label: 'Qwen Local (offline)',
        gateway: {
          generate: async () => null, // simulates Termux server not running
        },
        requirements: {
          minimumAvailableRamBytes: 0,
          minimumAvailableStorageBytes: 0,
          minimumCpuCores: 1,
          requiresNetwork: false,
          localOnly: true,
          preferred: true,
        },
      },
      {
        id: 'fallback-synth',
        label: 'Synthèse de test',
        gateway: {
          generate: async (req) => ({
            answer: `Réponse basée sur ${req.memories.length} mémoire(s) et ${req.knowledge.length} connaissance(s).`,
            provider: 'fallback-synth',
          }),
        },
        requirements: {
          minimumAvailableRamBytes: 0,
          minimumAvailableStorageBytes: 0,
          minimumCpuCores: 1,
          requiresNetwork: false,
          localOnly: false,
          preferred: false,
        },
      },
    ]);

    const searchMemory = (q: string, limit: number) =>
      memory.search(q, limit).map((hit) => ({
        title: `${hit.fact.subject} — ${hit.fact.predicate}`,
        content: hit.fact.content,
        source: hit.fact.source,
      }));

    const searchLocalKnowledge = (q: string, limit: number) =>
      knowledge
        .filter((k) => `${k.title} ${k.content}`.toLowerCase().includes(q.toLowerCase().split(' ')[0]))
        .slice(0, limit);

    const saveKnowledge = (item: OrionKnowledgeItem) => {
      if (knowledge.some((k) => k.source === item.source)) return false;
      knowledge.push(item);
      return true;
    };

    const masterAgent = new OrionMasterAgent(
      createBuiltInSpecialists({
        modelGateway: router,
        searchMemory,
        searchProvider: searchEngine,
      })
    );

    const core = new OrionCore({
      modelGateway: router,
      searchMemory,
      searchLocalKnowledge,
      saveKnowledge,
      searchProvider: searchEngine,
      masterAgent,
      allowRetrievedKnowledgePersistence: () => true,
    });

    // 1. Explicit memory capture
    const captured = extractExplicitMemoryText('Mémorise que mon téléphone principal est un Infinix');
    expect(captured).toBe('mon téléphone principal est un Infinix');
    memory.remember({
      subject: 'Utilisateur',
      predicate: 'information déclarée',
      value: captured!,
      content: captured!,
      source: 'conversation:user-explicit',
      confidence: 0.95,
      tags: ['utilisateur'],
    });

    // 2. Chat request uses memory + search + router failover
    const reply = await core.respond('Parle-moi de mon téléphone Infinix', [
      { role: OrionTurnRole.USER, content: 'Bonjour' },
    ]);
    expect(reply.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(reply.provider).toBe('fallback-synth');
    expect(reply.text).toContain('1 mémoire(s)');
    expect(knowledge.length).toBe(1);

    // 3. Master Agent orchestrates memory + web search + synthesis
    const planResult = await core.orchestrateRequest(
      'Recherche sur le web Orion et rappelle-moi ma mémoire Infinix'
    );
    expect(planResult.success).toBe(true);
    expect(planResult.executionOrder).toContain('retrieve-memory');
    expect(planResult.executionOrder).toContain('research-web');
    expect(planResult.executionOrder).toContain('synthesize-response');

    // 4. Full encrypted backup & restore into fresh state
    const passphrase = 'integration-backup-key-2026';
    const archive = await exportEncryptedDataArchive(
      {
        memories: memory.snapshot(),
        knowledge,
        history: ['MOI: Bonjour', `ORION: ${reply.text}`],
        preferences: { theme: 'JARVIS' },
      },
      passphrase
    );

    const restored = await importEncryptedDataArchive(
      archive,
      passphrase,
      { memories: [], knowledge: [], history: [] },
      'REJECT_EXISTING'
    );
    expect(restored.importedFiles).toBe(4);
    expect(restored.payload.memories.length).toBe(1);
    expect(restored.payload.knowledge.length).toBe(1);
    expect(restored.payload.history.length).toBe(2);
  });
});
