import { describe, expect, it, vi } from 'vitest';
import JSZip from 'jszip';
import { isAllowedSecureEndpoint } from '../core/OrionApiAdapter';
import {
  encryptOrionBackup,
  importEncryptedDataArchive,
} from '../core/OrionDataBackup';
import { OrionIntelligentMemory } from '../core/OrionIntelligentMemory';
import { OrionMasterAgent } from '../core/OrionMasterAgent';
import { OrionUnifiedSearchEngine } from '../core/OrionUnifiedSearchEngine';
import {
  OrionAgentTaskState,
  OrionMemoryFact,
  OrionMemoryRelation,
  OrionSearchProvider,
} from '../core/types';

describe('MISSION 1 — Audit & Regression Suite', () => {
  it('isolates personal and mission scopes for duplicates, contradictions, and filtered search', () => {
    const memory = new OrionIntelligentMemory();
    const p1 = memory.remember({
      subject: 'Mode réseau',
      predicate: 'statut',
      value: 'actif',
      content: 'Mode réseau actif côté personnel.',
      source: 'user:personal',
      scope: 'personal',
    });
    expect(p1.relation).toBe(OrionMemoryRelation.NEW);

    // Same subject/predicate/opposite value in mission scope must NOT conflict with personal scope
    const m1 = memory.remember({
      subject: 'Mode réseau',
      predicate: 'statut',
      value: 'inactif',
      content: 'Mode réseau inactif pour la mission.',
      source: 'user:mission',
      scope: 'mission',
    });
    expect(m1.relation).toBe(OrionMemoryRelation.NEW);
    expect(memory.conflicts()).toHaveLength(0);

    // Same subject/predicate/opposite value in personal scope MUST conflict
    const p2 = memory.remember({
      subject: 'Mode réseau',
      predicate: 'statut',
      value: 'inactif',
      content: 'Mode réseau désactivé côté personnel.',
      source: 'user:personal',
      scope: 'personal',
    });
    expect(p2.relation).toBe(OrionMemoryRelation.CONTRADICTION);
    expect(memory.conflicts({ scopes: ['personal'] })).toHaveLength(1);
    expect(memory.conflicts({ scopes: ['mission'] })).toHaveLength(0);

    // When personal memory is paused, filtered search returns ONLY mission facts
    const missionOnly = memory.search('Mode réseau', 10, { scopes: ['mission'] });
    expect(missionOnly).toHaveLength(1);
    expect(missionOnly[0].fact.scope).toBe('mission');
  });

  it('sanitizes malformed restored memory facts without crashing during search', () => {
    const memory = new OrionIntelligentMemory();
    const malformed = [
      {
        id: 'legacy-1',
        subject: 'Infinix',
        predicate: 'RAM',
        content: '4 Go de RAM disponible',
      } as unknown as OrionMemoryFact,
    ];
    memory.restore(malformed);
    const hits = memory.search('Infinix RAM', 5);
    expect(hits).toHaveLength(1);
    expect(hits[0].fact.tags).toEqual([]);
    expect(hits[0].fact.scope).toBeUndefined();
    expect(memory.search('Infinix RAM', 5, { scopes: ['personal'] })).toHaveLength(1);
    expect(memory.search('Infinix RAM', 5, { scopes: ['mission'] })).toHaveLength(0);
    expect(hits[0].fact.source).toBe('restored');
  });

  it('validates HTTPS and loopback HTTP endpoints via shared isAllowedSecureEndpoint helper', () => {
    expect(isAllowedSecureEndpoint('https://orion.example.org/v1/sync')).toBe(true);
    expect(isAllowedSecureEndpoint('http://localhost:8080')).toBe(true);
    expect(isAllowedSecureEndpoint('http://127.0.0.1:8002/v1/sync')).toBe(true);
    expect(isAllowedSecureEndpoint('http://[::1]:8080/health')).toBe(true);
    expect(isAllowedSecureEndpoint('http://192.168.1.42:8080')).toBe(false);
    expect(isAllowedSecureEndpoint('http://example.com/v1/sync')).toBe(false);
    expect(isAllowedSecureEndpoint('ftp://localhost:21')).toBe(false);
    expect(isAllowedSecureEndpoint('not-a-url')).toBe(false);
  });

  it('propagates AbortSignal into running MasterAgent specialists and stops retries immediately', async () => {
    const controller = new AbortController();
    let seenSignal: AbortSignal | undefined;
    let attempts = 0;

    const agent = new OrionMasterAgent(
      {
        slow: async (ctx) => {
          attempts++;
          seenSignal = ctx.signal;
          controller.abort();
          return { success: false, content: '', retryable: true };
        },
      },
      { maxAttempts: 3 }
    );

    const result = await agent.execute(
      'Test abort',
      {
        tasks: [{ id: 'step-1', agentId: 'slow', instruction: 'Run once and abort' }],
      },
      { signal: controller.signal }
    );

    expect(seenSignal).toBe(controller.signal);
    expect(attempts).toBe(1);
    expect(result.success).toBe(false);
    expect(result.taskResults['step-1'].state).toBe(OrionAgentTaskState.FAILED);
  });

  it('respects pre-aborted AbortSignal in OrionUnifiedSearchEngine without calling providers', async () => {
    const searchMock = vi.fn(async () => [
      { title: 'Item', content: 'Body', source: 'https://example.org/a' },
    ]);
    const provider: OrionSearchProvider = {
      id: 'mock',
      label: 'Mock',
      search: searchMock,
    };
    const engine = new OrionUnifiedSearchEngine([provider]);
    const controller = new AbortController();
    controller.abort();

    const hits = await engine.search('astronomie', 5, controller.signal);
    expect(hits).toEqual([]);
    expect(searchMock).not.toHaveBeenCalled();
  });

  it('sanitizes malformed fields in ORIONBK1 backups and rejects non-object preferences', async () => {
    const passphrase = 'orion-audit-passphrase-2026';

    // 1. Valid archive with partial/legacy memory & task records
    const zip = new JSZip();
    zip.file(
      'data/memory/facts.json',
      JSON.stringify([{ id: 'm1', subject: 'Projet', predicate: 'état', content: 'Actif' }])
    );
    zip.file(
      'data/tasks/tasks.json',
      JSON.stringify([{ id: 't1', title: 'Tester Infinix', priority: 'INVALID', status: 'BOGUS' }])
    );
    const encrypted = await encryptOrionBackup(
      await zip.generateAsync({ type: 'uint8array' }),
      passphrase
    );
    const imported = await importEncryptedDataArchive(
      encrypted,
      passphrase,
      { memories: [], knowledge: [], history: [], tasks: [] },
      'REPLACE_EXISTING'
    );
    expect(imported.payload.memories[0].tags).toEqual([]);
    expect(imported.payload.memories[0].scope).toBeUndefined();
    expect(imported.payload.tasks?.[0].priority).toBe('medium');
    expect(imported.payload.tasks?.[0].status).toBe('pending');

    // 2. Corrupted preferences (array instead of object) must throw cleanly
    const badZip = new JSZip();
    badZip.file('data/preferences/settings.json', JSON.stringify(['not', 'an', 'object']));
    const badEncrypted = await encryptOrionBackup(
      await badZip.generateAsync({ type: 'uint8array' }),
      passphrase
    );
    await expect(
      importEncryptedDataArchive(
        badEncrypted,
        passphrase,
        { memories: [], knowledge: [], history: [] },
        'REPLACE_EXISTING'
      )
    ).rejects.toThrow(/settings\.json/);
  });
});
