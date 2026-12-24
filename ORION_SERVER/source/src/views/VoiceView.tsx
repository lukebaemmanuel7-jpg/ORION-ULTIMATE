import React from 'react';
import { Mic, Square, Volume2 } from 'lucide-react';
import { VoiceState } from '../hooks/useOrionVoice';
import { OrionEmblem } from '../components/OrionEmblem';

interface VoiceViewProps {
  voiceState: VoiceState;
  lastTranscript: string;
  recognitionSupported: boolean;
  synthesisSupported: boolean;
  onStartListening: () => void;
  onStopVoice: () => void;
  onTestSpeech: () => void;
}

export const VoiceView: React.FC<VoiceViewProps> = ({
  voiceState,
  lastTranscript,
  recognitionSupported,
  synthesisSupported,
  onStartListening,
  onStopVoice,
  onTestSpeech,
}) => {
  const isListening = voiceState === 'ÉCOUTE EN COURS';

  return (
    <div className="mx-auto w-full max-w-3xl space-y-6">
      <section
        className="flex flex-col items-center rounded-2xl border p-8 text-center"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <div
          className="mb-5 rounded-full border p-4 transition-transform duration-150"
          style={{
            backgroundColor: 'var(--orion-bg)',
            borderColor: isListening ? 'var(--orion-accent)' : 'var(--orion-border)',
            transform: isListening ? 'scale(1.04)' : 'scale(1)',
          }}
        >
          <OrionEmblem size={84} />
        </div>

        <h2 className="font-display text-2xl font-bold">Système vocal</h2>
        <p
          className="mt-2 font-mono-data text-sm font-semibold"
          style={{ color: 'var(--orion-accent)' }}
        >
          État : {voiceState}
        </p>

        {lastTranscript && (
          <p className="mt-3 max-w-md text-sm" style={{ color: 'var(--orion-text-muted)' }}>
            Dernière commande reconnue : « {lastTranscript} »
          </p>
        )}

        <div className="mt-7 flex flex-wrap items-center justify-center gap-3">
          <button
            type="button"
            onClick={onStartListening}
            disabled={!recognitionSupported}
            className="flex items-center gap-2 rounded-xl px-5 py-3 text-sm font-semibold transition-opacity disabled:opacity-40 whitespace-nowrap"
            style={{
              backgroundColor: 'var(--orion-accent)',
              color: 'var(--orion-accent-ink)',
            }}
          >
            <Mic className="h-4 w-4" />
            Parler à ORION
          </button>

          <button
            type="button"
            onClick={onStopVoice}
            className="flex items-center gap-2 rounded-xl border px-5 py-3 text-sm font-medium whitespace-nowrap"
            style={{
              borderColor: 'var(--orion-border)',
              backgroundColor: 'var(--orion-bg)',
              color: 'var(--orion-text)',
            }}
          >
            <Square className="h-4 w-4" />
            Arrêter la voix
          </button>

          <button
            type="button"
            onClick={onTestSpeech}
            disabled={!synthesisSupported}
            className="flex items-center gap-2 rounded-xl border px-5 py-3 text-sm font-medium transition-opacity disabled:opacity-40 whitespace-nowrap"
            style={{
              borderColor: 'var(--orion-border)',
              backgroundColor: 'var(--orion-bg)',
              color: 'var(--orion-text)',
            }}
          >
            <Volume2 className="h-4 w-4" />
            Tester la voix
          </button>
        </div>

        {!recognitionSupported && (
          <p className="mt-5 text-xs" style={{ color: 'var(--orion-warning)' }}>
            La reconnaissance vocale (Web Speech API) n’est pas disponible dans ce navigateur. La
            synthèse vocale et la messagerie écrite restent opérationnelles.
          </p>
        )}
      </section>

      <section
        className="rounded-2xl border p-6"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <h3
          className="font-display text-base font-semibold"
          style={{ color: 'var(--orion-accent)' }}
        >
          Commandes vocales prises en charge
        </h3>
        <div
          className="mt-4 divide-y text-sm"
          style={{ borderColor: 'var(--orion-border)' }}
        >
          {[
            ['« Paramètres »', 'Ouvre la configuration et les thèmes'],
            ['« Modules »', 'Ouvre la liste des modules et le Master Agent'],
            ['« Messages »', 'Ouvre la messagerie'],
            ['« Mémoire »', 'Consulte la mémoire structurée et les connaissances'],
            ['« Arrête »', 'Interrompt la synthèse vocale'],
            ['Toute autre phrase', 'Transmise au pipeline ORION CORE avec réponse vocale'],
          ].map(([cmd, desc]) => (
            <div
              key={cmd}
              className="flex flex-col justify-between gap-1 py-3 sm:flex-row sm:items-center"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              <span className="font-medium">{cmd}</span>
              <span style={{ color: 'var(--orion-text-muted)' }}>{desc}</span>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
};
