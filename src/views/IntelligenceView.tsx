import React from 'react';
import { RefreshCw } from 'lucide-react';
import {
  OrionModelCandidateHealth,
  OrionPageId,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
} from '../core/types';
import { evaluateModelCandidate, OrionModelCandidate } from '../core/OrionCore';
import { formatBytes } from '../core/OrionStorage';

interface IntelligenceViewProps {
  runtimeSnapshot: OrionRuntimeSnapshot;
  runtimeProfile: OrionRuntimeProfile | null;
  candidates: OrionModelCandidate[];
  healthSnapshot: Record<string, OrionModelCandidateHealth>;
  checking: boolean;
  onRefresh: () => void;
  onNavigate: (page: OrionPageId) => void;
}

export const IntelligenceView: React.FC<IntelligenceViewProps> = ({
  runtimeSnapshot,
  runtimeProfile,
  candidates,
  healthSnapshot,
  checking,
  onRefresh,
  onNavigate,
}) => {
  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-display text-2xl font-bold">État du moteur</h2>
          <p className="mt-1 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
            Diagnostic local du routeur modèle et ressources mesurées de l’environnement.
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
            Traitement local
          </h3>
          <p className="mt-2 text-sm leading-relaxed">
            Le CORE consulte d’abord la mémoire structurée et les connaissances locales avant la
            recherche distante Wikipédia FR et la génération par modèle.
          </p>
          <button
            type="button"
            onClick={() => onNavigate('MEMOIRE')}
            className="mt-3 text-xs font-semibold underline"
            style={{ color: 'var(--orion-accent)' }}
          >
            Ouvrir la mémoire locale
          </button>
        </section>
      </div>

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
              ['Appareil', runtimeProfile.androidModel ?? 'Navigateur'],
              ['Android', runtimeProfile.androidVersion ?? 'Non raccordé'],
              ['Cœurs CPU', `${runtimeProfile.cpuCores}`],
              ['RAM totale', formatBytes(runtimeProfile.totalRamBytes)],
              ['RAM libre', formatBytes(runtimeProfile.availableRamBytes)],
              ['Quota Web', formatBytes(runtimeProfile.availableStorageBytes)],
              [
                'Stockage Termux libre',
                runtimeProfile.termuxTelemetryAvailable
                  ? formatBytes(runtimeProfile.termuxStorageFreeBytes ?? null)
                  : 'Non raccordé',
              ],
              [
                'Batterie',
                runtimeProfile.batteryPercent === null ? 'Indisponible' : `${runtimeProfile.batteryPercent}%`,
              ],
              [
                'Température batterie',
                runtimeProfile.batteryTemperatureCelsius == null
                  ? 'Indisponible'
                  : `${runtimeProfile.batteryTemperatureCelsius.toFixed(1)} °C`,
              ],
              [
                'Température système max.',
                runtimeProfile.thermalZones?.length
                  ? `${Math.max(...runtimeProfile.thermalZones.map((zone) => zone.temperatureCelsius)).toFixed(1)} °C`
                  : 'Indisponible',
              ],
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
    </div>
  );
};
