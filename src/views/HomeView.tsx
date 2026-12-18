import React from 'react';
import {
  Activity,
  Brain,
  Database,
  MessageSquare,
  Mic,
  Puzzle,
  Settings,
} from 'lucide-react';
import { OrionPageId, OrionRuntimeSnapshot } from '../core/types';
import { OrionEmblem } from '../components/OrionEmblem';

interface HomeViewProps {
  runtimeSnapshot: OrionRuntimeSnapshot;
  onNavigate: (page: OrionPageId) => void;
  onOpenRuntimeControls: () => void;
  onSpeakGreeting: () => void;
  memoryCount: number;
  knowledgeCount: number;
  historyCount: number;
}

export const HomeView: React.FC<HomeViewProps> = ({
  runtimeSnapshot,
  onNavigate,
  onOpenRuntimeControls,
  onSpeakGreeting,
  memoryCount,
  knowledgeCount,
  historyCount,
}) => {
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
      title: 'Assistant vocal',
      description: 'Reconnaissance vocale et synthèse vocale en français.',
      meta: 'fr-FR',
      icon: Mic,
      action: () => onNavigate('VOIX'),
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
      description: 'Mémoire structurée, base de connaissances et historique local.',
      meta: `${memoryCount} fait${memoryCount > 1 ? 's' : ''} · ${knowledgeCount} source${knowledgeCount > 1 ? 's' : ''}`,
      icon: Database,
      action: () => onNavigate('MEMOIRE'),
    },
    {
      title: 'Modules',
      description: 'Recherche Wikipédia FR, Master Agent, import de documents et capacités.',
      meta: 'Architecture modulaire',
      icon: Puzzle,
      action: () => onNavigate('MODULES'),
    },
    {
      title: 'Paramètres',
      description: 'Thèmes visuels, liaison Termux, racine d’autorité et sauvegarde chiffrée.',
      meta: 'ORIONBK1',
      icon: Settings,
      action: () => onNavigate('PARAMETRES'),
    },
  ];

  return (
    <div className="mx-auto w-full max-w-5xl space-y-8">
      {/* Orbital Hero Anchor */}
      <section
        className="flex flex-col items-center justify-between gap-6 rounded-2xl border p-8 sm:flex-row"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <div className="space-y-2 text-center sm:text-left">
          <h2 className="font-display text-2xl font-bold tracking-tight sm:text-3xl">
            Centre de commande
          </h2>
          <p className="max-w-xl text-sm leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Assistant personnel francophone local-first. Touchez l’emblème ORION pour lancer le
            message vocal d’accueil ou sélectionnez un module ci-dessous.
          </p>
          <div
            className="flex flex-wrap items-center justify-center gap-2 pt-1 text-xs tabular-nums sm:justify-start"
            style={{ color: 'var(--orion-text-muted)' }}
          >
            <span>{memoryCount} faits mémorisés</span>
            <span aria-hidden="true">·</span>
            <span>{knowledgeCount} connaissances</span>
            <span aria-hidden="true">·</span>
            <span>{historyCount} messages</span>
          </div>
        </div>

        <button
          type="button"
          onClick={onSpeakGreeting}
          className="group flex shrink-0 flex-col items-center justify-center gap-2 rounded-full border p-5 transition-transform duration-150 hover:scale-[1.03] active:scale-[0.98]"
          style={{
            backgroundColor: 'var(--orion-bg)',
            borderColor: 'var(--orion-accent-border)',
          }}
          aria-label="Activer le message vocal d'accueil ORION"
        >
          <OrionEmblem size={76} />
          <span
            className="font-display text-xs font-bold tracking-widest"
            style={{ color: 'var(--orion-accent)' }}
          >
            ORION
          </span>
        </button>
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
                    style={{ color: 'var(--orion-accent)' }}
                  >
                    {card.title}
                  </h3>
                  <Icon className="h-4 w-4 shrink-0 opacity-80" />
                </div>
                <p className="text-sm leading-relaxed" style={{ color: 'var(--orion-text)' }}>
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
