import React, { useMemo, useState } from 'react';
import { Search } from 'lucide-react';
import { ORION_AGENT_PERSONAS, OrionAgentPersona } from '../core/OrionAgentPersonaCatalog';

export const AgentsView: React.FC = () => {
  const [filter, setFilter] = useState('');
  const normalized = filter.trim().toLowerCase();

  const filtered = useMemo(() => {
    if (!normalized) return ORION_AGENT_PERSONAS;
    return ORION_AGENT_PERSONAS.filter((p) =>
      `${p.displayName} ${p.role} ${p.description} ${p.id}`.toLowerCase().includes(normalized)
    );
  }, [normalized]);

  const master = filtered.filter((p) => p.group === 'master');
  const specialists = filtered.filter((p) => p.group === 'specialist');
  const internals = filtered.filter((p) => p.group === 'internal');

  const renderGroup = (title: string, items: OrionAgentPersona[]) => {
    if (items.length === 0) return null;
    return (
      <section className="space-y-3">
        <h3
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          {title} ({items.length})
        </h3>
        <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
          {items.map((persona) => (
            <article
              key={persona.id}
              className="flex items-start gap-3.5 rounded-2xl border p-4"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor:
                  persona.group === 'master'
                    ? 'var(--orion-accent-bright)'
                    : 'var(--orion-border)',
              }}
            >
              <div
                className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full border text-lg"
                style={{
                  backgroundColor: 'var(--orion-panel-deep)',
                  borderColor:
                    persona.group === 'master'
                      ? 'var(--orion-accent-bright)'
                      : 'var(--orion-border)',
                  color:
                    persona.group === 'master'
                      ? 'var(--orion-accent-bright)'
                      : 'var(--orion-cyan-bright)',
                }}
              >
                {persona.symbol}
              </div>
              <div className="min-w-0 space-y-1">
                <div className="flex flex-wrap items-baseline gap-2">
                  <span
                    className="font-display text-sm font-semibold"
                    style={{
                      color:
                        persona.group === 'master'
                          ? 'var(--orion-accent-bright)'
                          : 'var(--orion-text)',
                    }}
                  >
                    {persona.displayName}
                  </span>
                  <span className="text-xs" style={{ color: 'var(--orion-cyan)' }}>
                    {persona.role}
                  </span>
                </div>
                <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                  {persona.description}
                </p>
              </div>
            </article>
          ))}
        </div>
      </section>
    );
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <section
        className="rounded-2xl border p-5"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <h2 className="font-display text-lg font-bold">
          Équipe complète — {ORION_AGENT_PERSONAS.length} facettes
        </h2>
        <p className="mt-1 text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
          1 autorité centrale (CORE), 20 spécialistes du catalogue et 3 adaptateurs exécutifs
          connectés dans ce client Web (conversation, memory, research) ainsi que le moteur
          déterministe Thoth. Conformément à l’architecture canonique d’ORION, chaque facette est
          subordonnée à CORE.
        </p>
      </section>

      <div className="relative">
        <Search
          className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2"
          style={{ color: 'var(--orion-text-muted)' }}
        />
        <input
          type="text"
          value={filter}
          onChange={(e) => setFilter(e.target.value)}
          placeholder="Filtrer les agents par nom ou rôle…"
          className="h-11 w-full rounded-xl border pl-10 pr-4 text-sm"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
            color: 'var(--orion-text)',
          }}
        />
      </div>

      {renderGroup('Master', master)}
      {renderGroup('Spécialistes', specialists)}
      {renderGroup('Internes', internals)}
    </div>
  );
};
