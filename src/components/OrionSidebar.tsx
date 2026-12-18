import React from 'react';
import {
  Brain,
  Compass,
  Database,
  Home,
  MessageSquare,
  Mic,
  Puzzle,
  Settings,
  X,
} from 'lucide-react';
import { OrionPageId } from '../core/types';
import { OrionEmblem } from './OrionEmblem';

interface NavItem {
  id: OrionPageId;
  label: string;
  icon: React.FC<{ className?: string }>;
}

const NAV_ITEMS: NavItem[] = [
  { id: 'ACCUEIL', label: 'Centre de commande', icon: Home },
  { id: 'MESSAGERIE', label: 'Messagerie', icon: MessageSquare },
  { id: 'VOIX', label: 'Assistant vocal', icon: Mic },
  { id: 'INTELLIGENCE', label: 'Intelligence', icon: Brain },
  { id: 'MEMOIRE', label: 'Mémoire', icon: Database },
  { id: 'MODULES', label: 'Modules', icon: Puzzle },
  { id: 'MASTER_AGENT', label: 'Master Agent', icon: Compass },
  { id: 'PARAMETRES', label: 'Paramètres', icon: Settings },
];

interface OrionSidebarProps {
  currentPage: OrionPageId;
  onSelectPage: (page: OrionPageId) => void;
  mobileOpen: boolean;
  onCloseMobile: () => void;
  memoryCount: number;
  knowledgeCount: number;
  historyCount: number;
}

export const OrionSidebar: React.FC<OrionSidebarProps> = ({
  currentPage,
  onSelectPage,
  mobileOpen,
  onCloseMobile,
  memoryCount,
  knowledgeCount,
  historyCount,
}) => {
  const navContent = (
    <div
      className="flex h-full flex-col border-r"
      style={{
        backgroundColor: 'var(--orion-panel)',
        borderColor: 'var(--orion-border)',
      }}
    >
      <div
        className="flex h-16 items-center justify-between border-b px-5"
        style={{ borderColor: 'var(--orion-border)' }}
      >
        <button
          type="button"
          onClick={() => {
            onSelectPage('ACCUEIL');
            onCloseMobile();
          }}
          className="flex items-center gap-3 text-left whitespace-nowrap shrink-0"
        >
          <OrionEmblem size={30} />
          <span
            className="font-display text-base font-bold tracking-tight"
            style={{ color: 'var(--orion-accent)' }}
          >
            ORION
          </span>
        </button>
        <button
          type="button"
          onClick={onCloseMobile}
          className="flex h-9 w-9 items-center justify-center rounded-lg border lg:hidden"
          style={{
            borderColor: 'var(--orion-border)',
            color: 'var(--orion-text-muted)',
          }}
          aria-label="Fermer la navigation"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      <nav className="flex-1 overflow-y-auto px-3 py-4" aria-label="Navigation principale">
        <ul className="space-y-1">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const active = currentPage === item.id;
            return (
              <li key={item.id}>
                <button
                  type="button"
                  onClick={() => {
                    onSelectPage(item.id);
                    onCloseMobile();
                  }}
                  className="flex w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-sm font-medium transition-colors whitespace-nowrap"
                  style={{
                    backgroundColor: active ? 'var(--orion-accent-soft)' : 'transparent',
                    color: active ? 'var(--orion-accent)' : 'var(--orion-text)',
                  }}
                >
                  <Icon className="h-4 w-4 shrink-0" />
                  <span className="truncate">{item.label}</span>
                </button>
              </li>
            );
          })}
        </ul>
      </nav>

      <div
        className="border-t px-5 py-4 text-xs"
        style={{
          borderColor: 'var(--orion-border)',
          color: 'var(--orion-text-muted)',
        }}
      >
        <div className="flex items-center justify-between gap-2 tabular-nums">
          <span>Mémoire</span>
          <span className="font-mono-data">{memoryCount}</span>
        </div>
        <div className="mt-1.5 flex items-center justify-between gap-2 tabular-nums">
          <span>Connaissances</span>
          <span className="font-mono-data">{knowledgeCount}</span>
        </div>
        <div className="mt-1.5 flex items-center justify-between gap-2 tabular-nums">
          <span>Messages</span>
          <span className="font-mono-data">{historyCount}</span>
        </div>
      </div>
    </div>
  );

  return (
    <>
      {/* Desktop persistent sidebar */}
      <aside className="hidden w-64 shrink-0 lg:block">{navContent}</aside>

      {/* Mobile slide-over drawer */}
      {mobileOpen && (
        <div
          className="fixed inset-0 z-40 flex lg:hidden"
          style={{ backgroundColor: 'rgba(2, 6, 15, 0.7)' }}
          onClick={onCloseMobile}
        >
          <div className="h-full w-64 max-w-[82vw]" onClick={(e) => e.stopPropagation()}>
            {navContent}
          </div>
        </div>
      )}
    </>
  );
};
