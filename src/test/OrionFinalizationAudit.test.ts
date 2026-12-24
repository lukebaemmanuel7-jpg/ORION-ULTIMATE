import { describe, expect, it, vi } from 'vitest';
import { OrionCore, evaluateModelCandidate } from '../core/OrionCore';
import { OrionMasterAgent } from '../core/OrionMasterAgent';
import { OrionMemorySpacesManager } from '../core/OrionMemorySpaces';
import { RESOURCE_THRESHOLDS } from '../core/OrionResourceGuard';
import { trySolveDeterministically } from '../core/OrionScienceEngine';
import { DOMAIN_TO_TRANSVERSAL_GROUP } from '../core/OrionSpecializedDomains';
import type {
  OrionModelGateway,
  OrionRuntimeProfile,
  OrionSearchProvider,
} from '../core/types';

function makeCore(options?: {
  gateway?: OrionModelGateway;
  resourceSnapshotProvider?: () => Record<string, unknown>;
}) {
  const gateway: OrionModelGateway = options?.gateway ?? {
    generate: vi.fn(async () => ({
      answer: 'Réponse test Qwen',
      provider: 'qwen-test',
      model: 'qwen-test',
    })),
  };
  const searchProvider: OrionSearchProvider = {
    id: 'test-search',
    label: 'Test Search',
    search: vi.fn(async () => []),
  };
  const core = new OrionCore({
    modelGateway: gateway,
    searchMemory: () => [],
    searchLocalKnowledge: () => [],
    saveKnowledge: () => true,
    searchProvider,
    masterAgent: new OrionMasterAgent({}),
    resourceSnapshotProvider: options?.resourceSnapshotProvider,
  });
  return { core, gateway };
}

describe('ORION v0.5.0 finalization audit regressions', () => {
  it('enforces strict userApproved === true for verified_fact in OrionMemorySpaces', () => {
    const spaces = new OrionMemorySpacesManager();
    const deniedUndefined = spaces.record('experiential', {
      title: 'Sans approbation explicite',
      content: 'Un fait non validé ne doit pas passer.',
      source: 'unit-test',
      epistemicStatus: 'verified_fact',
    });
    expect(deniedUndefined.ok).toBe(false);

    const deniedFalse = spaces.record('experiential', {
      title: 'Approbation refusée',
      content: 'Explicitement non approuvé.',
      source: 'unit-test',
      epistemicStatus: 'verified_fact',
      userApproved: false,
    });
    expect(deniedFalse.ok).toBe(false);

    const allowed = spaces.record('experiential', {
      title: 'Approbation explicite',
      content: 'Fait confirmé par l’utilisateur.',
      source: 'user:explicit',
      epistemicStatus: 'verified_fact',
      userApproved: true,
    });
    expect(allowed.ok).toBe(true);
  });

  it('computes honest boolean health across all 6 CORE pillars', () => {
    const { core } = makeCore();
    const withoutBackup = core.getSixPillarsStatus();
    expect(withoutBackup.find((p) => p.id === 'continuity')?.healthy).toBe(false);
    expect(withoutBackup.find((p) => p.id === 'security')?.healthy).toBe(true);

    const withBackup = core.getSixPillarsStatus({ hasBackup: true });
    expect(withBackup.find((p) => p.id === 'continuity')?.healthy).toBe(true);

    core.getMemorySpacesManager().setVaultUnlocked(true, true);
    const unlockedVault = core.getSixPillarsStatus({ hasBackup: true });
    expect(unlockedVault.find((p) => p.id === 'security')?.healthy).toBe(false);
    expect(unlockedVault.find((p) => p.id === 'privacy')?.healthy).toBe(true);
  });

  it('transitions engine-qwen cleanly back to INDISPONIBLE when bridge disconnects', () => {
    const { core } = makeCore();
    core.verifyConnections({ bridgeReachable: true, modelReachable: true });
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('ACTIF');

    core.verifyConnections({ bridgeReachable: false, modelReachable: false });
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('INDISPONIBLE');
  });

  it('blocks LLM gateway calls automatically when ResourceGuard enters DEGRADED_SAFE', async () => {
    const { core, gateway } = makeCore({
      resourceSnapshotProvider: () => ({
        availableRamMb: RESOURCE_THRESHOLDS.criticalRamMb - 200,
        totalRamMb: 4096,
        availableStorageMb: 2048,
        cpuCores: 4,
      }),
    });

    const reply = await core.respond('Explique la relativité restreinte.', []);
    expect(reply.provider).toBe('core-resource-guard');
    expect(reply.text).toContain('DEGRADED_SAFE');
    expect(gateway.generate).not.toHaveBeenCalled();
  });

  it('protects Class A group 4 during risk_continuity and maps equipment_hardware to group 5 with unified thresholds', () => {
    expect(DOMAIN_TO_TRANSVERSAL_GROUP.risk_continuity).toBe(4);
    expect(DOMAIN_TO_TRANSVERSAL_GROUP.equipment_hardware).toBe(5);

    const { core } = makeCore();
    const riskRes = core.invokeDomain('risk_continuity', { name: 'Panne secteur', likelihood: 3, impact: 4 });
    expect(riskRes.ok).toBe(true);
    const group4 = core.listTransversalGroups().find((g) => g.id === 4);
    expect(group4?.state).not.toBe('SUSPENDED');

    const hwRes = core.invokeDomain(
      'equipment_hardware',
      {},
      { availableRamMb: RESOURCE_THRESHOLDS.lowRamMb - 50, availableStorageMb: 3000, cpuCores: 4 }
    );
    expect(hwRes.ok).toBe(true);
    expect(hwRes.data?.mode).toBe('ECO_LOCAL');
    const group5 = core.listTransversalGroups().find((g) => g.id === 5);
    expect(group5?.state).toBe('IDLE');
  });

  it('solves deterministic telecoms conversions and Shannon-Hartley capacity without LLM', () => {
    const dbToLin = trySolveDeterministically('10 dB en ratio');
    expect(dbToLin).not.toBeNull();
    expect(dbToLin?.numericValue).toBeCloseTo(10, 4);

    const linToDb = trySolveDeterministically('ratio 100 en dB');
    expect(linToDb).not.toBeNull();
    expect(linToDb?.numericValue).toBeCloseTo(20, 4);

    const shannon = trySolveDeterministically('shannon bande passante 20 MHz SNR 20 dB');
    expect(shannon).not.toBeNull();
    expect(shannon?.numericValue).toBeCloseTo(20e6 * Math.log2(101), -2);
    expect(shannon?.answer).toContain('Mbit/s');

    const rc = trySolveDeterministically('fréquence de coupure filtre RC R 1 kOhm C 100 nF');
    expect(rc).not.toBeNull();
    expect(rc?.numericValue).toBeCloseTo(1591.549, 1);

    const rlc = trySolveDeterministically('résonance RLC L 10 mH C 100 nF');
    expect(rlc).not.toBeNull();
    expect(rlc?.numericValue).toBeCloseTo(5032.921, 1);

    const npv = trySolveDeterministically('VAN cashflows -1000 400 500 600 taux 10%');
    expect(npv).not.toBeNull();
    expect(npv?.numericValue).toBeCloseTo(227.648, 2);
    expect(npv?.answer).toContain('TRI (IRR)');
  });

  it('enforces GPU, VRAM and executionTier requirements in evaluateModelCandidate', () => {
    const mobileProfile: OrionRuntimeProfile = {
      userAgent: 'Android/Infinix Test',
      cpuCores: 8,
      totalRamBytes: 4 * 1024 ** 3,
      availableRamBytes: 2 * 1024 ** 3,
      availableStorageBytes: 8 * 1024 ** 3,
      supportedAbis: ['arm64-v8a'],
      networkAvailable: true,
      batteryPercent: 80,
      executionTier: 'mobile_local',
      gpuAvailable: false,
      gpuVramMb: 0,
    };

    const workstationProfile: OrionRuntimeProfile = {
      ...mobileProfile,
      userAgent: 'Workstation GPU Linux x86_64',
      executionTier: 'gpu_workstation',
      gpuAvailable: true,
      gpuVramMb: 12288,
    };

    const candidate = {
      id: 'gpu-model',
      label: 'Modèle GPU 7B',
      gateway: { generate: async () => null },
      requirements: {
        minimumAvailableRamBytes: 0,
        minimumAvailableStorageBytes: 0,
        minimumCpuCores: 4,
        requiredAbi: null,
        requiresNetwork: false,
        localOnly: true,
        preferred: false,
        requiresGpu: true,
        minimumGpuVramMb: 8192,
        targetTier: 'gpu_workstation' as const,
      },
    };

    const fitMobile = evaluateModelCandidate(candidate, mobileProfile);
    expect(fitMobile.eligible).toBe(false);
    expect(fitMobile.reasons.some((r) => r.includes('GPU'))).toBe(true);
    expect(fitMobile.reasons.some((r) => r.includes('VRAM'))).toBe(true);
    expect(fitMobile.reasons.some((r) => r.includes('gpu_workstation'))).toBe(true);

    const fitWorkstation = evaluateModelCandidate(candidate, workstationProfile);
    expect(fitWorkstation.eligible).toBe(true);
    expect(fitWorkstation.reasons).toHaveLength(0);
  });
});
