import React, { useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { isAllowedSecureEndpoint } from '../core/OrionApiAdapter';

interface SyncViewProps {
  onNotify: (message: string) => void;
}

export const SyncView: React.FC<SyncViewProps> = ({ onNotify }) => {
  const [endpoint, setEndpoint] = useState('http://127.0.0.1:8002/v1/sync');

  const handleSync = (event: React.FormEvent) => {
    event.preventDefault();
    const cleaned = endpoint.trim();
    if (!isAllowedSecureEndpoint(cleaned)) {
      onNotify(
        'Endpoint refusé : utilisez HTTPS ou HTTP loopback (localhost / 127.0.0.1) uniquement.'
      );
      return;
    }
    onNotify(
      'Aucun lot en attente. La synchronisation complète nécessite un pair appairé et un coordinateur HTTPS signé.'
    );
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <section className="space-y-3">
        <h2
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          Lots en attente
        </h2>
        <div
          className="rounded-2xl border p-5 text-sm"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
            color: 'var(--orion-text-muted)',
          }}
        >
          Aucun lot de synchronisation en attente dans ce client Web.
        </div>
      </section>

      <section className="space-y-3">
        <h2
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          Configuration du point de terminaison
        </h2>
        <form
          onSubmit={handleSync}
          className="space-y-4 rounded-2xl border p-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <label className="block space-y-1.5 text-xs">
            <span style={{ color: 'var(--orion-text-muted)' }}>
              Endpoint HTTPS ou loopback uniquement
            </span>
            <input
              type="url"
              value={endpoint}
              onChange={(e) => setEndpoint(e.target.value)}
              placeholder="https://endpoint.example/v1/sync"
              className="h-11 w-full rounded-xl border px-3 font-mono-data text-sm"
              style={{
                backgroundColor: 'var(--orion-panel-deep)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </label>
          <button
            type="submit"
            className="flex h-11 items-center justify-center gap-2 rounded-xl px-5 text-sm font-semibold whitespace-nowrap"
            style={{
              backgroundColor: 'var(--orion-accent)',
              color: 'var(--orion-accent-ink)',
            }}
          >
            <RefreshCw className="h-4 w-4" />
            Vérifier la synchronisation
          </button>
        </form>
      </section>

      <section
        className="rounded-2xl border p-5 text-xs leading-relaxed"
        style={{
          backgroundColor: 'var(--orion-panel-deep)',
          borderColor: 'var(--orion-border)',
          color: 'var(--orion-text-muted)',
        }}
      >
        <strong style={{ color: 'var(--orion-cyan-bright)' }}>
          Prérequis sécurité :
        </strong>{' '}
        aucune donnée personnelle n’est transmise automatiquement. La synchronisation multi-appareils
        complète requiert un pair appairé avec permission <span className="font-mono-data">sync:read</span>{' '}
        et un transport HTTPS authentifié.
      </section>
    </div>
  );
};
