import React, { useState } from 'react';
import { Menu, Radio, ShieldCheck } from 'lucide-react';
import { OrionSidebar } from './components/OrionSidebar';
import { OrionEmblem } from './components/OrionEmblem';
import type { OrionPageId, OrionThemeId } from './contracts';

const TITLES: Record<OrionPageId, string> = {
  ACCUEIL: 'Centre de commande',
  MESSAGERIE: 'Messagerie',
  VOIX: 'Assistant vocal',
  INTELLIGENCE: 'Intelligence',
  MEMOIRE: 'Mémoire',
  MODULES: 'Modules',
  MASTER_AGENT: 'Missions',
  PARAMETRES: 'Paramètres',
};

const THEMES: OrionThemeId[] = ['JARVIS', 'FUTURISTE', 'MINIMALISTE', 'PERSONNALISE'];

export default function App() {
  const [page, setPage] = useState<OrionPageId>('ACCUEIL');
  const [theme, setTheme] = useState<OrionThemeId>('JARVIS');
  const [mobileOpen, setMobileOpen] = useState(false);

  return (
    <div className="orion-shell" data-orion-theme={theme}>
      <OrionSidebar currentPage={page} onSelectPage={setPage} mobileOpen={mobileOpen}
        onCloseMobile={() => setMobileOpen(false)} />
      <main className="main-panel">
        <header className="topbar">
          <button className="icon-button mobile-menu" onClick={() => setMobileOpen(true)} aria-label="Ouvrir la navigation">
            <Menu size={20} />
          </button>
          <div><p className="eyebrow">ORION · INTERFACE WEB</p><h1>{TITLES[page]}</h1></div>
          <label className="theme-picker"><span>THÈME</span>
            <select value={theme} onChange={(event) => setTheme(event.target.value as OrionThemeId)}>
              {THEMES.map((value) => <option key={value} value={value}>{value}</option>)}
            </select>
          </label>
        </header>

        <section className="welcome-panel">
          <OrionEmblem size={72} />
          <div>
            <p className="eyebrow">CLIENT DE PRÉSENTATION</p>
            <h2>{page === 'ACCUEIL' ? 'Comprendre. Anticiper. Analyser. Agir.' : TITLES[page]}</h2>
            <p className="muted">La couche visuelle React est isolée. Elle n'exécute aucune mission et ne possède aucune mémoire autonome.</p>
          </div>
        </section>

        <section className="connection-panel" aria-live="polite">
          <div className="status-heading"><Radio size={18} /><strong>Connexion au CORE</strong></div>
          <span className="status-pill"><span className="status-dot" /> NON CONNECTÉ</span>
          <p className="muted">Le contrat d'API du runtime doit être vérifié avant d'activer la messagerie, la mémoire, la recherche ou les commandes. Aucun endpoint n'est supposé ici.</p>
          <div className="guardrail"><ShieldCheck size={17} /><span>Gouvernance prévue : CORE unique · permissions explicites · exécution séquentielle.</span></div>
        </section>
      </main>
    </div>
  );
}