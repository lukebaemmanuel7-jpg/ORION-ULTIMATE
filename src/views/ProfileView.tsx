import React from 'react';
import { User } from 'lucide-react';
import {
  AuthorityStorageStatus,
  OrionPreferences,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
} from '../core/types';
import { formatBytes } from '../core/OrionStorage';

interface ProfileViewProps {
  preferences: OrionPreferences;
  runtimeProfile: OrionRuntimeProfile | null;
  runtimeSnapshot: OrionRuntimeSnapshot;
  memoryCount: number;
  knowledgeCount: number;
  historyCount: number;
  taskCount: number;
  completedTaskCount: number;
  grantedCapabilities: number;
  totalCapabilities: number;
}

export const ProfileView: React.FC<ProfileViewProps> = ({
  preferences,
  runtimeProfile,
  runtimeSnapshot,
  memoryCount,
  knowledgeCount,
  historyCount,
  taskCount,
  completedTaskCount,
  grantedCapabilities,
  totalCapabilities,
}) => {
  const stats = [
    { label: 'Tâches', value: `${completedTaskCount}/${taskCount}` },
    { label: 'Faits mémoire', value: String(memoryCount) },
    { label: 'Connaissances', value: String(knowledgeCount) },
    { label: 'Messages', value: String(historyCount) },
    { label: 'Capacités actives', value: `${grantedCapabilities}/${totalCapabilities}` },
    { label: 'RAM navigateur', value: formatBytes(runtimeProfile?.totalRamBytes ?? null) },
  ];

  return (
    <div className="mx-auto w-full max-w-4xl space-y-8">
      {/* Identity header matching OrionProfileInterface */}
      <section
        className="flex flex-col items-center gap-5 rounded-2xl border p-6 sm:flex-row"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <div
          className="flex h-20 w-20 shrink-0 items-center justify-center rounded-full border"
          style={{
            backgroundColor: 'var(--orion-panel-deep)',
            borderColor: 'var(--orion-accent)',
            color: 'var(--orion-accent-bright)',
          }}
        >
          <User className="h-9 w-9" />
        </div>
        <div className="space-y-1 text-center sm:text-left">
          <h2 className="font-display text-xl font-bold">Utilisateur ORION</h2>
          <p className="text-xs" style={{ color: 'var(--orion-cyan)' }}>
            {preferences.termuxBridgeToken
              ? 'Profil local · Jeton Termux enregistré'
              : 'Profil local · Autonome dans le navigateur'}
          </p>
          <p className="text-xs tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
            État CORE : {runtimeSnapshot.ready ? 'Passerelle Qwen active' : 'CORE Web autonome'}
          </p>
        </div>
      </section>

      {/* 3x2 Real Statistics Grid */}
      <section className="space-y-3">
        <h3
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          Statistiques locales réelles
        </h3>
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
          {stats.map((stat) => (
            <div
              key={stat.label}
              className="rounded-2xl border p-5"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div
                className="font-mono-data text-2xl font-medium tabular-nums"
                style={{ color: 'var(--orion-accent-bright)' }}
              >
                {stat.value}
              </div>
              <div
                className="mt-1 text-[11px] font-semibold tracking-[0.1em] uppercase"
                style={{ color: 'var(--orion-text-muted)' }}
              >
                {stat.label}
              </div>
            </div>
          ))}
        </div>
      </section>

      {/* Authority & Hardware Honesty */}
      <section className="space-y-3">
        <h3
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          Identité fédérée &amp; matériel
        </h3>
        <div
          className="divide-y rounded-2xl border text-sm"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2 px-5 py-4">
            <span>Ancre d’autorité</span>
            <span className="font-mono-data text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              {preferences.authorityAnchorStatus === AuthorityStorageStatus.VALID &&
              preferences.authorityAnchor
                ? `${preferences.authorityAnchor.rootFingerprintSha256.slice(0, 16)}…`
                : 'Non provisionnée'}
            </span>
          </div>
          <div
            className="flex flex-wrap items-center justify-between gap-2 px-5 py-4"
            style={{ borderColor: 'var(--orion-border)' }}
          >
            <span>Protection matérielle Keystore</span>
            <span className="font-mono-data text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              Réservée à l’application Android native
            </span>
          </div>
          <div
            className="flex flex-wrap items-center justify-between gap-2 px-5 py-4"
            style={{ borderColor: 'var(--orion-border)' }}
          >
            <span>Cœurs CPU / Stockage dispo.</span>
            <span className="font-mono-data text-xs tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
              {runtimeProfile?.cpuCores ?? '—'} ·{' '}
              {formatBytes(runtimeProfile?.availableStorageBytes ?? null)}
            </span>
          </div>
        </div>
      </section>
    </div>
  );
};
