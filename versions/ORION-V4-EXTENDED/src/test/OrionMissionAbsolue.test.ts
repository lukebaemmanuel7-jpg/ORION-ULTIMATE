import { describe, expect, it, vi } from 'vitest';
import { ORION_IDENTITY, ORION_MOTTO, OrionCore } from '../core/OrionCore';
import {
  exportEncryptedDataArchive,
  importEncryptedDataArchive,
} from '../core/OrionDataBackup';
import { OrionMasterAgent } from '../core/OrionMasterAgent';
import {
  computeStatistics,
  evaluateArithmetic,
  trySolveDeterministically,
} from '../core/OrionScienceEngine';
import { OrionTaskManager } from '../core/OrionTaskManager';
import { OrionAgentTaskState, OrionReplyState } from '../core/types';

describe('OrionScienceEngine (calcul déterministe Thoth sans LLM)', () => {
  it('évalue des expressions arithmétiques complexes avec priorité et rejette la division par zéro', () => {
    expect(evaluateArithmetic('(12 + 8) * 3 - 4^2')).toBe(44);
    expect(evaluateArithmetic('-5 + 12,5')).toBeCloseTo(7.5);
    expect(() => evaluateArithmetic('10 / 0')).toThrow();
    expect(() => evaluateArithmetic('alert(1)')).toThrow();
  });

  it('calcule correctement les statistiques descriptives', () => {
    const stats = computeStatistics([10, 14, 18, 20]);
    expect(stats.count).toBe(4);
    expect(stats.sum).toBe(62);
    expect(stats.mean).toBeCloseTo(15.5);
    expect(stats.median).toBeCloseTo(16);
    expect(stats.min).toBe(10);
    expect(stats.max).toBe(20);
  });

  it('résout les conversions d’unités et passe par CORE sans appeler le LLM ni la recherche externe', async () => {
    expect(trySolveDeterministically('100°C en °F')?.numericValue).toBeCloseTo(212);
    expect(trySolveDeterministically('2 Go en Mo')?.numericValue).toBeCloseTo(2048);

    const modelSpy = vi.fn();
    const searchSpy = vi.fn();
    const core = new OrionCore({
      modelGateway: { generate: modelSpy },
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider: { id: 'mock', label: 'Mock', search: searchSpy },
      masterAgent: new OrionMasterAgent({}),
    });

    const reply = await core.respond('Calcule (15 + 5) * 4', []);
    expect(reply.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(reply.provider).toBe('orion-thoth-deterministic');
    expect(reply.text).toContain('80');
    expect(modelSpy).not.toHaveBeenCalled();
    expect(searchSpy).not.toHaveBeenCalled();
  });

  it('expose l’identité et la devise canoniques ORION dans OrionCore', () => {
    expect(ORION_IDENTITY).toBe('Omniscient Responsive Information & Operations Network');
    expect(ORION_MOTTO).toBe('Comprendre. Anticiper. Analyser. Agir.');
  });
});

describe('OrionTaskManager & sauvegarde ORIONBK1 des tâches personnelles', () => {
  it('gère priorités, statuts, retards et suppression séparément des missions techniques', () => {
    const manager = new OrionTaskManager();
    const low = manager.add({ title: 'Tâche basse', priority: 'low' });
    const high = manager.add({
      title: 'Tâche urgente en retard',
      priority: 'high',
      dueAtMillis: Date.now() - 86_400_000,
      reminderLabel: 'Hier',
    });

    expect(manager.snapshot()[0].id).toBe(high.id);
    expect(manager.stats().overdue).toBe(1);

    manager.setStatus(high.id, 'completed');
    expect(manager.stats().completed).toBe(1);
    expect(manager.stats().overdue).toBe(0);
    expect(manager.remove(low.id)).toBe(true);
    expect(manager.stats().total).toBe(1);
  });

  it('exporte et restaure les tâches personnelles dans une archive ORIONBK1 chiffrée', async () => {
    const manager = new OrionTaskManager();
    manager.add({ title: 'Tester PWA sur Infinix', priority: 'high', reminderLabel: 'Soir' });

    const archive = await exportEncryptedDataArchive(
      {
        memories: [],
        knowledge: [],
        history: [],
        tasks: manager.snapshot(),
      },
      'MotDePasseFort2026!'
    );

    const restored = await importEncryptedDataArchive(
      archive,
      'MotDePasseFort2026!',
      { memories: [], knowledge: [], history: [], tasks: [] },
      'REPLACE_EXISTING'
    );

    expect(restored.payload.tasks).toHaveLength(1);
    expect(restored.payload.tasks?.[0].title).toBe('Tester PWA sur Infinix');
  });
});

describe('OrionMasterAgent (annulation propre via AbortSignal)', () => {
  it('annule immédiatement une mission pré-annulée et interrompt entre deux tâches séquentielles', async () => {
    const executed: string[] = [];
    const controller = new AbortController();

    const agent = new OrionMasterAgent({
      worker: async ({ task }) => {
        executed.push(task.id);
        if (task.id === 't1') controller.abort();
        return { success: true, content: `done:${task.id}` };
      },
    });

    const abortedPre = new AbortController();
    abortedPre.abort();
    const preResult = await agent.execute(
      'mission annulée avant départ',
      { tasks: [{ id: 't0', agentId: 'worker', instruction: 'Test' }] },
      { signal: abortedPre.signal }
    );
    expect(preResult.success).toBe(false);
    expect(preResult.errorCode).toBe('cancelled');

    const midResult = await agent.execute(
      'mission interrompue',
      {
        tasks: [
          { id: 't1', agentId: 'worker', instruction: 'Étape 1' },
          { id: 't2', agentId: 'worker', instruction: 'Étape 2' },
        ],
      },
      { signal: controller.signal }
    );

    expect(executed).toEqual(['t1']);
    expect(midResult.success).toBe(false);
    expect(midResult.errorCode).toBe('cancelled');
    expect(midResult.taskResults['t2']?.state).toBe(OrionAgentTaskState.SKIPPED);
    expect(midResult.taskResults['t2']?.errorCode).toBe('cancelled');
  });
});
