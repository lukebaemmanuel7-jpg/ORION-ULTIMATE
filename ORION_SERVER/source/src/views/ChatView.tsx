import React, { useEffect, useRef, useState } from 'react';
import { Mic, Send } from 'lucide-react';
import { OrionEmblem } from '../components/OrionEmblem';
import { toSafeExternalUrl } from '../core/OrionApiAdapter';

interface ChatViewProps {
  history: string[];
  sending: boolean;
  pendingMessage: string | null;
  onSendMessage: (message: string) => void;
  onStartVoice: () => void;
  recognitionSupported: boolean;
  voiceListening: boolean;
}

export const ChatView: React.FC<ChatViewProps> = ({
  history,
  sending,
  pendingMessage,
  onSendMessage,
  onStartVoice,
  recognitionSupported,
  voiceListening,
}) => {
  const [draft, setDraft] = useState('');
  const endRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [history.length, pendingMessage]);

  const handleSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = draft.trim();
    if (!trimmed || sending) return;
    setDraft('');
    onSendMessage(trimmed);
  };

  return (
    <div className="mx-auto flex h-[calc(100vh-8.5rem)] w-full max-w-4xl flex-col">
      {/* Conversation Thread */}
      <div
        className="flex-1 space-y-4 overflow-y-auto rounded-2xl border p-5"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        {history.length === 0 && !pendingMessage ? (
          <div className="flex h-full flex-col items-center justify-center gap-4 text-center">
            <OrionEmblem size={64} />
            <div className="space-y-1.5">
              <h2 className="font-display text-lg font-semibold">Messagerie ORION</h2>
              <p className="max-w-md text-sm" style={{ color: 'var(--orion-text-muted)' }}>
                Écrivez une question, demandez une recherche Wikipédia FR, ou utilisez une commande
                explicite comme « mémorise que … » pour enregistrer un fait local.
              </p>
            </div>
            <div className="flex flex-wrap justify-center gap-2 pt-2">
              {[
                'Bonjour ORION',
                'Mémorise que ma ville préférée est Lyon',
                'Ouvre les modules',
              ].map((sample) => (
                <button
                  key={sample}
                  type="button"
                  onClick={() => onSendMessage(sample)}
                  className="rounded-xl border px-3.5 py-2 text-xs font-medium transition-colors"
                  style={{
                    borderColor: 'var(--orion-border)',
                    backgroundColor: 'var(--orion-bg)',
                    color: 'var(--orion-text)',
                  }}
                >
                  {sample}
                </button>
              ))}
            </div>
          </div>
        ) : (
          <>
            {history.map((entry, index) => {
              const isUser = entry.startsWith('MOI:');
              const body = isUser
                ? entry.slice(4).trim()
                : entry.startsWith('ORION:')
                  ? entry.slice(6).trim()
                  : entry;

              return (
                <div
                  key={`${index}-${entry.slice(0, 12)}`}
                  className={`flex ${isUser ? 'justify-end' : 'justify-start'}`}
                >
                  <div
                    className="max-w-[84%] rounded-2xl border px-4 py-3 text-sm leading-relaxed whitespace-pre-wrap break-words"
                    style={{
                      backgroundColor: isUser ? 'var(--orion-accent)' : 'var(--orion-bg)',
                      borderColor: isUser ? 'var(--orion-accent)' : 'var(--orion-border)',
                      color: isUser ? 'var(--orion-accent-ink)' : 'var(--orion-text)',
                    }}
                  >
                    <div className="mb-1 text-[11px] font-semibold opacity-75">
                      {isUser ? 'MOI' : 'ORION'}
                    </div>
                    {renderMessageWithLinks(body, isUser)}
                  </div>
                </div>
              );
            })}

            {pendingMessage && (
              <div className="flex justify-start">
                <div
                  className="max-w-[84%] rounded-2xl border px-4 py-3 text-sm leading-relaxed"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                    color: 'var(--orion-text-muted)',
                  }}
                >
                  <div className="mb-1 text-[11px] font-semibold">ORION</div>
                  {pendingMessage}
                </div>
              </div>
            )}
          </>
        )}
        <div ref={endRef} />
      </div>

      {/* Composer */}
      <form onSubmit={handleSubmit} className="mt-4 flex items-center gap-2.5">
        <input
          type="text"
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          placeholder="Écrire à ORION..."
          className="h-12 flex-1 rounded-xl border px-4 text-sm"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
            color: 'var(--orion-text)',
          }}
        />
        <button
          type="button"
          onClick={onStartVoice}
          disabled={!recognitionSupported || sending}
          className="flex h-12 w-12 shrink-0 items-center justify-center rounded-xl border transition-opacity disabled:opacity-40"
          style={{
            backgroundColor: voiceListening ? 'var(--orion-accent)' : 'var(--orion-panel)',
            borderColor: voiceListening ? 'var(--orion-accent)' : 'var(--orion-border)',
            color: voiceListening ? 'var(--orion-accent-ink)' : 'var(--orion-accent)',
          }}
          title={
            recognitionSupported
              ? 'Dicter un message'
              : 'Reconnaissance vocale non disponible sur ce navigateur'
          }
          aria-label="Dicter un message"
        >
          <Mic className="h-5 w-5" />
        </button>
        <button
          type="submit"
          disabled={!draft.trim() || sending}
          className="flex h-12 shrink-0 items-center gap-2 rounded-xl px-5 text-sm font-semibold transition-opacity disabled:opacity-40 whitespace-nowrap"
          style={{
            backgroundColor: 'var(--orion-accent)',
            color: 'var(--orion-accent-ink)',
          }}
        >
          <Send className="h-4 w-4" />
          <span className="hidden sm:inline">Envoyer</span>
        </button>
      </form>
    </div>
  );
};

function renderMessageWithLinks(text: string, isUser: boolean): React.ReactNode {
  const urlRegex = /(https:\/\/[^\s]+)/g;
  const parts = text.split(urlRegex);
  return parts.map((part, i) => {
    const safeHref = /^https:\/\/[^\s]+$/.test(part) ? toSafeExternalUrl(part) : null;
    if (safeHref) {
      return (
        <a
          key={i}
          href={safeHref}
          target="_blank"
          rel="noopener noreferrer"
          className="underline break-all"
          style={{ color: isUser ? 'var(--orion-accent-ink)' : 'var(--orion-accent)' }}
        >
          {part}
        </a>
      );
    }
    return <React.Fragment key={i}>{part}</React.Fragment>;
  });
}
