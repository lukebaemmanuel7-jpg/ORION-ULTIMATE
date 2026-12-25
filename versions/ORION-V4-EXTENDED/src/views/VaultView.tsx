import React, { useState } from 'react';
import { Shield, Trash2 } from 'lucide-react';
import { AuthorityStorageStatus, OrionPreferences } from '../core/types';
import { OrionModal } from '../components/OrionModal';

interface VaultViewProps {
  preferences: OrionPreferences;
  onClearBridgeToken: () => void;
  onClearAuthorityAnchor: () => void;
}

type ClearTarget = 'TOKEN' | 'AUTHORITY' | null;

export const VaultView: React.FC<VaultViewProps> = ({
  preferences,
  onClearBridgeToken,
  onClearAuthorityAnchor,
}) => {
  const [clearTarget, setClearTarget] = useState<ClearTarget>(null);

  const slots = [
    {
      id: 'TOKEN' as const,
      label: 'Jeton passerelle Termux',
      description: 'Jeton Bearer 32 octets envoyé uniquement sur localhost / loopback.',
      present: Boolean(preferences.termuxBridgeToken),
      canClear: Boolean(preferences.termuxBridgeToken),
    },
    {
      id: 'RUNTIME' as const,
      label: 'Identifiant runtime Termux',
      description: 'Identifiant épinglé de l’instance Termux appairée.',
      present: Boolean(preferences.termuxRuntimeId),
      canClear: false,
    },
    {
      id: 'AUTHORITY' as const,
      label: 'Racine d’autorité fédérée',
      description: 'Empreinte SHA-256 approuvée hors bande (révocation désactivée sans manifeste signé).',
      present:
        preferences.authorityAnchorStatus === AuthorityStorageStatus.VALID &&
        Boolean(preferences.authorityAnchor),
      canClear: Boolean(preferences.authorityAnchor),
    },
  ];

  return (
    <div className="mx-auto w-full max-w-4xl space-y-8">
      {/* Honest Encryption Summary */}
      <section
        className="rounded-2xl border p-5"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border-strong)',
        }}
      >
        <div className="flex items-center gap-2.5">
          <Shield className="h-5 w-5 shrink-0" style={{ color: 'var(--orion-accent-bright)' }} />
          <h2 className="font-display text-lg font-bold">Vault — État du stockage sécurisé</h2>
        </div>
        <p className="mt-2 text-sm leading-relaxed" style={{ color: 'var(--orion-text-dim)' }}>
          En environnement Web, les préférences locales sont isolées par origine dans{' '}
          <span className="font-mono-data">localStorage</span> (non chiffré au repos par un
          Keystore matériel). Les exports de données sont chiffrés en{' '}
          <span className="font-mono-data">ORIONBK1</span> (PBKDF2-SHA256 · 210 000 itérations ·
          AES-256-GCM).
        </p>
      </section>

      {/* Secret Presence Slots (never showing secret values!) */}
      <section className="space-y-3">
        <h3
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          Emplacements sensibles (présence uniquement)
        </h3>
        <div className="space-y-3">
          {slots.map((slot) => (
            <div
              key={slot.id}
              className="flex flex-col justify-between gap-4 rounded-2xl border p-5 sm:flex-row sm:items-center"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="min-w-0 space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-display text-sm font-semibold">{slot.label}</span>
                  <span
                    className="font-mono-data text-[11px] font-semibold tracking-wider uppercase"
                    style={{
                      color: slot.present ? 'var(--orion-success)' : 'var(--orion-text-muted)',
                    }}
                  >
                    {slot.present ? 'Présent' : 'Absent'}
                  </span>
                </div>
                <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                  {slot.description}
                </p>
              </div>
              {slot.canClear && (
                <button
                  type="button"
                  onClick={() => setClearTarget(slot.id === 'TOKEN' ? 'TOKEN' : 'AUTHORITY')}
                  className="flex h-9 shrink-0 items-center justify-center gap-1.5 rounded-xl border px-3.5 text-xs font-semibold whitespace-nowrap"
                  style={{
                    borderColor: 'rgba(255, 59, 48, 0.4)',
                    color: 'var(--orion-danger)',
                  }}
                >
                  <Trash2 className="h-3.5 w-3.5" />
                  Effacer
                </button>
              )}
            </div>
          ))}
        </div>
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
          Ce que le Vault n’affiche jamais :
        </strong>{' '}
        la valeur brute des jetons, empreintes secrètes ou phrases secrètes de sauvegarde, afin de
        réduire les risques de fuite visuelle ou par capture d’écran.
      </section>

      <OrionModal
        open={clearTarget !== null}
        title={
          clearTarget === 'TOKEN'
            ? 'Effacer le jeton passerelle Termux ?'
            : 'Effacer la racine d’autorité locale ?'
        }
        onClose={() => setClearTarget(null)}
        footer={
          <>
            <button
              type="button"
              onClick={() => setClearTarget(null)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="button"
              onClick={() => {
                if (clearTarget === 'TOKEN') onClearBridgeToken();
                if (clearTarget === 'AUTHORITY') onClearAuthorityAnchor();
                setClearTarget(null);
              }}
              className="rounded-xl px-4 py-2 text-sm font-semibold text-white"
              style={{ backgroundColor: '#ff3b30' }}
            >
              Effacer
            </button>
          </>
        }
      >
        <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
          Cette action supprime immédiatement l’entrée locale dans ce navigateur. Elle est
          irréversible côté client.
        </p>
      </OrionModal>
    </div>
  );
};
