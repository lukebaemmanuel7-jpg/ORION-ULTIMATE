import React from 'react';
import { Brain, Compass, Database, Home, MessageSquare, Mic, Puzzle, Settings, X } from 'lucide-react';
import type { OrionPageId } from '../contracts';
import { OrionEmblem } from './OrionEmblem';

interface OrionSidebarProps {
  currentPage: OrionPageId;
  onSelectPage: (page: OrionPageId) => void;
  mobileOpen: boolean;
  onCloseMobile: () => void;
}

const NAV_ITEMS = [
  { id: 'ACCUEIL' as const, label: 'Centre de commande', icon: Home },
  { id: 'MESSAGERIE' as const, label: 'Messagerie', icon: MessageSquare },
  { id: 'VOIX' as const, label: 'Assistant vocal', icon: Mic },
  { id: 'INTELLIGENCE' as const, label: 'Intelligence', icon: Brain },
  { id: 'MEMOIRE' as const, label: 'Mémoire', icon: Database },
  { id: 'MODULES' as const, label: 'Modules', icon: Puzzle },
  { id: 'MASTER_AGENT' as const, label: 'Missions', icon: Compass },
  { id: 'PARAMETRES' as const, label: 'Paramètres', icon: Settings },
];

export const OrionSidebar: React.FC<OrionSidebarProps> = ({
  currentPage, onSelectPage, mobileOpen, onCloseMobile,
}) => {
  const navContent = (
    <div className="sidebar-inner">
      <div className="sidebar-brand">
        <button type="button" className="brand-button" onClick={() => { onSelectPage('ACCUEIL'); onCloseMobile(); }}>
          <OrionEmblem size={30} />
          <span>ORION</span>
        </button>
        <button type="button" className="icon-button mobile-close" onClick={onCloseMobile} aria-label="Fermer la navigation">
          <X size={18} />
        </button>
      </div>
      <nav className="sidebar-nav" aria-label="Navigation principale">
        {NAV_ITEMS.map(({ id, label, icon: Icon }) => (
          <button key={id} type="button" className={`nav-item ${currentPage === id ? 'active' : ''}`}
            aria-current={currentPage === id ? 'page' : undefined}
            onClick={() => { onSelectPage(id); onCloseMobile(); }}>
            <Icon size={17} /><span>{label}</span>
          </button>
        ))}
      </nav>
      <div className="sidebar-foot">COMPRENDRE · ANTICIPER · ANALYSER · AGIR</div>
    </div>
  );

  return (
    <>
      <aside className="desktop-sidebar">{navContent}</aside>
      {mobileOpen && <div className="mobile-overlay" onClick={onCloseMobile}>
        <div className="mobile-sidebar" onClick={(event) => event.stopPropagation()}>{navContent}</div>
      </div>}
    </>
  );
};