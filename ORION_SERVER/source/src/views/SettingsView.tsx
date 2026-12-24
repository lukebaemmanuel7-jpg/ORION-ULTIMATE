import React, { useRef, useState } from 'react';
import { Download, KeyRound, ShieldCheck, Upload } from 'lucide-react';
import {
  AuthorityStorageStatus,
  BackupConflictPolicy,
  ORION_THEMES,
  OrionPageId,
  OrionPreferences,
  OrionThemeId,
} from '../core/types';
import { isValidSha256Hex, isValidTermuxBridgeToken } from '../core/OrionStorage';
import { MIN_BACKUP_PASSPHRASE_LENGTH } from '../core/OrionDataBackup';
import { OrionModal } from '../components/OrionModal';
import { PWAInstallButton } from '../components/PWAInstallButton';

interface SettingsViewProps {
  preferences: OrionPreferences;
  onChangeTheme: (theme: OrionThemeId) => void;
  onSaveBridgeToken: (token: string) => void;
  onUnpairTermux: () => void;
  onApproveAuthorityAnchor: (fingerprintSha256: string) => void;
  onExportBackup: (passphrase: string) => Promise<void>;
  onImportBackup: (
    file: File,
    passphrase: string,
    policy: BackupConflictPolicy
  ) => Promise<void>;
  onTestHomeAssistant: () => Promise<void>;
  onRunBackupSelfTest: () => Promise<void>;
  onTogglePersonalMemory: (enabled: boolean) => void;
  onToggleExternalSearch: (enabled: boolean) => void;
  onNavigate: (page: OrionPageId) => void;
  onNotify: (message: string) => void;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  preferences,
  onChangeTheme,
  onSaveBridgeToken,
  onUnpairTermux,
  onApproveAuthorityAnchor,
  onExportBackup,
  onImportBackup,
  onTestHomeAssistant,
  onRunBackupSelfTest,
  onTogglePersonalMemory,
  onToggleExternalSearch,
  onNavigate,
  onNotify,
}) => {
  const [pairingOpen, setPairingOpen] = useState(false);
  const [tokenInput, setTokenInput] = useState(preferences.termuxBridgeToken);
  const [unpairOpen, setUnpairOpen] = useState(false);
  const [homeAssistantUrl, setHomeAssistantUrl] = useState(() => {
    try { return JSON.parse(sessionStorage.getItem('orion.homeAssistant.session') ?? '{}').baseUrl ?? ''; } catch { return ''; }
  });
  const [homeAssistantToken, setHomeAssistantToken] = useState('');
  const [homeAssistantConfigured, setHomeAssistantConfigured] = useState(() => {
    try { return Boolean(JSON.parse(sessionStorage.getItem('orion.homeAssistant.session') ?? '{}').accessToken); } catch { return false; }
  });
  const [homeAssistantTesting, setHomeAssistantTesting] = useState(false);

  const [authorityOpen, setAuthorityOpen] = useState(false);
  const [authorityStep, setAuthorityStep] = useState<'INPUT' | 'CONFIRM'>('INPUT');
  const [fingerprintInput, setFingerprintInput] = useState('');

  const [backupMode, setBackupMode] = useState<'EXPORT' | 'IMPORT' | null>(null);
  const [passphrase, setPassphrase] = useState('');
  const [backupFile, setBackupFile] = useState<File | null>(null);
  const [conflictPolicy, setConflictPolicy] =
    useState<BackupConflictPolicy>('REJECT_EXISTING');
  const [backupBusy, setBackupBusy] = useState(false);
  const [backupSelfTestBusy, setBackupSelfTestBusy] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const handleSaveToken = (event: React.FormEvent) => {
    event.preventDefault();
    const cleaned = tokenInput.trim();
    if (!isValidTermuxBridgeToken(cleaned)) {
      onNotify('Jeton invalide : 32 octets Base64 URL-safe requis (43 caractères).');
      return;
    }
    onSaveBridgeToken(cleaned);
    setPairingOpen(false);
  };

  const handleAuthorityContinue = (event: React.FormEvent) => {
    event.preventDefault();
    const cleaned = fingerprintInput.trim().toLowerCase();
    if (!isValidSha256Hex(cleaned)) {
      onNotify('L’empreinte doit contenir exactement 64 caractères hexadécimaux.');
      return;
    }
    setFingerprintInput(cleaned);
    setAuthorityStep('CONFIRM');
  };

  const handleConfirmAuthority = () => {
    onApproveAuthorityAnchor(fingerprintInput.trim().toLowerCase());
    setAuthorityOpen(false);
    setAuthorityStep('INPUT');
    setFingerprintInput('');
  };

  const handleRunBackup = async (event: React.FormEvent) => {
    event.preventDefault();
    if (passphrase.length < MIN_BACKUP_PASSPHRASE_LENGTH) {
      onNotify(
        `La phrase secrète doit contenir au moins ${MIN_BACKUP_PASSPHRASE_LENGTH} caractères.`
      );
      return;
    }
    setBackupBusy(true);
    try {
      if (backupMode === 'EXPORT') {
        await onExportBackup(passphrase);
        setBackupMode(null);
        setPassphrase('');
      } else if (backupMode === 'IMPORT' && backupFile) {
        await onImportBackup(backupFile, passphrase, conflictPolicy);
        setBackupMode(null);
        setPassphrase('');
        setBackupFile(null);
      }
    } finally {
      setBackupBusy(false);
    }
  };

  const authorityDetail =
    preferences.authorityAnchorStatus === AuthorityStorageStatus.INVALID
      ? 'Ancre existante illisible ou incohérente. État bloqué par sécurité.'
      : preferences.authorityAnchor
        ? `Racine épinglée : ${preferences.authorityAnchor.rootFingerprintSha256}`
        : 'Aucune racine d’autorité provisionnée. La révocation fédérée reste désactivée.';

  return (
    <div className="mx-auto w-full max-w-4xl space-y-8">
      {/* Appearance */}
      <section className="space-y-4">
        <h2 className="font-display text-xl font-bold">Apparence</h2>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          {ORION_THEMES.map((theme) => {
            const active = preferences.theme === theme.id;
            return (
              <button
                key={theme.id}
                type="button"
                onClick={() => onChangeTheme(theme.id)}
                className="flex items-center justify-between gap-4 rounded-2xl border p-4 text-left transition-colors"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: active ? 'var(--orion-accent)' : 'var(--orion-border)',
                }}
              >
                <div>
                  <div className="font-display text-sm font-semibold">{theme.label}</div>
                  <div className="mt-0.5 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                    {theme.description}
                  </div>
                </div>
                <div className="flex shrink-0 items-center gap-1.5">
                  <span
                    className="h-6 w-6 rounded-full border"
                    style={{
                      backgroundColor: theme.background,
                      borderColor: 'rgba(148,163,184,0.3)',
                    }}
                  />
                  <span
                    className="h-6 w-6 rounded-full"
                    style={{ backgroundColor: theme.accent }}
                  />
                </div>
              </button>
            );
          })}
        </div>
      </section>

      {/* Privacy & Explicit Consent */}
      <section className="space-y-4">
        <h2 className="font-display text-xl font-bold">Confidentialité et consentement</h2>
        <div
          className="divide-y rounded-2xl border"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex items-center justify-between gap-4 p-5">
            <div className="min-w-0 space-y-1">
              <div className="font-display text-sm font-semibold">Mémoire personnelle</div>
              <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                Autorise l’enregistrement de faits personnels (« mémorise que… »). La mémoire de
                mission reste disponible séparément.
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={preferences.personalMemoryEnabled}
              aria-label="Activer la mémoire personnelle"
              onClick={() => onTogglePersonalMemory(!preferences.personalMemoryEnabled)}
              className="relative h-7 w-12 shrink-0 rounded-full border transition-colors"
              style={{
                backgroundColor: preferences.personalMemoryEnabled
                  ? 'var(--orion-accent)'
                  : 'var(--orion-bg)',
                borderColor: preferences.personalMemoryEnabled
                  ? 'var(--orion-accent)'
                  : 'var(--orion-border)',
              }}
            >
              <span
                className="block h-5 w-5 rounded-full transition-transform"
                style={{
                  backgroundColor: preferences.personalMemoryEnabled
                    ? 'var(--orion-accent-ink)'
                    : 'var(--orion-text-muted)',
                  transform: preferences.personalMemoryEnabled
                    ? 'translateX(22px)'
                    : 'translateX(3px)',
                }}
              />
            </button>
          </div>

          <div
            className="flex items-center justify-between gap-4 p-5"
            style={{ borderColor: 'var(--orion-border)' }}
          >
            <div className="min-w-0 space-y-1">
              <div className="font-display text-sm font-semibold">
                Recherche externe Wikipédia FR
              </div>
              <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
                Autorise ORION à interroger l’API publique fr.wikipedia.org lorsque la mémoire et
                les documents locaux ne suffisent pas.
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={preferences.externalSearchEnabled}
              aria-label="Activer la recherche externe Wikipédia FR"
              onClick={() => onToggleExternalSearch(!preferences.externalSearchEnabled)}
              className="relative h-7 w-12 shrink-0 rounded-full border transition-colors"
              style={{
                backgroundColor: preferences.externalSearchEnabled
                  ? 'var(--orion-accent)'
                  : 'var(--orion-bg)',
                borderColor: preferences.externalSearchEnabled
                  ? 'var(--orion-accent)'
                  : 'var(--orion-border)',
              }}
            >
              <span
                className="block h-5 w-5 rounded-full transition-transform"
                style={{
                  backgroundColor: preferences.externalSearchEnabled
                    ? 'var(--orion-accent-ink)'
                    : 'var(--orion-text-muted)',
                  transform: preferences.externalSearchEnabled
                    ? 'translateX(22px)'
                    : 'translateX(3px)',
                }}
              />
            </button>
          </div>
        </div>
      </section>

      {/* Home Assistant — session-only credentials */}
      <section className="space-y-4">
        <h2 className="font-display text-xl font-bold">Domotique — Home Assistant</h2>
        <div className="space-y-3 rounded-2xl border p-5" style={{ backgroundColor: 'var(--orion-panel)', borderColor: 'var(--orion-border)' }}>
          <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Connexion en lecture seule. L’adresse et le jeton restent en mémoire de session du navigateur et sont effacés à la fermeture de la session. Aucun jeton n’est enregistré dans les préférences ORION.
          </p>
          <label className="block space-y-1 text-xs">
            <span>Adresse de Home Assistant</span>
            <input value={homeAssistantUrl} onChange={(event) => setHomeAssistantUrl(event.target.value)} placeholder="https://maison.example.com ou http://homeassistant.local:8123" className="h-10 w-full rounded-lg border px-3 text-sm" style={{ backgroundColor: 'var(--orion-bg)', borderColor: 'var(--orion-border)' }} />
          </label>
          <label className="block space-y-1 text-xs">
            <span>Jeton d’accès longue durée</span>
            <input type="password" autoComplete="off" value={homeAssistantToken} onChange={(event) => setHomeAssistantToken(event.target.value)} placeholder="Coller le jeton Home Assistant" className="h-10 w-full rounded-lg border px-3 text-sm" style={{ backgroundColor: 'var(--orion-bg)', borderColor: 'var(--orion-border)' }} />
          </label>
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" onClick={() => {
              try {
                const url = new URL(homeAssistantUrl.trim());
                const local = url.hostname === 'localhost' || url.hostname.endsWith('.local') ||
                  /^10\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(url.hostname) ||
                  /^192\.168\.\d{1,3}\.\d{1,3}$/.test(url.hostname) ||
                  /^172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}$/.test(url.hostname);
                if (!(url.protocol === 'https:' || (url.protocol === 'http:' && local)) || url.username || url.password || url.search || url.hash) {
                  onNotify('Adresse refusée : HTTPS requis, sauf réseau local privé en HTTP.');
                  return;
                }
                if (!homeAssistantToken.trim()) { onNotify('Le jeton Home Assistant est obligatoire.'); return; }
                sessionStorage.setItem('orion.homeAssistant.session', JSON.stringify({ baseUrl: url.origin, accessToken: homeAssistantToken.trim() }));
                setHomeAssistantUrl(url.origin);
                setHomeAssistantToken('');
                setHomeAssistantConfigured(true);
                onNotify('Configuration Home Assistant conservée pour cette session. CORE vérifiera la connexion à la prochaine requête domotique.');
              } catch { onNotify('Adresse Home Assistant invalide.'); }
            }} className="rounded-lg px-4 py-2 text-xs font-semibold" style={{ backgroundColor: 'var(--orion-accent)', color: 'var(--orion-accent-ink)' }}>Enregistrer pour cette session</button>
            <button type="button" onClick={() => {
              sessionStorage.removeItem('orion.homeAssistant.session');
              setHomeAssistantToken('');
              setHomeAssistantConfigured(false);
              onNotify('Configuration Home Assistant effacée de la session.');
            }} className="rounded-lg border px-4 py-2 text-xs" style={{ borderColor: 'var(--orion-border)' }}>Effacer</button>
            <button type="button" disabled={!homeAssistantConfigured || homeAssistantTesting} onClick={async () => {
              setHomeAssistantTesting(true);
              try { await onTestHomeAssistant(); }
              finally { setHomeAssistantTesting(false); }
            }} className="rounded-lg border px-4 py-2 text-xs disabled:opacity-50" style={{ borderColor: 'var(--orion-border)' }}>
              {homeAssistantTesting ? 'Test en cours…' : 'Tester la connexion'}
            </button>
            <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>{homeAssistantConfigured ? 'Jeton présent en session — connexion non encore vérifiée' : 'Aucune instance configurée'}</span>
          </div>
        </div>
      </section>

      {/* Termux Pairing & Federation Trust */}
      <section className="space-y-4">
        <h2 className="font-display text-xl font-bold">Liaison Android–Termux</h2>
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          <button
            type="button"
            onClick={() => {
              setTokenInput(preferences.termuxBridgeToken);
              setPairingOpen(true);
            }}
            className="flex flex-col gap-2 rounded-2xl border p-5 text-left"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            <div className="flex items-center justify-between gap-2">
              <h3
                className="font-display text-sm font-semibold"
                style={{ color: 'var(--orion-accent)' }}
              >
                Appairer le runtime Termux
              </h3>
              <KeyRound className="h-4 w-4 shrink-0 opacity-75" />
            </div>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              {preferences.termuxBridgeToken
                ? 'Jeton enregistré localement (32 octets Base64 URL-safe).'
                : 'Aucun jeton enregistré. Saisir le jeton généré depuis Termux.'}
            </p>
          </button>

          <button
            type="button"
            onClick={() => {
              setAuthorityStep('INPUT');
              setFingerprintInput('');
              setAuthorityOpen(true);
            }}
            className="flex flex-col gap-2 rounded-2xl border p-5 text-left"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            <div className="flex items-center justify-between gap-2">
              <h3
                className="font-display text-sm font-semibold"
                style={{ color: 'var(--orion-accent)' }}
              >
                Confiance fédérée — Racine d’autorité
              </h3>
              <ShieldCheck className="h-4 w-4 shrink-0 opacity-75" />
            </div>
            <p
              className="font-mono-data text-xs leading-relaxed break-all"
              style={{ color: 'var(--orion-text-muted)' }}
            >
              {authorityDetail}
            </p>
          </button>
        </div>

        {preferences.termuxBridgeToken && (
          <button
            type="button"
            onClick={() => setUnpairOpen(true)}
            className="rounded-xl border px-4 py-2 text-xs font-medium"
            style={{
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-danger)',
            }}
          >
            Dissocier cet appareil
          </button>
        )}
      </section>

      {/* Encrypted Backup ORIONBK1 */}
      <section className="space-y-4">
        <h2 className="font-display text-xl font-bold">Données ORION</h2>
        <input
          ref={fileInputRef}
          type="file"
          accept=".orionbackup,application/octet-stream"
          className="hidden"
          onChange={(e) => {
            const file = e.target.files?.[0];
            e.target.value = '';
            if (file) {
              setBackupFile(file);
              setPassphrase('');
              setBackupMode('IMPORT');
            }
          }}
        />
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          <button
            type="button"
            onClick={() => {
              setPassphrase('');
              setBackupMode('EXPORT');
            }}
            className="flex flex-col gap-2 rounded-2xl border p-5 text-left"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            <div className="flex items-center justify-between gap-2">
              <h3
                className="font-display text-sm font-semibold"
                style={{ color: 'var(--orion-accent)' }}
              >
                Exporter une sauvegarde chiffrée
              </h3>
              <Download className="h-4 w-4 shrink-0 opacity-75" />
            </div>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              Crée un fichier <span className="font-mono-data">ORION_DATA.orionbackup</span> chiffré
              (PBKDF2-SHA256 · 210 000 itérations · AES-256-GCM · en-tête ORIONBK1).
            </p>
          </button>

          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="flex flex-col gap-2 rounded-2xl border p-5 text-left"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            <div className="flex items-center justify-between gap-2">
              <h3
                className="font-display text-sm font-semibold"
                style={{ color: 'var(--orion-accent)' }}
              >
                Restaurer une sauvegarde
              </h3>
              <Upload className="h-4 w-4 shrink-0 opacity-75" />
            </div>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              Importe et déchiffre une archive <span className="font-mono-data">.orionbackup</span>{' '}
              avec gestion des conflits.
            </p>
          </button>
        </div>
      </section>

      {/* Shortcuts & Info */}
      <section className="space-y-4">
        <h2 className="font-display text-xl font-bold">Système</h2>
        <PWAInstallButton onNotify={onNotify} />
        <div className="flex flex-wrap gap-3">
          {(
            [
              ['Vault', 'VAULT'],
              ['Équipe agents', 'AGENTS'],
              ['Synchronisation', 'SYNC'],
              ['Profil', 'PROFIL'],
              ['Atelier', 'ATELIER'],
              ['Think Tank', 'REUNION'],
              ['Système vocal', 'VOIX'],
              ['Messagerie', 'MESSAGERIE'],
              ['Mémoire', 'MEMOIRE'],
            ] as Array<[string, OrionPageId]>
          ).map(([label, target]) => (
            <button
              key={label}
              type="button"
              onClick={() => onNavigate(target)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              {label}
            </button>
          ))}
        </div>
        <p className="text-xs tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
          ORION ULTIMATE — Version 0.4
        </p>
      </section>

      {/* Termux Bridge Pairing Modal */}
      <OrionModal
        open={pairingOpen}
        title="Appairage cryptographique Termux"
        onClose={() => setPairingOpen(false)}
      >
        <form onSubmit={handleSaveToken} className="space-y-4">
          <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Dans Termux, exécutez :{' '}
            <code className="font-mono-data break-all">
              python start_orion_termux.py --show-bridge-pairing --data
              $HOME/ORION_DATA_ADAPTIVE_VALIDATION
            </code>
          </p>
          <input
            type="password"
            value={tokenInput}
            onChange={(e) => setTokenInput(e.target.value)}
            placeholder="Jeton de 32 octets (Base64 URL-safe)"
            className="h-11 w-full rounded-lg border px-3 font-mono-data text-sm"
            style={{
              backgroundColor: 'var(--orion-bg)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text)',
            }}
          />
          <div className="flex justify-end gap-3">
            <button
              type="button"
              onClick={() => setPairingOpen(false)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="submit"
              className="rounded-xl px-4 py-2 text-sm font-semibold"
              style={{
                backgroundColor: 'var(--orion-accent)',
                color: 'var(--orion-accent-ink)',
              }}
            >
              Enregistrer
            </button>
          </div>
        </form>
      </OrionModal>

      {/* Unpair Modal */}
      <OrionModal
        open={unpairOpen}
        title="Dissocier cet appareil"
        onClose={() => setUnpairOpen(false)}
        footer={
          <>
            <button
              type="button"
              onClick={() => setUnpairOpen(false)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="button"
              onClick={() => {
                onUnpairTermux();
                setUnpairOpen(false);
              }}
              className="rounded-xl px-4 py-2 text-sm font-semibold text-white"
              style={{ backgroundColor: '#DC2626' }}
            >
              Dissocier
            </button>
          </>
        }
      >
        <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
          Cette action efface le jeton et l’identifiant épinglé dans ce navigateur. Pour invalider
          aussi l’ancien jeton côté Termux, exécutez ensuite{' '}
          <code className="font-mono-data">--rotate-bridge-pairing</code>.
        </p>
      </OrionModal>

      {/* Federation Authority Consent Modal */}
      <OrionModal
        open={authorityOpen}
        title={
          authorityStep === 'INPUT'
            ? 'Vérifier la racine ORION'
            : 'Approbation de confiance'
        }
        onClose={() => setAuthorityOpen(false)}
      >
        {authorityStep === 'INPUT' ? (
          <form onSubmit={handleAuthorityContinue} className="space-y-4">
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              Obtenez l’empreinte SHA-256 complète (64 caractères hexadécimaux) par un canal
              indépendant de Termux. Ne validez pas une empreinte simplement affichée par le runtime.
            </p>
            <input
              type="text"
              value={fingerprintInput}
              onChange={(e) => setFingerprintInput(e.target.value)}
              placeholder="Empreinte SHA-256 (64 caractères hexadécimaux)"
              className="h-11 w-full rounded-lg border px-3 font-mono-data text-xs"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
            <div className="flex justify-end gap-3">
              <button
                type="button"
                onClick={() => setAuthorityOpen(false)}
                className="rounded-xl border px-4 py-2 text-sm font-medium"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                Annuler
              </button>
              <button
                type="submit"
                className="rounded-xl px-4 py-2 text-sm font-semibold"
                style={{
                  backgroundColor: 'var(--orion-accent)',
                  color: 'var(--orion-accent-ink)',
                }}
              >
                Continuer
              </button>
            </div>
          </form>
        ) : (
          <div className="space-y-4">
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              Vous allez enregistrer cette empreinte obtenue hors bande comme référence locale. La
              révocation fédérée reste désactivée tant qu’aucun manifeste signé n’est vérifié
              contre un bridge actif.
            </p>
            <div
              className="rounded-lg border p-3 font-mono-data text-xs break-all"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
              }}
            >
              {fingerprintInput}
            </div>
            <div className="flex justify-end gap-3">
              <button
                type="button"
                onClick={() => setAuthorityOpen(false)}
                className="rounded-xl border px-4 py-2 text-sm font-medium"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                Refuser
              </button>
              <button
                type="button"
                onClick={handleConfirmAuthority}
                className="rounded-xl px-4 py-2 text-sm font-semibold"
                style={{
                  backgroundColor: 'var(--orion-accent)',
                  color: 'var(--orion-accent-ink)',
                }}
              >
                Approuver
              </button>
            </div>
          </div>
        )}
      </OrionModal>

      {/* Encrypted Backup Modal */}
      <OrionModal
        open={backupMode !== null}
        title={
          backupMode === 'EXPORT'
            ? 'Chiffrer la sauvegarde DATA'
            : 'Déverrouiller la sauvegarde DATA'
        }
        onClose={() => {
          setBackupMode(null);
          setPassphrase('');
          setBackupFile(null);
        }}
      >
        <form onSubmit={handleRunBackup} className="space-y-4">
          <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Cette phrase secrète n’est jamais enregistrée. Conservez-la : elle sera indispensable
            pour restaurer vos données chiffrées au format ORIONBK1.
          </p>
          <div className="rounded-xl border p-3 space-y-2" style={{ borderColor: 'var(--orion-border)' }}>
            <div className="text-sm font-semibold">Auto-test isolé du cycle de sauvegarde</div>
            <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              Utilise uniquement des données fictives en mémoire : chiffrement, restauration, intégrité, phrase secrète et politiques de conflit. Ne modifie pas vos données.
            </p>
            <button type="button" disabled={backupSelfTestBusy} onClick={async () => {
              setBackupSelfTestBusy(true);
              try { await onRunBackupSelfTest(); }
              finally { setBackupSelfTestBusy(false); }
            }} className="rounded-lg border px-3 py-2 text-xs font-semibold disabled:opacity-50" style={{ borderColor: 'var(--orion-border)' }}>
              {backupSelfTestBusy ? 'Auto-test en cours…' : 'Exécuter l’auto-test'}
            </button>
          </div>

          {backupMode === 'IMPORT' && backupFile && (
            <div className="space-y-2 text-xs">
              <div>
                Fichier sélectionné :{' '}
                <span className="font-mono-data font-medium">{backupFile.name}</span>
              </div>
              <label className="block space-y-1">
                <span style={{ color: 'var(--orion-text-muted)' }}>Politique de conflit</span>
                <select
                  value={conflictPolicy}
                  onChange={(e) => setConflictPolicy(e.target.value as BackupConflictPolicy)}
                  className="h-10 w-full rounded-lg border px-3 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                    color: 'var(--orion-text)',
                  }}
                >
                  <option value="REJECT_EXISTING">Refuser si des données existent</option>
                  <option value="KEEP_EXISTING">Conserver les données existantes</option>
                  <option value="REPLACE_EXISTING">Remplacer les données existantes</option>
                </select>
              </label>
            </div>
          )}

          <input
            type="password"
            value={passphrase}
            onChange={(e) => setPassphrase(e.target.value)}
            placeholder={`Phrase secrète (${MIN_BACKUP_PASSPHRASE_LENGTH} caractères minimum)`}
            className="h-11 w-full rounded-lg border px-3 text-sm"
            style={{
              backgroundColor: 'var(--orion-bg)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text)',
            }}
          />

          <div className="flex justify-end gap-3">
            <button
              type="button"
              onClick={() => {
                setBackupMode(null);
                setPassphrase('');
                setBackupFile(null);
              }}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="submit"
              disabled={backupBusy || passphrase.length < MIN_BACKUP_PASSPHRASE_LENGTH}
              className="rounded-xl px-4 py-2 text-sm font-semibold disabled:opacity-40"
              style={{
                backgroundColor: 'var(--orion-accent)',
                color: 'var(--orion-accent-ink)',
              }}
            >
              {backupBusy
                ? 'Traitement…'
                : backupMode === 'EXPORT'
                  ? 'Exporter'
                  : 'Restaurer'}
            </button>
          </div>
        </form>
      </OrionModal>
    </div>
  );
};
