import React, { useState } from 'react';
import { RefreshCw, Play, Lock, ShieldCheck } from 'lucide-react';
import {
  OrionModelCandidateHealth,
  OrionPageId,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
} from '../core/types';
import { BridgeStatusPayload, OsceDiagnosePayload } from '../core/OrionApiAdapter';
import {
  evaluateModelCandidate,
  OrionCoreAuditEntry,
  OrionModelCandidate,
  OrionPillarStatus,
} from '../core/OrionCore';
import {
  OrionDomainResult,
  OrionSpecializedDomainDescriptor,
  OrionSpecializedDomainId,
} from '../core/OrionSpecializedDomains';
import { OrionSensorState, OrionTransversalGroup } from '../core/OrionTransversalGroups';
import { OrionMemorySpaceId, OrionMemorySpacePolicy } from '../core/OrionMemorySpaces';
import {
  OrionConnectionRecord,
  OrionExternalResourceSlot,
  OrionFunctionalFamily,
  OrionFunctionalGrouping,
  OrionInternalRole,
  OrionLifecycleRecord,
  OrionSubCapability,
} from '../core/OrionArchitectureRegistry';
import { ResourceEvaluation } from '../core/OrionResourceGuard';
import { formatBytes } from '../core/OrionStorage';
import { OrionOsceTaskRequest, OrionOsceTaskResult } from '../core/OrionScienceEngine';

interface OsceStatusProp {
  version: string;
  familyCount: number;
  engineCount: number;
  coreEngineCount: number;
  governingAuthority: string;
  bridgeConfigured: boolean;
  lifecycleState: string;
}

interface ArchitectureOverviewProp {
  families: OrionFunctionalFamily[];
  groupings: OrionFunctionalGrouping[];
  roles: OrionInternalRole[];
  subCapabilities14: OrionSubCapability[];
  externalResourceSlots: OrionExternalResourceSlot[];
  missingMainDomains: { expectedCount: number; recoveredCount: number; note: string };
  lifecycle: OrionLifecycleRecord[];
}

interface IntelligenceViewProps {
  runtimeSnapshot: OrionRuntimeSnapshot;
  runtimeProfile: OrionRuntimeProfile | null;
  bridgeStatus?: BridgeStatusPayload | null;
  pillars?: OrionPillarStatus[];
  specializedDomains?: OrionSpecializedDomainDescriptor[];
  transversalGroups?: OrionTransversalGroup[];
  memorySpaces?: OrionMemorySpacePolicy[];
  memoryCounts?: Record<OrionMemorySpaceId, number>;
  sensors?: OrionSensorState;
  queueStatus?: { active: number; waiting: number; maxActive: 1; maxWaiting: 1 };
  interactionRules?: Array<{ id: number; title: string; enforcedBy: string }>;
  auditLog?: OrionCoreAuditEntry[];
  architectureOverview?: ArchitectureOverviewProp;
  connections?: OrionConnectionRecord[];
  osceStatus?: OsceStatusProp;
  osceDiagnostics?: OsceDiagnosePayload | null;
  onExecuteOsce?: (request: OrionOsceTaskRequest) => Promise<OrionOsceTaskResult>;
  resourceEvaluation?: ResourceEvaluation | null;
  onInvokeDomain?: (id: OrionSpecializedDomainId, input: Record<string, unknown>) => OrionDomainResult;
  onToggleGroup?: (id: number, active: boolean, explicitConsent: boolean) => void;
  onToggleSensor?: (sensor: 'camera' | 'microphone', enabled: boolean) => void;
  candidates: OrionModelCandidate[];
  healthSnapshot: Record<string, OrionModelCandidateHealth>;
  checking: boolean;
  onRefresh: () => void;
  onNavigate: (page: OrionPageId) => void;
}

const DEFAULT_DOMAIN_INPUTS: Record<OrionSpecializedDomainId, string> = {
  energy: JSON.stringify({ dailyWh: 600, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 }, null, 2),
  business_entrepreneurship: JSON.stringify(
    { fixedCosts: 1000, unitPrice: 25, unitVariableCost: 10, cashOnHand: 4000, projectedUnits: 100 },
    null,
    2
  ),
  agriculture_food: JSON.stringify({ crop: 'tomate', areaM2: 100, rowSpacingM: 0.8, plantSpacingM: 0.5 }, null, 2),
  sport_performance: JSON.stringify({ age: 28, restingHr: 60, distanceKm: 5, durationMinutes: 25, sleepHours: [7, 6.5, 7.5, 8] }, null, 2),
  risk_continuity: JSON.stringify({ name: 'Coupure réseau / batterie', likelihood: 3, impact: 4 }, null, 2),
  collective_knowledge: JSON.stringify({}, null, 2),
  software_dev: JSON.stringify({ mode: 'json', json: '{"orion":"0.5.0","core":"actif"}' }, null, 2),
  economic_decision: JSON.stringify(
    {
      weights: { cout: 3, autonomie: 5, vitesse: 2 },
      options: [
        { name: 'Qwen 0.5B Q4_K_M', scores: { cout: 9, autonomie: 8, vitesse: 9 } },
        { name: 'Qwen 1.5B Q4_K_M', scores: { cout: 7, autonomie: 9, vitesse: 7 } },
      ],
    },
    null,
    2
  ),
  equipment_hardware: JSON.stringify({}, null, 2),
  legal_intelligence: JSON.stringify(
    { text: 'Contrat incluant tacite reconduction, clause d’exclusivité et traitement de données personnelles.' },
    null,
    2
  ),
};

export const IntelligenceView: React.FC<IntelligenceViewProps> = ({
  runtimeSnapshot,
  runtimeProfile,
  bridgeStatus = null,
  pillars = [],
  specializedDomains = [],
  transversalGroups = [],
  memorySpaces = [],
  memoryCounts,
  sensors,
  queueStatus,
  interactionRules = [],
  auditLog = [],
  architectureOverview,
  connections = [],
  osceStatus,
  osceDiagnostics = null,
  onExecuteOsce,
  resourceEvaluation = null,
  onInvokeDomain,
  onToggleGroup,
  onToggleSensor,
  candidates,
  healthSnapshot,
  checking,
  onRefresh,
  onNavigate,
}) => {
  const [selectedDomain, setSelectedDomain] = useState<OrionSpecializedDomainId>('energy');
  const [domainInputText, setDomainInputText] = useState<string>(DEFAULT_DOMAIN_INPUTS.energy);
  const [domainOutput, setDomainOutput] = useState<OrionDomainResult | null>(null);
  const [domainInputError, setDomainInputError] = useState<string | null>(null);
  const [osceRunning, setOsceRunning] = useState(false);
  const [osceResult, setOsceResult] = useState<OrionOsceTaskResult | null>(null);

  const handleRunOsceDemo = async (request: OrionOsceTaskRequest) => {
    if (!onExecuteOsce || osceRunning) return;
    setOsceRunning(true);
    try {
      const res = await onExecuteOsce(request);
      setOsceResult(res);
    } finally {
      setOsceRunning(false);
    }
  };

  const handleSelectDomain = (id: OrionSpecializedDomainId) => {
    setSelectedDomain(id);
    setDomainInputText(DEFAULT_DOMAIN_INPUTS[id]);
    setDomainInputError(null);
    setDomainOutput(null);
  };

  const handleRunDomain = () => {
    if (!onInvokeDomain) return;
    setDomainInputError(null);
    try {
      const parsed: unknown = JSON.parse(domainInputText);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        setDomainInputError('Les paramètres doivent être un objet JSON valide.');
        return;
      }
      const res = onInvokeDomain(selectedDomain, parsed as Record<string, unknown>);
      setDomainOutput(res);
    } catch (err) {
      setDomainInputError(err instanceof Error ? `JSON invalide : ${err.message}` : 'Paramètres invalides.');
    }
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-display text-2xl font-bold">Centre de contrôle CORE</h2>
          <p className="mt-1 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
            Diagnostic local, domaines spécialisés, groupes transversaux, capteurs et traçabilité CORE.
          </p>
        </div>
        <button
          type="button"
          onClick={onRefresh}
          disabled={checking}
          className="flex items-center gap-2 rounded-xl px-4 py-2.5 text-sm font-semibold transition-opacity disabled:opacity-50 whitespace-nowrap"
          style={{
            backgroundColor: 'var(--orion-accent)',
            color: 'var(--orion-accent-ink)',
          }}
        >
          <RefreshCw className={`h-4 w-4 ${checking ? 'animate-spin' : ''}`} />
          Vérifier
        </button>
      </div>

      {/* Engine Status Cards */}
      <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
        <section
          className="rounded-2xl border p-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-base font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            Passerelle Qwen / Termux
          </h3>
          <p className="mt-2 text-sm leading-relaxed">
            Connecteur local configuré sur <span className="font-mono-data">localhost:8080</span>.
            Le modèle doit être démarré dans Termux ou sur un serveur local compatible OpenAI.
          </p>
          <p
            className="mt-3 text-xs font-medium"
            style={{
              color: runtimeSnapshot.ready ? 'var(--orion-success)' : 'var(--orion-warning)',
            }}
          >
            {runtimeSnapshot.detail}
          </p>
        </section>

        <section
          className="rounded-2xl border p-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-base font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            File séquentielle CORE
          </h3>
          <p className="mt-2 text-sm leading-relaxed">
            Règle canonique : au plus 1 tâche lourde active et 1 en attente pour préserver la RAM et le CPU de l’Infinix.
          </p>
          <div className="mt-3 flex flex-wrap items-center gap-4 font-mono-data text-xs tabular-nums">
            <span>Actives : {queueStatus?.active ?? 0}/{queueStatus?.maxActive ?? 1}</span>
            <span>En attente : {queueStatus?.waiting ?? 0}/{queueStatus?.maxWaiting ?? 1}</span>
            <button
              type="button"
              onClick={() => onNavigate('MEMOIRE')}
              className="font-sans font-semibold underline"
              style={{ color: 'var(--orion-accent)' }}
            >
              Ouvrir la mémoire
            </button>
          </div>
        </section>
      </div>

      {/* Live Resource Guard & Adaptive Model Recommendation */}
      {resourceEvaluation && (
        <section
          className="rounded-2xl border p-6 space-y-4"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3
              className="font-display text-base font-semibold"
              style={{ color: 'var(--orion-accent)' }}
            >
              Garde-fou ressources & adaptation Qwen
            </h3>
            <span
              className="font-mono-data text-xs font-semibold"
              style={{
                color:
                  resourceEvaluation.mode === 'NORMAL'
                    ? 'var(--orion-success)'
                    : resourceEvaluation.mode === 'ECO_LOCAL'
                      ? 'var(--orion-warning)'
                      : 'var(--orion-danger)',
              }}
            >
              Mode : {resourceEvaluation.mode}
            </span>
          </div>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div
              className="rounded-xl border p-3.5"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                Modèle recommandé
              </div>
              <div className="mt-1 font-mono-data text-xs font-semibold break-all">
                {resourceEvaluation.recommendedQwenModel}
              </div>
            </div>
            <div
              className="rounded-xl border p-3.5"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                Tâche lourde autorisée
              </div>
              <div className="mt-1 font-mono-data text-xs font-semibold">
                {resourceEvaluation.allowHeavyTask ? 'Oui (file 1+1)' : 'Différée'}
              </div>
            </div>
            <div
              className="rounded-xl border p-3.5"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                Groupes à suspendre
              </div>
              <div className="mt-1 font-mono-data text-xs font-semibold">
                {resourceEvaluation.suspendGroupIds.length === 0
                  ? 'Aucun'
                  : resourceEvaluation.suspendGroupIds.join(', ')}
              </div>
            </div>
          </div>
          <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Classe A (groupes 1 à 4) strictement protégée — estimation navigateur si la passerelle Termux n’est pas connectée.
          </p>
          {resourceEvaluation.alerts.length > 0 && (
            <ul className="space-y-1 text-xs" style={{ color: 'var(--orion-warning)' }}>
              {resourceEvaluation.alerts.map((alert, i) => (
                <li key={i}>• {alert}</li>
              ))}
            </ul>
          )}
          <ul className="space-y-1 text-xs" style={{ color: 'var(--orion-text)' }}>
            {resourceEvaluation.actions.map((act, i) => (
              <li key={i}>→ {act}</li>
            ))}
          </ul>
        </section>
      )}

      {/* Measured Runtime Profile */}
      <section
        className="rounded-2xl border p-6"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <h3
          className="font-display text-base font-semibold"
          style={{ color: 'var(--orion-accent)' }}
        >
          Profil matériel mesuré
        </h3>
        {!runtimeProfile ? (
          <p className="mt-3 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
            Collecte des informations du navigateur…
          </p>
        ) : (
          <div className="mt-4 grid grid-cols-2 gap-4 sm:grid-cols-4">
            {[
              ['Cœurs CPU', `${runtimeProfile.cpuCores}`],
              ['Mémoire déclarée', formatBytes(runtimeProfile.totalRamBytes)],
              ['Quota stockage', formatBytes(runtimeProfile.availableStorageBytes)],
              [
                'Réseau',
                runtimeProfile.networkAvailable ? 'Disponible' : 'Hors ligne',
              ],
            ].map(([label, value]) => (
              <div
                key={label}
                className="rounded-xl border p-3.5"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {label}
                </div>
                <div className="mt-1 font-mono-data text-sm font-semibold tabular-nums">
                  {value}
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* Model Router Candidates & Diagnostics */}
      <section
        className="rounded-2xl border p-6"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <h3
          className="font-display text-base font-semibold"
          style={{ color: 'var(--orion-accent)' }}
        >
          Diagnostic du routeur de modèles
        </h3>
        <div className="mt-4 divide-y" style={{ borderColor: 'var(--orion-border)' }}>
          {candidates.map((candidate) => {
            const health = healthSnapshot[candidate.id];
            const fit = runtimeProfile
              ? evaluateModelCandidate(candidate, runtimeProfile)
              : null;

            return (
              <div
                key={candidate.id}
                className="flex flex-col justify-between gap-3 py-4 sm:flex-row sm:items-center"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                <div className="space-y-1">
                  <div className="text-sm font-semibold">
                    {candidate.label}{' '}
                    <span className="font-mono-data text-xs opacity-60">({candidate.id})</span>
                  </div>
                  <div
                    className="text-xs tabular-nums"
                    style={{ color: 'var(--orion-text-muted)' }}
                  >
                    Échecs consécutifs : {health?.consecutiveFailures ?? 0}
                    <span aria-hidden="true"> · </span>
                    {health?.coolingDown ? 'Refroidissement actif' : 'Disponible au routage'}
                    {fit && (
                      <>
                        <span aria-hidden="true"> · </span>
                        Score matériel : {fit.score}
                      </>
                    )}
                  </div>
                  {fit && !fit.eligible && (
                    <div className="text-xs" style={{ color: 'var(--orion-warning)' }}>
                      Contraintes non remplies : {fit.reasons.join(', ')}
                    </div>
                  )}
                </div>
                <span
                  className="text-xs font-semibold"
                  style={{
                    color:
                      runtimeSnapshot.ready && !health?.coolingDown
                        ? 'var(--orion-success)'
                        : 'var(--orion-warning)',
                  }}
                >
                  {runtimeSnapshot.ready && !health?.coolingDown
                    ? 'Éligible et joignable'
                    : 'En attente de serveur local'}
                </span>
              </div>
            );
          })}
        </div>
      </section>

      {bridgeStatus && (
        <section
          className="rounded-2xl border p-6"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-base font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            Télémétrie passerelle Termux (/v1/status)
          </h3>
          <div className="mt-4 grid grid-cols-2 gap-4 sm:grid-cols-4">
            {[
              [
                'RAM libre / totale',
                bridgeStatus.memory.availableMb != null
                  ? `${bridgeStatus.memory.availableMb} / ${bridgeStatus.memory.totalMb ?? '?'} Mio`
                  : 'Non disponible',
              ],
              [
                'Stockage libre',
                bridgeStatus.storage.freeMb != null
                  ? `${bridgeStatus.storage.freeMb} Mio`
                  : 'Non disponible',
              ],
              ['CPU détectés', `${bridgeStatus.cpuCores}`],
              [
                'Verrou séquentiel',
                bridgeStatus.sequentialBusy ? 'Inférence active' : 'Disponible',
              ],
            ].map(([label, value]) => (
              <div
                key={label}
                className="rounded-xl border p-3.5"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {label}
                </div>
                <div className="mt-1 font-mono-data text-sm font-semibold tabular-nums">
                  {value}
                </div>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Scientific Ecosystem OSCE v3.6.1-R2 */}
      {osceStatus && (
        <section
          className="rounded-2xl border p-6 space-y-4"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3
              className="font-display text-base font-semibold"
              style={{ color: 'var(--orion-accent)' }}
            >
              Écosystème scientifique OSCE ({osceStatus.version})
            </h3>
            <span
              className="font-mono-data text-xs font-semibold"
              style={{
                color: osceStatus.bridgeConfigured ? 'var(--orion-success)' : 'var(--orion-warning)',
              }}
            >
              Pont Python : {osceStatus.bridgeConfigured ? 'CONNECTÉ' : 'REPLI LOCAL TS'}
            </span>
          </div>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            {[
              ['Familles scientifiques', `${osceStatus.familyCount}`],
              ['Moteurs principaux', `${osceStatus.coreEngineCount} / ${osceStatus.engineCount}`],
              ['Autorité', osceStatus.governingAuthority],
              ['Cycle de vie', osceStatus.lifecycleState],
            ].map(([label, value]) => (
              <div
                key={label}
                className="rounded-xl border p-3"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {label}
                </div>
                <div className="mt-1 font-mono-data text-xs font-semibold tabular-nums">
                  {value}
                </div>
              </div>
            ))}
          </div>
          {osceDiagnostics && (
            <div
              className="rounded-xl border p-3.5 space-y-2.5"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="font-semibold" style={{ color: 'var(--orion-accent)' }}>
                  Diagnostic passerelle ({osceDiagnostics.globalStatus})
                </span>
                <span className="font-mono-data" style={{ color: 'var(--orion-text-muted)' }}>
                  Python {osceDiagnostics.system.pythonVersion} ({osceDiagnostics.system.arch}) —{' '}
                  {osceDiagnostics.summary.nativeAvailableCount} natifs /{' '}
                  {osceDiagnostics.summary.fallbackOnlyCount} replis purs
                </span>
              </div>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">
                {osceDiagnostics.engines.map((eng) => (
                  <div
                    key={eng.id}
                    className="rounded-lg border px-2.5 py-2 text-xs"
                    style={{
                      backgroundColor: 'var(--orion-panel)',
                      borderColor: eng.nativeAvailable ? 'var(--orion-success)' : 'var(--orion-border)',
                    }}
                  >
                    <div className="font-semibold truncate">{eng.name}</div>
                    <div
                      className="font-mono-data text-[11px]"
                      style={{
                        color: eng.nativeAvailable ? 'var(--orion-success)' : 'var(--orion-text-muted)',
                      }}
                    >
                      {eng.nativeAvailable
                        ? `Natif v${eng.nativeVersion ?? '?'}`
                        : 'Repli Python'}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}
          {onExecuteOsce && (
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                disabled={osceRunning}
                onClick={() =>
                  void handleRunOsceDemo({
                    taskType: 'matrix_operation',
                    inputs: { matrix: [[1, 2], [3, 4]] },
                  })
                }
                className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold disabled:opacity-50"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-accent)',
                }}
              >
                <Play className="h-3 w-3" />
                Tester matrice 2×2
              </button>
              <button
                type="button"
                disabled={osceRunning}
                onClick={() =>
                  void handleRunOsceDemo({
                    taskType: 'optimization_linear',
                    inputs: { objective: 3 },
                  })
                }
                className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold disabled:opacity-50"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-accent)',
                }}
              >
                <Play className="h-3 w-3" />
                Tester optimisation 2D
              </button>
              <button
                type="button"
                disabled={osceRunning}
                onClick={() =>
                  void handleRunOsceDemo({
                    taskType: 'signal_processing',
                    inputs: { samples: [0, 1, 0, -1, 0, 1, 0, -1], sampleRateHz: 1000, rOhm: 1000, cFarad: 1e-6 },
                  })
                }
                className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold disabled:opacity-50"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-accent)',
                }}
              >
                <Play className="h-3 w-3" />
                Tester signal FFT / RC
              </button>
              <button
                type="button"
                disabled={osceRunning}
                onClick={() =>
                  void handleRunOsceDemo({
                    taskType: 'quantitative_finance',
                    inputs: { cashFlows: [-1000, 400, 500, 600], discountRate: 0.1 },
                  })
                }
                className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold disabled:opacity-50"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-accent)',
                }}
              >
                <Play className="h-3 w-3" />
                Tester finance VAN / TRI
              </button>
            </div>
          )}
          {osceResult && (
            <div
              className="rounded-lg border p-3 text-xs space-y-1.5"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: osceResult.ok ? 'var(--orion-success)' : 'var(--orion-warning)',
              }}
            >
              <div className="flex flex-wrap items-center justify-between gap-2 font-mono-data">
                <span style={{ color: osceResult.ok ? 'var(--orion-success)' : 'var(--orion-warning)' }}>
                  {osceResult.ok ? osceResult.executionMode : osceResult.error ?? 'ERREUR'}
                </span>
                <span style={{ color: 'var(--orion-text-muted)' }}>
                  Certifié CORE : {osceResult.provenance.coreValidated ? 'oui' : 'non'}
                </span>
              </div>
              <pre className="overflow-x-auto font-mono-data text-[11px] opacity-90">
                {JSON.stringify(osceResult.output, null, 2)}
              </pre>
            </div>
          )}
        </section>
      )}

      {/* Interactive Launcher for all 10 Specialized Domains */}
      {specializedDomains.length > 0 && (
        <section
          className="rounded-2xl border p-6 space-y-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3
              className="font-display text-base font-semibold"
              style={{ color: 'var(--orion-accent)' }}
            >
              10 domaines spécialisés (exécutables via CORE)
            </h3>
            <span className="font-mono-data text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              Cycle IDLE → ACTIVE → IDLE garanti
            </span>
          </div>

          {onInvokeDomain && (
            <div
              className="rounded-xl border p-4 space-y-3"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
                <select
                  value={selectedDomain}
                  onChange={(e) => handleSelectDomain(e.target.value as OrionSpecializedDomainId)}
                  aria-label="Choisir un domaine spécialisé"
                  className="h-10 flex-1 rounded-lg border px-3 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-panel)',
                    borderColor: 'var(--orion-border)',
                    color: 'var(--orion-text)',
                  }}
                >
                  {specializedDomains.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.order}. {d.name}
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={handleRunDomain}
                  className="flex h-10 shrink-0 items-center justify-center gap-2 rounded-lg px-4 text-sm font-semibold whitespace-nowrap"
                  style={{
                    backgroundColor: 'var(--orion-accent)',
                    color: 'var(--orion-accent-ink)',
                  }}
                >
                  <Play className="h-3.5 w-3.5" />
                  Exécuter via CORE
                </button>
              </div>
              <textarea
                value={domainInputText}
                onChange={(e) => setDomainInputText(e.target.value)}
                rows={4}
                aria-label="Paramètres JSON du domaine"
                className="w-full rounded-lg border p-3 font-mono-data text-xs"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
              {domainInputError && (
                <p className="text-xs font-medium" style={{ color: 'var(--orion-danger)' }}>
                  {domainInputError}
                </p>
              )}
              {domainOutput && (
                <div
                  className="rounded-lg border p-3.5 text-xs leading-relaxed space-y-2"
                  style={{
                    backgroundColor: 'var(--orion-panel)',
                    borderColor: domainOutput.ok ? 'var(--orion-success)' : 'var(--orion-warning)',
                  }}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2 font-mono-data">
                    <span style={{ color: domainOutput.ok ? 'var(--orion-success)' : 'var(--orion-warning)' }}>
                      {domainOutput.ok ? 'EXÉCUTÉ' : `ERREUR (${domainOutput.errorCode ?? 'INCONNUE'})`}
                    </span>
                    <span style={{ color: 'var(--orion-text-muted)' }}>
                      Retour IDLE : {domainOutput.returnedToIdle ? 'oui' : 'non'}
                    </span>
                  </div>
                  <pre className="whitespace-pre-wrap font-sans text-xs">{domainOutput.summary}</pre>
                  {domainOutput.warnings.map((w, i) => (
                    <p key={i} className="text-xs font-medium" style={{ color: 'var(--orion-warning)' }}>
                      Avertissement : {w}
                    </p>
                  ))}
                </div>
              )}
            </div>
          )}

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            {specializedDomains.map((domain) => (
              <div
                key={domain.id}
                className="rounded-xl border p-4"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: selectedDomain === domain.id ? 'var(--orion-accent)' : 'var(--orion-border)',
                }}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold">
                    {domain.order}. {domain.name}
                  </span>
                  <span
                    className="font-mono-data text-xs font-semibold"
                    style={{
                      color:
                        domain.state === 'ACTIVE'
                          ? 'var(--orion-accent)'
                          : domain.lastError
                            ? 'var(--orion-warning)'
                            : 'var(--orion-text-muted)',
                    }}
                  >
                    {domain.state} ({domain.invocationCount})
                  </span>
                </div>
                <p className="mt-1.5 text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                  {domain.description}
                </p>
                {domain.disclaimer && (
                  <p className="mt-1 text-xs font-medium" style={{ color: 'var(--orion-warning)' }}>
                    {domain.disclaimer}
                  </p>
                )}
              </div>
            ))}
          </div>
        </section>
      )}

      {/* 12 Transversal Groups + Explicit Sensor Controls */}
      {transversalGroups.length > 0 && (
        <section
          className="rounded-2xl border p-6 space-y-4"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h3
              className="font-display text-base font-semibold"
              style={{ color: 'var(--orion-accent)' }}
            >
              12 groupes transversaux (classes A / B / C)
            </h3>
            {sensors && (
              <div className="flex flex-wrap items-center gap-2">
                {(['camera', 'microphone'] as const).map((sensor) => {
                  const active = sensors[sensor];
                  const label =
                    sensor === 'camera'
                      ? 'Caméra (contrôle logique)'
                      : 'Micro (état gouverné)';
                  return (
                    <button
                      key={sensor}
                      type="button"
                      onClick={() => onToggleSensor?.(sensor, !active)}
                      title={
                        sensor === 'camera'
                          ? 'Contrôle logique uniquement — aucun flux vidéo ouvert dans le navigateur.'
                          : 'Synchronisé avec la reconnaissance vocale active et arrêt explicite.'
                      }
                      className="rounded-lg border px-2.5 py-1 font-mono-data text-xs font-semibold"
                      style={{
                        borderColor: active ? 'var(--orion-warning)' : 'var(--orion-border)',
                        color: active ? 'var(--orion-warning)' : 'var(--orion-text-muted)',
                        backgroundColor: 'var(--orion-bg)',
                      }}
                    >
                      {label} : {active ? 'ON' : 'OFF'}
                    </button>
                  );
                })}
              </div>
            )}
          </div>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {transversalGroups.map((group) => {
              const isA = group.classification === 'A';
              const isActive = group.state === 'ACTIVE';
              return (
                <div
                  key={group.id}
                  className="flex flex-col justify-between rounded-xl border p-3.5"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div>
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono-data text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>
                        Classe {group.classification}
                      </span>
                      <span
                        className="font-mono-data text-xs"
                        style={{
                          color:
                            group.state === 'AVAILABLE' || isActive
                              ? 'var(--orion-success)'
                              : 'var(--orion-text-muted)',
                        }}
                      >
                        {group.state}
                      </span>
                    </div>
                    <div className="mt-1 text-sm font-semibold">
                      {group.id}. {group.name}
                    </div>
                    <p className="mt-1 text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                      {group.classificationLabel}
                    </p>
                  </div>
                  {onToggleGroup && (
                    <div className="mt-3 pt-2 border-t flex items-center justify-end" style={{ borderColor: 'var(--orion-border)' }}>
                      {isA ? (
                        <span className="flex items-center gap-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                          <Lock className="h-3 w-3" /> Permanent
                        </span>
                      ) : (
                        <button
                          type="button"
                          onClick={() => onToggleGroup(group.id, !isActive, Boolean(group.sensitiveSensor))}
                          className="rounded-lg border px-2.5 py-1 text-xs font-medium"
                          style={{
                            borderColor: isActive ? 'var(--orion-warning)' : 'var(--orion-border)',
                            color: isActive ? 'var(--orion-warning)' : 'var(--orion-accent)',
                          }}
                        >
                          {isActive ? 'Suspendre' : 'Activer'}
                        </button>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </section>
      )}

      {/* 6 Pillars */}
      {pillars.length > 0 && (
        <section
          className="rounded-2xl border p-6"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-base font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            Six piliers de protection CORE
          </h3>
          <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-2">
            {pillars.map((pillar) => (
              <div
                key={pillar.id}
                className="rounded-xl border p-4"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold">{pillar.label}</span>
                  <span
                    className="text-xs font-semibold"
                    style={{
                      color: pillar.healthy ? 'var(--orion-success)' : 'var(--orion-warning)',
                    }}
                  >
                    {pillar.healthy ? 'Actif' : 'Attention'}
                  </span>
                </div>
                <p className="mt-1.5 text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                  {pillar.detail}
                </p>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* 6 Memory Spaces */}
      {memorySpaces.length > 0 && (
        <section
          className="rounded-2xl border p-6"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-base font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            6 espaces mémoire cloisonnés
          </h3>
          <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-2">
            {memorySpaces.map((space) => (
              <div
                key={space.id}
                className="rounded-xl border p-4"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold">{space.label}</span>
                  <span className="font-mono-data text-xs tabular-nums" style={{ color: 'var(--orion-accent)' }}>
                    {memoryCounts?.[space.id] ?? 0}
                  </span>
                </div>
                <p className="mt-1 text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                  {space.description}
                </p>
                <p className="mt-1.5 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  Injection LLM : {space.autoInjectIntoLlm ? 'autorisée (avec consentement)' : 'interdite'}
                </p>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* 10 Canonical Interaction Rules & Live Audit Log */}
      {(interactionRules.length > 0 || auditLog.length > 0) && (
        <section
          className="rounded-2xl border p-6 space-y-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          {interactionRules.length > 0 && (
            <div>
              <h3
                className="flex items-center gap-2 font-display text-base font-semibold"
                style={{ color: 'var(--orion-accent)' }}
              >
                <ShieldCheck className="h-4 w-4" />
                10 règles d’interaction CORE
              </h3>
              <div className="mt-3 grid grid-cols-1 gap-2 sm:grid-cols-2">
                {interactionRules.map((rule) => (
                  <div
                    key={rule.id}
                    className="rounded-lg border px-3 py-2 text-xs"
                    style={{
                      backgroundColor: 'var(--orion-bg)',
                      borderColor: 'var(--orion-border)',
                    }}
                  >
                    <div className="font-semibold">
                      {rule.id}. {rule.title}
                    </div>
                    <div className="mt-0.5 font-mono-data opacity-70">{rule.enforcedBy}</div>
                  </div>
                ))}
              </div>
            </div>
          )}

          <div>
            <h4 className="font-display text-sm font-semibold" style={{ color: 'var(--orion-accent)' }}>
              Journal d’audit CORE (sans texte personnel) — {auditLog.length} entrée(s)
            </h4>
            {auditLog.length === 0 ? (
              <p className="mt-2 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                Aucune décision enregistrée dans cette session pour le moment.
              </p>
            ) : (
              <div
                className="mt-2 max-h-48 overflow-y-auto divide-y rounded-lg border font-mono-data text-xs"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                {[...auditLog].reverse().slice(0, 20).map((entry, idx) => (
                  <div
                    key={`${entry.timestampMillis}-${idx}`}
                    className="flex flex-wrap items-center justify-between gap-2 px-3 py-2"
                    style={{ borderColor: 'var(--orion-border)' }}
                  >
                    <span>
                      {entry.route} {entry.provider ? `→ ${entry.provider}` : ''}
                    </span>
                    <span
                      style={{
                        color: entry.outcome === 'SUCCESS' ? 'var(--orion-success)' : 'var(--orion-warning)',
                      }}
                    >
                      {entry.outcome}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </section>
      )}

      {/* Connection Registry & Full Architecture Overview */}
      {connections.length > 0 && (
        <section
          className="rounded-2xl border p-6"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-base font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            Registre vérifiable des connexions ({connections.filter((c) => c.status === 'OK').length}/{connections.length} OK)
          </h3>
          <div className="mt-4 grid grid-cols-1 gap-2.5 sm:grid-cols-2">
            {connections.map((conn) => (
              <div
                key={conn.id}
                className="rounded-xl border p-3 text-xs"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="flex items-center justify-between gap-2 font-mono-data">
                  <span className="font-semibold">{conn.origin} → {conn.destination}</span>
                  <span
                    style={{
                      color:
                        conn.status === 'OK'
                          ? 'var(--orion-success)'
                          : 'var(--orion-warning)',
                    }}
                  >
                    {conn.status}
                  </span>
                </div>
                <p className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>
                  {conn.detail}
                </p>
              </div>
            ))}
          </div>
        </section>
      )}

      {architectureOverview && (
        <section
          className="rounded-2xl border p-6 space-y-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div>
            <h3
              className="font-display text-base font-semibold"
              style={{ color: 'var(--orion-accent)' }}
            >
              8 familles fonctionnelles & 32 domaines principaux
            </h3>
            <div className="mt-3 grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              {architectureOverview.families.map((fam) => (
                <div
                  key={fam.id}
                  className="rounded-xl border p-3 text-xs"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-semibold">{fam.id}. {fam.name}</span>
                    <span className="font-mono-data opacity-70">{fam.status}</span>
                  </div>
                  <p className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>
                    {fam.realOwner}
                  </p>
                </div>
              ))}
            </div>
            <p className="mt-3 text-xs" style={{ color: 'var(--orion-warning)' }}>
              32 domaines principaux : {architectureOverview.missingMainDomains.recoveredCount}/{architectureOverview.missingMainDomains.expectedCount} récupérés — {architectureOverview.missingMainDomains.note}
            </p>
          </div>

          <div>
            <h4 className="font-display text-sm font-semibold" style={{ color: 'var(--orion-accent)' }}>
              Emplacements modèles GGUF & archives Kiwix / ZIM
            </h4>
            <div className="mt-2.5 grid grid-cols-1 gap-2 sm:grid-cols-2">
              {architectureOverview.externalResourceSlots.map((slot) => (
                <div
                  key={slot.id}
                  className="rounded-lg border p-3 text-xs"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div className="flex items-center justify-between gap-2 font-mono-data">
                    <span className="font-semibold">{slot.name}</span>
                    <span style={{ color: 'var(--orion-warning)' }}>{slot.status}</span>
                  </div>
                  <p className="mt-0.5 font-mono-data opacity-70 break-all">{slot.targetPath}</p>
                </div>
              ))}
            </div>
          </div>
        </section>
      )}
    </div>
  );
};
