import React from 'react';
import {
  Activity,
  Brain,
  Database,
  MessageSquare,
  Mic,
  Palette,
  Puzzle,
  Settings,
  Shield,
  Users,
} from 'lucide-react';
import { OrionPageId, OrionRuntimeProfile, OrionRuntimeSnapshot } from '../core/types';
import { OrionOrb } from '../components/OrionOrb';

interface HomeViewProps {
  runtimeSnapshot: OrionRuntimeSnapshot;
  runtimeProfile: OrionRuntimeProfile | null;
  onNavigate: (page: OrionPageId) => void;
  onOpenRuntimeControls: () => void;
  onSpeakGreeting: () => void;
  memoryCount: number;
  knowledgeCount: number;
  historyCount: number;
}

export const HomeView: React.FC<HomeViewProps> = ({
  runtimeSnapshot,
  runtimeProfile,
  onNavigate,
  onOpenRuntimeControls,
  onSpeakGreeting,
  memoryCount,
  knowledgeCount,
  historyCount,
}) => {
  const ramLabel =
    runtimeProfile?.totalRamBytes != null
      ? `${(runtimeProfile.totalRamBytes / (1024 * 1024 * 1024)).toFixed(0)} Go`
      : '—';
  const cpuLabel =
    runtimeProfile?.cpuCores != null ? `${runtimeProfile.cpuCores} cœurs` : '—';
  const batteryLabel =
    runtimeProfile?.batteryPercent != null ? `${runtimeProfile.batteryPercent}%` : '—';

  const quickActions: Array<{
    id: OrionPageId;
    label: string;
    icon: React.FC<{ className?: string }>;
  }> = [
    { id: 'MESSAGERIE', label: 'Messages', icon: MessageSquare },
    { id: 'MODULES', label: 'Modules', icon: Puzzle },
    { id: 'ATELIER', label: 'Atelier', icon: Palette },
    { id: 'REUNION', label: 'Réunion', icon: Users },
    { id: 'VOIX', label: 'Voix', icon: Mic },
  ];

  const cards = [
    {
      title: "Environnement d'exécution",
      description: runtimeSnapshot.detail,
      meta: runtimeSnapshot.ready ? 'Passerelle prête' : 'Mode autonome',
      icon: Activity,
      action: onOpenRuntimeControls,
    },
    {
      title: 'Messagerie',
      description: 'Communiquer avec ORION et enregistrer des informations explicites.',
      meta: `${historyCount} message${historyCount > 1 ? 's' : ''}`,
      icon: MessageSquare,
      action: () => onNavigate('MESSAGERIE'),
    },
    {
      title: 'Atelier & Hologramme',
      description: 'Orbe orbital interactif, extraits de code et sources locales RAG.',
      meta: `${knowledgeCount} source${knowledgeCount > 1 ? 's' : ''}`,
      icon: Palette,
      action: () => onNavigate('ATELIER'),
    },
    {
      title: 'Think Tank (Réunion)',
      description: 'Consultation séquentielle multi-spécialistes orchestrée par CORE.',
      meta: 'ATHENA · SESHAT · THOTH · HARMONIA',
      icon: Users,
      action: () => onNavigate('REUNION'),
    },
    {
      title: 'Intelligence',
      description: 'État du moteur local, profil matériel mesuré et routeur IA.',
      meta: 'Passerelle Qwen / Termux',
      icon: Brain,
      action: () => onNavigate('INTELLIGENCE'),
    },
    {
      title: 'Mémoire',
      description: 'Mémoire structurée (personnelle & mission), RAG et historique local.',
      meta: `${memoryCount} fait${memoryCount > 1 ? 's' : ''} · ${knowledgeCount} source${knowledgeCount > 1 ? 's' : ''}`,
      icon: Database,
      action: () => onNavigate('MEMOIRE'),
    },
    {
      title: 'Vault & Sécurité',
      description: 'Présence des secrets appairés, empreinte d’autorité et sauvegardes ORIONBK1.',
      meta: 'Zéro valeur affichée',
      icon: Shield,
      action: () => onNavigate('VAULT'),
    },
    {
      title: 'Paramètres',
      description: 'Thèmes visuels, consentements explicites, liaison Termux et installation PWA.',
      meta: 'ORION-ULTIMATE v0.4',
      icon: Settings,
      action: () => onNavigate('PARAMETRES'),
    },
  ];

  return (
    <div className="mx-auto w-full max-w-5xl space-y-8">
      {/* Animated Orbital Hero ported from OrionHomeInterface.kt */}
      <section
        className="flex flex-col items-center rounded-2xl border px-6 py-8 text-center"
        style={{
          backgroundColor: 'var(--orion-panel-deep)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <button
          type="button"
          onClick={onSpeakGreeting}
          className="group relative flex items-center justify-center rounded-full transition-transform duration-150 hover:scale-[1.02] active:scale-[0.98]"
          aria-label="Activer le message vocal d'accueil ORION"
        >
          <OrionOrb size={216} />
        </button>

        <h2
          className="mt-4 font-display text-2xl font-normal tracking-[0.26em] sm:text-3xl"
          style={{ color: 'var(--orion-text)' }}
        >
          ORION
        </h2>
        <p
          className="mt-1.5 text-xs tracking-[0.16em]"
          style={{ color: 'var(--orion-text-muted)' }}
        >
          Comprendre · Anticiper · Analyser · Agir
        </p>

        {/* 2x2 Real Measured Stats Grid */}
        <div className="mt-7 grid w-full max-w-2xl grid-cols-2 gap-3 sm:grid-cols-4">
          {[
            { label: 'CPU', value: cpuLabel, accent: 'var(--orion-accent-bright)' },
            { label: 'RAM navigateur', value: ramLabel, accent: 'var(--orion-accent-bright)' },
            { label: 'Batterie', value: batteryLabel, accent: 'var(--orion-cyan-bright)' },
            {
              label: 'ORION',
              value: runtimeSnapshot.ready ? 'Prêt' : 'Autonome',
              accent: runtimeSnapshot.ready ? 'var(--orion-success)' : 'var(--orion-cyan)',
            },
          ].map((stat) => (
            <div
              key={stat.label}
              className="rounded-2xl border p-4 text-left"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div
                className="font-mono-data text-lg font-medium tabular-nums sm:text-xl"
                style={{ color: stat.accent }}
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

        {/* 5 Circular Quick Actions matching OrionHomeInterface */}
        <div className="mt-7 flex flex-wrap items-center justify-center gap-3 sm:gap-4">
          {quickActions.map((item) => {
            const Icon = item.icon;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onNavigate(item.id)}
                className="group flex flex-col items-center gap-1.5"
                aria-label={item.label}
              >
                <span
                  className="flex h-14 w-14 items-center justify-center rounded-full border transition-colors"
                  style={{
                    backgroundColor: 'var(--orion-accent-soft)',
                    borderColor: 'var(--orion-border-strong)',
                    color: 'var(--orion-accent-bright)',
                  }}
                >
                  <Icon className="h-5 w-5" />
                </span>
                <span
                  className="text-[11px] font-medium"
                  style={{ color: 'var(--orion-text-dim)' }}
                >
                  {item.label}
                </span>
              </button>
            );
          })}
        </div>
      </section>

      {/* Command Grid */}
      <section className="grid grid-cols-1 gap-4 md:grid-cols-2">
        {cards.map((card) => {
          const Icon = card.icon;
          return (
            <button
              key={card.title}
              type="button"
              onClick={card.action}
              className="flex flex-col justify-between rounded-2xl border p-5 text-left transition-colors duration-150 hover:opacity-95"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="space-y-2">
                <div className="flex items-center justify-between gap-3">
                  <h3
                    className="font-display text-base font-semibold tracking-tight"
                    style={{ color: 'var(--orion-cyan-bright)' }}
                  >
                    {card.title}
                  </h3>
                  <Icon className="h-4 w-4 shrink-0 opacity-80" />
                </div>
                <p className="text-sm leading-relaxed" style={{ color: 'var(--orion-text-dim)' }}>
                  {card.description}
                </p>
              </div>
              <div
                className="mt-4 text-xs tabular-nums"
                style={{ color: 'var(--orion-text-muted)' }}
              >
                {card.meta}
              </div>
            </button>
          );
        })}
      </section>
    </div>
  );
};
