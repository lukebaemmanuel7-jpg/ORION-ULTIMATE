import React, { useState } from 'react';
import { Download, Share, Smartphone } from 'lucide-react';
import { usePWAInstall } from '../hooks/usePWAInstall';
import { OrionModal } from './OrionModal';

interface PWAInstallButtonProps {
  onNotify?: (message: string) => void;
}

export const PWAInstallButton: React.FC<PWAInstallButtonProps> = ({ onNotify }) => {
  const { canInstall, isInstalled, isIOS, promptInstall } = usePWAInstall();
  const [iosGuideOpen, setIosGuideOpen] = useState(false);

  if (isInstalled) {
    return (
      <div
        className="flex items-center gap-3 rounded-2xl border p-4 text-xs"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
          color: 'var(--orion-text-muted)',
        }}
      >
        <Smartphone className="h-4 w-4 shrink-0" style={{ color: 'var(--orion-accent)' }} />
        <span>ORION est installé en mode autonome sur cet appareil.</span>
      </div>
    );
  }

  const handleInstall = async () => {
    if (canInstall) {
      const outcome = await promptInstall();
      if (outcome === 'accepted') {
        onNotify?.('Installation d’ORION lancée.');
      }
      return;
    }
    if (isIOS) {
      setIosGuideOpen(true);
      return;
    }
    onNotify?.(
      'Pour installer ORION, utilisez le menu du navigateur (« Installer l’application » ou « Ajouter à l’écran d’accueil »).'
    );
  };

  return (
    <>
      <div
        className="flex flex-col gap-3 rounded-2xl border p-5 sm:flex-row sm:items-center sm:justify-between"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <div className="min-w-0 space-y-1">
          <h3
            className="font-display text-sm font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            Application installable (PWA)
          </h3>
          <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
            Installez ORION sur votre écran d’accueil pour un accès direct et un fonctionnement hors
            ligne de l’interface et des données locales.
          </p>
        </div>
        <button
          type="button"
          onClick={() => void handleInstall()}
          className="flex h-10 shrink-0 items-center justify-center gap-2 rounded-xl px-4 text-sm font-semibold whitespace-nowrap"
          style={{
            backgroundColor: 'var(--orion-accent)',
            color: 'var(--orion-accent-ink)',
          }}
        >
          {isIOS ? <Share className="h-4 w-4" /> : <Download className="h-4 w-4" />}
          Installer ORION
        </button>
      </div>

      <OrionModal
        open={iosGuideOpen}
        title="Installer ORION sur iPhone / iPad"
        onClose={() => setIosGuideOpen(false)}
      >
        <ol className="space-y-2.5 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
          <li>1. Appuyez sur le bouton Partager dans la barre Safari.</li>
          <li>2. Faites défiler puis sélectionnez « Sur l’écran d’accueil ».</li>
          <li>3. Confirmez en appuyant sur « Ajouter ».</li>
        </ol>
      </OrionModal>
    </>
  );
};
