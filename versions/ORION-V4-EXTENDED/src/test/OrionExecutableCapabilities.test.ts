import { describe, expect, it, vi } from 'vitest';
import { OrionApiAdapter } from '../core/OrionApiAdapter';
import { OrionCore } from '../core/OrionCore';
import {
  OrionMasterAgent,
  SPECIALIST_SCIENCE,
  buildAgentPlan,
  createBuiltInSpecialists,
} from '../core/OrionMasterAgent';
import { trySolveDeterministically } from '../core/OrionScienceEngine';
import { OrionReplyState } from '../core/types';

describe('ORION real executable capabilities — Thoth, sequential CORE, 6 pillars & telemetry', () => {
  it('solves real Ohm law and electrical power calculations deterministically', () => {
    const ui = trySolveDeterministically('ohm 12V 2A');
    expect(ui).not.toBeNull();
    expect(ui?.answer).toContain('6 Ω');
    expect(ui?.answer).toContain('24 W');

    const ur = trySolveDeterministically('tension 230V résistance 100Ω');
    expect(ur?.answer).toContain('2,3 A');

    const ri = trySolveDeterministically('résistance 10 ohms courant 3A');
    expect(ri?.answer).toContain('30 V');
    expect(ri?.answer).toContain('90 W');

    const pu = trySolveDeterministically('puissance 60W 12V');
    expect(pu?.answer).toContain('5 A');
  });

  it('converts physical units accurately across length, mass, time, speed, and frequency', () => {
    expect(trySolveDeterministically('2,5 km en m')?.numericValue).toBeCloseTo(2500, 6);
    expect(trySolveDeterministically('1500 g en kg')?.numericValue).toBeCloseTo(1.5, 6);
    expect(trySolveDeterministically('2 h en min')?.numericValue).toBeCloseTo(120, 6);
    expect(trySolveDeterministically('36 km/h en m/s')?.numericValue).toBeCloseTo(10, 6);
    expect(trySolveDeterministically('2.4 GHz en MHz')?.numericValue).toBeCloseTo(2400, 6);
  });

  it('routes deterministic science tasks through SPECIALIST_SCIENCE in coordinated missions', async () => {
    const plan = buildAgentPlan('ohm 12V 2A');
    expect(plan.tasks.some((t) => t.agentId === SPECIALIST_SCIENCE)).toBe(true);

    let capturedKnowledge = '';
    const specialists = createBuiltInSpecialists({
      modelGateway: {
        generate: async (req) => {
          capturedKnowledge = req.knowledge.map((k) => k.content).join('\n');
          return { answer: 'Synthèse validée.', provider: 'mock-local' };
        },
      },
      searchMemory: () => [],
      searchProvider: { id: 'noop', label: 'Noop', search: async () => [] },
    });

    const core = new OrionCore({
      modelGateway: { generate: async () => null },
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider: { id: 'noop', label: 'Noop', search: async () => [] },
      masterAgent: new OrionMasterAgent(specialists),
    });

    const mission = await core.orchestrateRequest('ohm 12V 2A');
    expect(mission.success).toBe(true);
    expect(mission.executionOrder[0]).toBe('compute-science');
    expect(capturedKnowledge).toContain('24 W');
  });

  it('enforces strict sequential execution (1 active + 1 queued) and privacy-safe audit log', async () => {
    let active = 0;
    let maxConcurrent = 0;
    let releaseFirst!: () => void;
    const firstGate = new Promise<void>((resolve) => {
      releaseFirst = resolve;
    });
    let callIndex = 0;

    const core = new OrionCore({
      modelGateway: {
        generate: async (req) => {
          const myIndex = ++callIndex;
          active += 1;
          maxConcurrent = Math.max(maxConcurrent, active);
          if (myIndex === 1) {
            await firstGate;
          } else {
            await new Promise((r) => setTimeout(r, 15));
          }
          active -= 1;
          return { answer: `ok:${req.userMessage}`, provider: 'test-gw' };
        },
      },
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider: { id: 'noop', label: 'Noop', search: async () => [] },
      masterAgent: new OrionMasterAgent({}),
      externalSearchEnabled: () => false,
    });

    const p1 = core.respond('Première demande privée', []);
    const p2 = core.respond('Deuxième demande privée', []);
    const p3 = core.respond('Troisième demande rejetée', []);

    // Wait briefly so p1 enters the gateway and p2 waits behind it
    await new Promise((r) => setTimeout(r, 20));
    releaseFirst();

    const [r1, r2, r3] = await Promise.all([p1, p2, p3]);
    expect(maxConcurrent).toBe(1);
    expect(r1.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(r2.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(r3.state).toBe(OrionReplyState.PROVIDER_ERROR);
    expect(r3.text).toMatch(/en attente/i);

    const log = core.getAuditLog();
    expect(log.some((entry) => entry.outcome === 'BUSY')).toBe(true);
    // Audit entries must never leak raw user prompts
    expect(JSON.stringify(log)).not.toContain('privée');
  });

  it('evaluates the 6 CORE pillars from real runtime state', () => {
    const core = new OrionCore({
      modelGateway: { generate: async () => null },
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider: { id: 'noop', label: 'Noop', search: async () => [] },
      masterAgent: new OrionMasterAgent({}),
    });

    const lowRamPillars = core.getSixPillarsStatus({
      hasBackup: false,
      availableRamMb: 800,
      availableDiskMb: 500,
      personalMemoryEnabled: false,
      externalSearchEnabled: false,
    });
    expect(lowRamPillars).toHaveLength(6);
    expect(lowRamPillars.find((p) => p.id === 'resources')?.healthy).toBe(false);
    expect(lowRamPillars.find((p) => p.id === 'continuity')?.healthy).toBe(false);
    expect(lowRamPillars.find((p) => p.id === 'privacy')?.detail).toContain('désactivée');
  });

  it('parses real Termux /v1/status telemetry cleanly via OrionApiAdapter', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        json: async () => ({
          status: 'ok',
          runtimeId: 'termux-infinix-01',
          coreAuthority: 'ORION-CORE',
          modelReady: true,
          sequentialLock: true,
          sequentialBusy: false,
          memory: { totalMb: 8192, availableMb: 3420 },
          storage: { totalMb: 128000, freeMb: 42000 },
          cpuCores: 8,
        }),
      }))
    );

    const adapter = new OrionApiAdapter({
      baseUrl: 'http://127.0.0.1:8080',
      tokenProvider: () => 'paired-token',
    });
    const res = await adapter.fetchStatus();
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.data.runtimeId).toBe('termux-infinix-01');
      expect(res.data.memory.availableMb).toBe(3420);
      expect(res.data.cpuCores).toBe(8);
    }

    vi.restoreAllMocks();
  });
});
