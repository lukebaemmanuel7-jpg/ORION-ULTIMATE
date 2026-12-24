import React, { useState } from 'react';
import { RefreshCw, Play, Lock, ShieldCheck } from 'lucide-react';
import {
  OrionModelCandidateHealth,
  OrionPageId,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
} from '../core/types';
import { BridgeStatusPayload } from '../core/OrionApiAdapter';
import {
  evaluateModelCandidate,
  OrionCoreAuditEntry,
  OrionModelCandidate,
  OrionPillarStatus,
  OrionSupervisionSnapshot,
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
import type { OrionCapabilityTraceabilityRecord, OrionCapabilityTraceabilitySummary } from '../core/OrionCapabilityTraceability';
import { formatBytes } from '../core/OrionStorage';

interface ArchitectureOverviewProp {
  families: OrionFunctionalFamily[];
  groupings: OrionFunctionalGrouping[];
  roles: OrionInternalRole[];
  lifecycleStates?: readonly string[];
  subCapabilities14: OrionSubCapability[];
  fiftyCapabilitiesSections?: readonly { code: string; label: string; range: string; count: number }[];
  externalResourceSlots: OrionExternalResourceSlot[];
  missingMainDomains: { expectedCount: number; recoveredCount: number; note: string };
  mainDomainSlots32?: readonly { id: string; ordinal: number; officialName: string | null; status: string; definitionStatus?: string; familyId?: number | null }[];
  capabilities50?: readonly string[];
  capabilityTraceability64?: readonly OrionCapabilityTraceabilityRecord[];
  capabilityTraceabilitySummary?: OrionCapabilityTraceabilitySummary;
  comparativeSubCapabilities14?: readonly { id: number; label: string; orionNative: boolean; reportedState: string }[];
  scenarios?: readonly string[];
  exceptionalCases?: readonly string[];
  protectionPillars?: readonly string[];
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
  resourceEvaluation?: ResourceEvaluation | null;
  supervision?: OrionSupervisionSnapshot | null;
  onInvokeDomain?: (id: OrionSpecializedDomainId, input: Record<string, unknown>) => OrionDomainResult;
  onInvokeDomainWithModel?: (id: OrionSpecializedDomainId, input: Record<string, unknown>) => Promise<OrionDomainResult>;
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
  software_dev: JSON.stringify({ mode: 'json', json: '{"orion":"0.4.0","core":"actif"}' }, null, 2),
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
  resourceEvaluation = null,
  supervision = null,
  onInvokeDomain,
  onInvokeDomainWithModel,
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
  const [domainAnalysisRunning, setDomainAnalysisRunning] = useState(false);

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

  const handleRunDomainWithModel = async () => {
    if (!onInvokeDomainWithModel || domainAnalysisRunning) return;
    setDomainInputError(null);
    try {
      const parsed: unknown = JSON.parse(domainInputText);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        setDomainInputError('Les paramètres doivent être un objet JSON valide.');
        return;
      }
      setDomainAnalysisRunning(true);
      const res = await onInvokeDomainWithModel(selectedDomain, parsed as Record<string, unknown>);
      setDomainOutput(res);
    } catch (err) {
      setDomainInputError(err instanceof Error ? `Analyse locale impossible : ${err.message}` : 'Analyse locale impossible.');
    } finally {
      setDomainAnalysisRunning(false);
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

      {supervision && (
        <section
          className="rounded-2xl border p-5 space-y-4"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
          aria-live="polite"
        >
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="font-display text-base font-semibold">Supervision CORE</h3>
              <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                État calculé à partir des composants, connexions, ressources et contrôles disponibles.
              </p>
            </div>
            <span
              className="rounded-full border px-3 py-1 text-xs font-semibold"
              style={{
                borderColor:
                  supervision.overall === 'HEALTHY'
                    ? 'var(--orion-success)'
                    : supervision.overall === 'CRITICAL'
                      ? 'var(--orion-danger)'
                      : 'var(--orion-warning)',
                color:
                  supervision.overall === 'HEALTHY'
                    ? 'var(--orion-success)'
                    : supervision.overall === 'CRITICAL'
                      ? 'var(--orion-danger)'
                      : 'var(--orion-warning)',
              }}
            >
              {supervision.overall === 'HEALTHY'
                ? 'NOMINAL'
                : supervision.overall === 'CRITICAL'
                  ? 'CRITIQUE'
                  : 'DÉGRADÉ'}
            </span>
          </div>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 xl:grid-cols-4">
            {[
              { label: 'Connexions OK', value: `${supervision.connections.filter((item) => item.status === 'OK').length}/${supervision.connections.length}` },
              { label: 'Domaines au repos', value: `${supervision.domains.idle}/${supervision.domains.total}` },
              { label: 'Groupes actifs', value: `${supervision.groups.active}/${supervision.groups.total}` },
              { label: 'Composants suivis', value: String(supervision.lifecycle.length) },
              { label: 'Événements d’audit', value: String(supervision.audit.entries) },
              { label: 'Tâches personnelles', value: `${supervision.personalTasks.pending} en attente · ${supervision.personalTasks.inProgress} active(s)` },
              { label: 'Faits mémoire', value: `${supervision.memory.total} · ${supervision.memory.conflicts} conflit(s)` },
            ].map((item) => (
              <div key={item.label} className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>{item.label}</div>
                <div className="mt-1 font-mono-data text-lg font-semibold">{item.value}</div>
              </div>
            ))}
          </div>
          <div className="flex flex-wrap gap-x-5 gap-y-2 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            <span>File : {supervision.queue.active}/1 active · {supervision.queue.waiting}/1 en attente</span>
            <span>Caméra : {supervision.sensors.camera ? 'active' : 'OFF'}</span>
            <span>Micro : {supervision.sensors.microphone ? 'actif' : 'OFF'}</span>
            <span>Contrôle : {supervision.resources.mode}</span>
          </div>
          {supervision.alerts.length > 0 && (
            <div className="space-y-1 rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <div className="text-xs font-semibold" style={{ color: 'var(--orion-warning)' }}>
                Points à surveiller ({supervision.alerts.length})
              </div>
              <ul className="space-y-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                {supervision.alerts.slice(0, 8).map((alert, index) => (
                  <li key={index}>• {alert}</li>
                ))}
              </ul>
            </div>
          )}
          <p className="text-[11px]" style={{ color: 'var(--orion-text-muted)' }}>
            Dernière consolidation : {new Date(supervision.generatedAtMillis).toLocaleTimeString()}
          </p>
        </section>
      )}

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
                {specializedDomains.find((domain) => domain.id === selectedDomain)?.requiresQwenForDeepAnalysis && onInvokeDomainWithModel && (
                  <button
                    type="button"
                    onClick={() => void handleRunDomainWithModel()}
                    disabled={domainAnalysisRunning}
                    className="flex h-10 shrink-0 items-center justify-center gap-2 rounded-lg border px-3 text-xs font-semibold whitespace-nowrap disabled:opacity-50"
                    style={{
                      borderColor: 'var(--orion-accent)',
                      color: 'var(--orion-accent)',
                    }}
                    title="Le clic autorise l’envoi des seules données de ce domaine au modèle configuré exclusivement local." aria-label="Autoriser l’analyse approfondie avec le modèle local"
                  >
                    {domainAnalysisRunning ? 'Analyse locale…' : 'Autoriser analyse Qwen locale'}
                  </button>
                )}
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
                  const label = sensor === 'camera' ? 'Caméra' : 'Micro';
                  return (
                    <button
                      key={sensor}
                      type="button"
                      onClick={() => onToggleSensor?.(sensor, !active)}
                      disabled={!active && transversalGroups.find((group) => group.id === 7)?.state !== 'ACTIVE'}
                      title={!active && transversalGroups.find((group) => group.id === 7)?.state !== 'ACTIVE'
                        ? 'Activez d’abord le groupe de perception 7 avec consentement explicite.'
                        : 'L’activation du capteur exige votre action explicite.'}
                      className="rounded-lg border px-2.5 py-1 font-mono-data text-xs font-semibold disabled:cursor-not-allowed disabled:opacity-40"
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
                          {isActive ? 'Suspendre' : group.sensitiveSensor ? 'Activer avec consentement' : 'Activer'}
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
            Registre des connexions ({connections.filter((c) => c.status === 'OK').length}/{connections.length} disponibles · {connections.filter((c) => c.validationStatus !== 'PASSED').length} validations en attente)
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
                        conn.status === 'OK' && conn.validationStatus === 'PASSED'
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
                <details className="mt-2 border-t pt-2" style={{ borderColor: 'var(--orion-border)' }}>
                  <summary className="cursor-pointer font-semibold">Contrat technique · {conn.testId}</summary>
                  <div className="mt-2 space-y-1.5 leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                    <p><strong>Propriétaire :</strong> {conn.owner}</p>
                    <p><strong>Interface :</strong> {conn.interface}</p>
                    <p><strong>Protocole :</strong> {conn.protocol}</p>
                    <p><strong>Schéma :</strong> <span className="font-mono-data">{conn.dataSchema}</span></p>
                    <p><strong>Permissions :</strong> {conn.permissions.join(', ') || 'Aucune permission supplémentaire'}</p>
                    <p><strong>Dépendances :</strong> {conn.dependencies.join(', ') || 'Aucune'}</p>
                    <p><strong>Délai :</strong> {conn.timeoutMs === null ? 'Non applicable' : `${conn.timeoutMs} ms`}</p>
                    <p><strong>Gestion des erreurs :</strong> {conn.errorPolicy}</p>
                    <p><strong>Repli :</strong> {conn.fallback}</p>
                    <p><strong>Validation du test :</strong> <span className="font-mono-data">{conn.validationStatus}</span> · {conn.testId}</p>
                    <p><strong>Dernière vérification de disponibilité :</strong> {new Date(conn.lastCheckedAtMillis).toLocaleTimeString()}</p>
                  </div>
                </details>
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

          <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
            <summary className="cursor-pointer text-sm font-semibold">
              11 regroupements, 11 rôles et 14 états du cycle de vie
            </summary>
            <div className="mt-3 grid grid-cols-1 gap-4 md:grid-cols-2">
              <div>
                <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>Regroupements fonctionnels</h5>
                <div className="mt-2 space-y-2">
                  {architectureOverview.groupings.map((item) => (
                    <div key={item.id} className="rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                      <div className="font-semibold">{item.id}. {item.name}</div>
                      <div className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>{item.primaryOwner} · {item.status}</div>
                    </div>
                  ))}
                </div>
              </div>
              <div>
                <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>Rôles internes</h5>
                <div className="mt-2 space-y-2">
                  {architectureOverview.roles.map((item) => (
                    <div key={item.id} className="rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                      <div className="font-semibold">{item.label} · <span className="font-mono-data">{item.id}</span></div>
                      <div className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>{item.authority}</div>
                    </div>
                  ))}
                </div>
              </div>
              <div>
                <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>États officiels</h5>
                <ol className="mt-2 grid grid-cols-2 gap-1 text-xs">
                  {(architectureOverview.lifecycleStates ?? []).map((state, index) => (
                    <li key={state} className="rounded-md border p-2 font-mono-data" style={{ borderColor: 'var(--orion-border)' }}>
                      {String(index + 1).padStart(2, '0')} · {state}
                    </li>
                  ))}
                </ol>
              </div>
              <div>
                <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>Composants suivis</h5>
                <div className="mt-2 max-h-80 space-y-1.5 overflow-y-auto">
                  {architectureOverview.lifecycle.map((item) => (
                    <div key={item.componentId} className="flex items-start justify-between gap-2 rounded-md border p-2 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                      <span>{item.label}</span>
                      <span className="shrink-0 font-mono-data" style={{ color: item.state === 'EN_ERREUR' ? 'var(--orion-danger)' : 'var(--orion-text-muted)' }}>{item.state}</span>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          </details>

          {architectureOverview.mainDomainSlots32 && (
            <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
              <summary className="cursor-pointer text-sm font-semibold">
                Registre des 32 domaines principaux — définitions officielles à confirmer
              </summary>
              <div className="mt-3 grid grid-cols-1 gap-2 sm:grid-cols-2">
                {architectureOverview.mainDomainSlots32.map((slot) => (
                  <div key={slot.id} className="rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                    <div className="font-mono-data font-semibold">
                      {String(slot.ordinal).padStart(2, '0')} · {slot.officialName ?? 'Domaine à identifier'}
                    </div>
                    <div className="mt-1" style={{ color: 'var(--orion-warning)' }}>
                      {slot.definitionStatus === 'SPECIFICATION_RECOVERED' ? 'FICHE SOURCE RÉCUPÉRÉE — NON EXÉCUTABLE' : `${slot.status} — aucune mission fictive attribuée`}
                    </div>
                  </div>
                ))}
              </div>
            </details>
          )}

          {architectureOverview.fiftyCapabilitiesSections && (
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-5">
              {architectureOverview.fiftyCapabilitiesSections.map((section) => (
                <div key={section.code} className="rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                  <div className="font-semibold">{section.code}. {section.label}</div>
                  <div className="mt-1 font-mono-data" style={{ color: 'var(--orion-text-muted)' }}>{section.range} · {section.count}</div>
                </div>
              ))}
            </div>
          )}

          {architectureOverview.capabilities50 && (
            <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
              <summary className="cursor-pointer text-sm font-semibold">
                Référentiel des 50 capacités ({architectureOverview.capabilities50.length})
              </summary>
              <ol className="mt-3 grid grid-cols-1 gap-2 text-xs sm:grid-cols-2">
                {architectureOverview.capabilities50.map((capability, index) => (
                  <li key={capability} className="rounded-lg border p-2.5" style={{ borderColor: 'var(--orion-border)' }}>
                    <span className="mr-2 font-mono-data opacity-60">{index + 1}.</span>{capability}
                  </li>
                ))}
              </ol>
            </details>
          )}

          {architectureOverview.capabilityTraceability64 && architectureOverview.capabilityTraceabilitySummary && (
            <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
              <summary className="cursor-pointer text-sm font-semibold">
                Registre canonique des 64 capacités — 50 phase 1 + 14 phase 2
              </summary>
              <div className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4">
                {[
                  { label: 'Total', value: architectureOverview.capabilityTraceabilitySummary.total },
                  { label: 'Phase 1', value: architectureOverview.capabilityTraceabilitySummary.phase1 },
                  { label: 'Phase 2', value: architectureOverview.capabilityTraceabilitySummary.phase2 },
                  { label: 'En audit', value: architectureOverview.capabilityTraceabilitySummary.byStatus.audit_pending },
                  { label: 'Tests liés', value: architectureOverview.capabilityTraceabilitySummary.linkedTests },
                  { label: 'Preuves', value: architectureOverview.capabilityTraceabilitySummary.evidenceItems },
                ].map((item) => (
                  <div key={item.label} className="rounded-lg border p-2.5" style={{ borderColor: 'var(--orion-border)' }}>
                    <div className="text-[11px]" style={{ color: 'var(--orion-text-muted)' }}>{item.label}</div>
                    <div className="mt-1 font-mono-data text-lg font-semibold">{item.value}</div>
                  </div>
                ))}
              </div>
              <p className="mt-3 text-xs" style={{ color: 'var(--orion-warning)' }}>
                Les 64 entrées sont conservées comme exigences historiques. Le statut audit_pending est volontairement maintenu tant qu'une preuve de raccordement et les tests correspondants ne sont pas disponibles.
              </p>
              <div className="mt-3 max-h-96 space-y-1.5 overflow-y-auto">
                {architectureOverview.capabilityTraceability64.map((item) => (
                  <div key={item.id} className="rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-semibold">{String(item.id).padStart(2, '0')}. {item.label}</span>
                      <span className="font-mono-data" style={{ color: 'var(--orion-warning)' }}>
                        P{item.phase} · {item.status}
                      </span>
                    </div>
                    <div className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>{item.module}</div>
                    {item.historicalLabel !== item.label && (
                      <div className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>
                        Libellé du registre historique : {item.historicalLabel}
                      </div>
                    )}
                    {item.comparativeLabel && (
                      <div className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>
                        Matrice comparative : {item.comparativeLabel}
                      </div>
                    )}
                  </div>
                ))}
              </div>
            </details>
          )}

          <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
            <summary className="cursor-pointer text-sm font-semibold">
              Suivi des 14 sous-capacités techniques
            </summary>
            <p className="mt-2 text-[11px]" style={{ color: 'var(--orion-text-muted)' }}>
              États hérités du registre de travail ; ils ne remplacent pas la validation des comportements par tests.
            </p>
            <div className="mt-3 space-y-2">
              {architectureOverview.subCapabilities14.map((item) => (
                <div key={item.id} className="rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-semibold">{item.id}. {item.label}</span>
                    <span className="font-mono-data" style={{ color: item.status === 'CONSTRUIT_ET_TESTE' ? 'var(--orion-success)' : 'var(--orion-warning)' }}>{item.status}</span>
                  </div>
                  <div className="mt-1" style={{ color: 'var(--orion-text-muted)' }}>{item.owner} · {item.providedBy}</div>
                </div>
              ))}
            </div>
          </details>

          {architectureOverview.comparativeSubCapabilities14 && (
            <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
              <summary className="cursor-pointer text-sm font-semibold">
                Matrice comparative des 14 sous-capacités
              </summary>
              <div className="mt-3 space-y-2">
                {architectureOverview.comparativeSubCapabilities14.map((item) => (
                  <div key={item.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                    <span>{item.id}. {item.label}</span>
                    <span className="font-mono-data" style={{ color: item.orionNative ? 'var(--orion-success)' : 'var(--orion-warning)' }}>
                      {item.reportedState}
                    </span>
                  </div>
                ))}
              </div>
            </details>
          )}

          {(architectureOverview.scenarios || architectureOverview.exceptionalCases || architectureOverview.protectionPillars) && (
            <details className="rounded-xl border p-4" style={{ borderColor: 'var(--orion-border)' }}>
              <summary className="cursor-pointer text-sm font-semibold">
                Scénarios, cas exceptionnels et piliers de protection
              </summary>
              <div className="mt-3 grid grid-cols-1 gap-4 sm:grid-cols-3">
                {architectureOverview.scenarios && (
                  <div>
                    <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>10 scénarios</h5>
                    <ol className="mt-2 space-y-1 text-xs">
                      {architectureOverview.scenarios.map((item, index) => <li key={item}>{index + 1}. {item}</li>)}
                    </ol>
                  </div>
                )}
                {architectureOverview.exceptionalCases && (
                  <div>
                    <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>12 cas exceptionnels</h5>
                    <ol className="mt-2 space-y-1 text-xs">
                      {architectureOverview.exceptionalCases.map((item, index) => <li key={item}>{index + 1}. {item}</li>)}
                    </ol>
                  </div>
                )}
                {architectureOverview.protectionPillars && (
                  <div>
                    <h5 className="text-xs font-semibold" style={{ color: 'var(--orion-accent)' }}>6 piliers</h5>
                    <ol className="mt-2 space-y-1 text-xs">
                      {architectureOverview.protectionPillars.map((item, index) => <li key={item}>{index + 1}. {item}</li>)}
                    </ol>
                  </div>
                )}
              </div>
            </details>
          )}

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
