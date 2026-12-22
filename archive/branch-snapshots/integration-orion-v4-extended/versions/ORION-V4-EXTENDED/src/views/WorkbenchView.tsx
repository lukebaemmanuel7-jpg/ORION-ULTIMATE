import React, { useState } from 'react';
import { Check, Copy, ImageOff } from 'lucide-react';
import { OrionKnowledgeItem } from '../core/types';
import { OrionOrb } from '../components/OrionOrb';

interface WorkbenchViewProps {
  knowledge: OrionKnowledgeItem[];
  onNotify: (message: string) => void;
}

type WorkbenchTab = 'HOLOGRAMME' | 'CODE' | 'SOURCES' | 'IMAGE';

const SAMPLE_SNIPPET = `// Contrat canonique ORION : exécution séquentielle sous contrôle de CORE
const masterAgent = new OrionMasterAgent(specialists, { maxParallelism: 1 });
const result = await core.orchestrateRequest(
  "Recherche les notes locales et prépare une synthèse concise."
);`;

export const WorkbenchView: React.FC<WorkbenchViewProps> = ({ knowledge, onNotify }) => {
  const [tab, setTab] = useState<WorkbenchTab>('HOLOGRAMME');
  const [copied, setCopied] = useState(false);

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(SAMPLE_SNIPPET);
      setCopied(true);
      onNotify('Extrait copié dans le presse-papiers.');
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      onNotify('Impossible de copier automatiquement dans ce navigateur.');
    }
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      {/* Interactive Tabs matching OrionWorkbenchInterface */}
      <div
        role="tablist"
        aria-label="Sections de l'atelier"
        className="flex flex-wrap gap-1 rounded-2xl border p-1.5"
        style={{
          backgroundColor: 'var(--orion-panel-deep)',
          borderColor: 'var(--orion-border)',
        }}
      >
        {(
          [
            ['HOLOGRAMME', 'Hologramme'],
            ['CODE', 'Code'],
            ['SOURCES', `Sources (${knowledge.length})`],
            ['IMAGE', 'Image'],
          ] as Array<[WorkbenchTab, string]>
        ).map(([id, label]) => {
          const active = tab === id;
          return (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setTab(id)}
              className="rounded-xl px-4 py-2 text-xs font-semibold tracking-wider uppercase whitespace-nowrap transition-colors"
              style={{
                backgroundColor: active ? 'var(--orion-accent)' : 'transparent',
                color: active ? 'var(--orion-accent-ink)' : 'var(--orion-text-muted)',
              }}
            >
              {label}
            </button>
          );
        })}
      </div>

      {tab === 'HOLOGRAMME' && (
        <section
          className="flex flex-col items-center justify-center rounded-2xl border px-6 py-12 text-center"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border-strong)',
          }}
        >
          <OrionOrb size={240} />
          <h2
            className="mt-6 font-display text-sm font-bold tracking-[0.16em] uppercase"
            style={{ color: 'var(--orion-cyan-bright)' }}
          >
            Orbe orbital ORION
          </h2>
          <p className="mt-2 max-w-md text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Rendu Canvas local temps réel (trois orbites contra-rotatives et arcs télémétriques
            cyan / violet). Respecte automatiquement la préférence système de réduction des animations.
          </p>
        </section>
      )}

      {tab === 'CODE' && (
        <section
          className="rounded-2xl border p-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="mb-3 flex items-center justify-between gap-3">
            <h2
              className="font-display text-xs font-bold tracking-[0.16em] uppercase"
              style={{ color: 'var(--orion-cyan)' }}
            >
              Contrat TypeScript — CORE &amp; Master Agent
            </h2>
            <button
              type="button"
              onClick={() => void handleCopy()}
              className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-medium whitespace-nowrap"
              style={{
                borderColor: 'var(--orion-border-strong)',
                color: 'var(--orion-accent-bright)',
              }}
            >
              {copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
              {copied ? 'Copié' : 'Copier'}
            </button>
          </div>
          <pre
            className="overflow-x-auto rounded-xl border p-4 font-mono-data text-xs leading-relaxed"
            style={{
              backgroundColor: 'var(--orion-panel-deep)',
              borderColor: 'var(--orion-border-dim)',
              color: 'var(--orion-cyan-bright)',
            }}
          >
            <code>{SAMPLE_SNIPPET}</code>
          </pre>
        </section>
      )}

      {tab === 'SOURCES' && (
        <section className="space-y-3">
          {knowledge.length === 0 ? (
            <div
              className="rounded-2xl border p-6 text-sm"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text-muted)',
              }}
            >
              Aucune source locale importée. Utilisez la page Modules pour importer des documents
              (.txt, .md, .csv, .json, .xml, .docx, .xlsx, .pptx) ou autoriser la recherche Wikipédia FR.
            </div>
          ) : (
            knowledge.map((item, idx) => (
              <article
                key={`${item.title}-${idx}`}
                className="rounded-2xl border p-5"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <h3
                  className="font-display text-sm font-semibold"
                  style={{ color: 'var(--orion-cyan-bright)' }}
                >
                  {item.title}
                </h3>
                <p className="mt-1.5 text-xs leading-relaxed" style={{ color: 'var(--orion-text-dim)' }}>
                  {item.content.length > 280 ? `${item.content.slice(0, 280)}…` : item.content}
                </p>
                {item.source && (
                  <p className="mt-2 font-mono-data text-[11px] break-all" style={{ color: 'var(--orion-text-muted)' }}>
                    {item.source}
                  </p>
                )}
              </article>
            ))
          )}
        </section>
      )}

      {tab === 'IMAGE' && (
        <section
          className="flex flex-col items-center justify-center rounded-2xl border px-6 py-14 text-center"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <ImageOff className="h-8 w-8 opacity-60" style={{ color: 'var(--orion-cyan)' }} />
          <h2 className="mt-4 font-display text-base font-semibold">
            Générateur d’images non connecté
          </h2>
          <p className="mt-2 max-w-md text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Aucun moteur de diffusion local ou distant n’est branché dans ce client Web. Aucune
            image simulée n’est présentée comme une génération réelle.
          </p>
        </section>
      )}
    </div>
  );
};
