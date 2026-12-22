import type { OrionMainDomainCapabilityHandler, OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

interface SpeechAlternativeLike { transcript: string; }
interface SpeechResultLike { readonly length: number; [index: number]: SpeechAlternativeLike; }
interface SpeechEventLike extends Event { readonly results: ArrayLike<SpeechResultLike>; }
interface SpeechRecognitionLike extends EventTarget {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onresult: ((event: SpeechEventLike) => void) | null;
  onerror: ((event?: Event) => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
  abort(): void;
}
type SpeechRecognitionConstructor = new () => SpeechRecognitionLike;

function getRecognitionConstructor(): SpeechRecognitionConstructor | null {
  if (typeof window === 'undefined') return null;
  const target = window as unknown as {
    SpeechRecognition?: SpeechRecognitionConstructor;
    webkitSpeechRecognition?: SpeechRecognitionConstructor;
  };
  return target.SpeechRecognition ?? target.webkitSpeechRecognition ?? null;
}

export interface OrionVoiceRuntimeAdapter {
  readonly microphoneAuthorized: () => boolean;
  readonly perceptionGroupActive: () => boolean;
  readonly onMicrophoneState: (active: boolean) => void;
}

export function createOrionMainDomain06Handlers(
  adapter: OrionVoiceRuntimeAdapter,
): OrionMainDomainCapabilityHandlers {
  let activeRecognition: SpeechRecognitionLike | null = null;
  let activeSessionId: string | null = null;
  let cancelSpeech: (() => void) | null = null;

  const handlers: Record<string, OrionMainDomainCapabilityHandler> = {};

  handlers['main-domain-06:Reconnaissance vocale'] = async (input, context) => {
    if (input.explicitUserConsent !== true || !adapter.microphoneAuthorized() || !adapter.perceptionGroupActive()) {
      throw new Error('MICROPHONE_CONSENT_OR_AUTHORIZATION_REQUIRED');
    }
    if (activeRecognition) throw new Error('VOICE_SESSION_ALREADY_ACTIVE');
    if (context.signal?.aborted) throw new Error('ABORTED');
    const Constructor = getRecognitionConstructor();
    if (!Constructor) throw new Error('SPEECH_RECOGNITION_UNAVAILABLE');

    const recognition = new Constructor();
    const sessionId = context.taskId;
    recognition.lang = typeof input.language === 'string' ? input.language.slice(0, 20) : 'fr-FR';
    recognition.continuous = false;
    recognition.interimResults = false;
    activeRecognition = recognition;
    activeSessionId = sessionId;
    adapter.onMicrophoneState(true);

    try {
      const transcript = await new Promise<string>((resolve, reject) => {
        let settled = false;
        const finish = (callback: () => void) => {
          if (settled) return;
          settled = true;
          callback();
        };
        recognition.onresult = (event) => {
          const text = event.results?.[0]?.[0]?.transcript?.trim() ?? '';
          if (text) finish(() => resolve(text));
        };
        recognition.onerror = () => finish(() => reject(new Error('SPEECH_RECOGNITION_FAILED')));
        recognition.onend = () => {
          if (!settled) finish(() => reject(new Error('NO_SPEECH_RECOGNIZED')));
        };
        const abort = () => {
          try { recognition.abort(); } catch { /* no-op */ }
          finish(() => reject(new Error('ABORTED')));
        };
        context.signal?.addEventListener('abort', abort, { once: true });
        try { recognition.start(); } catch (error) {
          finish(() => reject(error instanceof Error ? error : new Error('SPEECH_RECOGNITION_START_FAILED')));
        }
      });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { sessionId, transcript, language: recognition.lang, source: 'explicit-one-shot-microphone-session', persistence: 'NONE', requiresCoreValidation: true };
    } finally {
      if (activeRecognition === recognition) {
        activeRecognition = null;
        activeSessionId = null;
        adapter.onMicrophoneState(false);
      }
    }
  };

  handlers['main-domain-06:Synthèse vocale'] = async (input, context) => {
    const text = typeof input.text === 'string' ? input.text.trim() : '';
    if (!text) throw new Error('SPEECH_TEXT_REQUIRED');
    if (text.length > 8_000) throw new Error('SPEECH_TEXT_TOO_LONG');
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (typeof window === 'undefined' || !('speechSynthesis' in window) || typeof SpeechSynthesisUtterance === 'undefined') {
      throw new Error('SPEECH_SYNTHESIS_UNAVAILABLE');
    }
    cancelSpeech?.();
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = typeof input.language === 'string' ? input.language.slice(0, 20) : 'fr-FR';
    utterance.rate = typeof input.rate === 'number' ? Math.min(1.5, Math.max(0.7, input.rate)) : 1;
    await new Promise<void>((resolve, reject) => {
      let settled = false;
      const finish = (error?: Error) => {
        if (settled) return;
        settled = true;
        cancelSpeech = null;
        if (error) reject(error);
        else resolve();
      };
      utterance.onend = () => finish();
      utterance.onerror = () => finish(new Error('SPEECH_SYNTHESIS_FAILED'));
      cancelSpeech = () => {
        window.speechSynthesis.cancel();
        finish(new Error('ABORTED'));
      };
      context.signal?.addEventListener('abort', () => cancelSpeech?.(), { once: true });
      window.speechSynthesis.speak(utterance);
    });
    return { spoken: true, characterCount: text.length, language: utterance.lang, persistence: 'NONE', requiresCoreValidation: true };
  };

  handlers['main-domain-06:Contrôle de session'] = async (input, context) => {
    if (context.signal?.aborted) throw new Error('ABORTED');
    const command = input.command;
    if (command === 'stop' || command === 'abort') {
      try { activeRecognition?.abort(); } catch { /* no-op */ }
      activeRecognition = null;
      activeSessionId = null;
      cancelSpeech?.();
      if (typeof window !== 'undefined' && 'speechSynthesis' in window) window.speechSynthesis.cancel();
      adapter.onMicrophoneState(false);
      return { stopped: true, activeSessionId: null, microphoneActive: false };
    }
    if (command === 'status') {
      return { activeSessionId, microphoneActive: activeRecognition !== null };
    }
    throw new Error('VOICE_SESSION_COMMAND_UNSUPPORTED');
  };

  return handlers;
}
