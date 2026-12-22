import { useCallback, useEffect, useRef, useState } from 'react';

export type VoiceState = 'EN ATTENTE' | 'ÉCOUTE EN COURS' | 'ANALYSE' | 'ARRÊTÉ';

interface SpeechRecognitionAlternativeLike {
  transcript: string;
}

interface SpeechRecognitionResultLike {
  readonly length: number;
  readonly isFinal: boolean;
  [index: number]: SpeechRecognitionAlternativeLike;
}

interface SpeechRecognitionEventLike extends Event {
  readonly results: ArrayLike<SpeechRecognitionResultLike>;
}

interface SpeechRecognitionInstanceLike extends EventTarget {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onstart: (() => void) | null;
  onspeechend: (() => void) | null;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: (() => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
  abort(): void;
}

type SpeechRecognitionCtor = new () => SpeechRecognitionInstanceLike;

function getSpeechRecognitionCtor(): SpeechRecognitionCtor | null {
  if (typeof window === 'undefined') return null;
  const win = window as unknown as {
    SpeechRecognition?: SpeechRecognitionCtor;
    webkitSpeechRecognition?: SpeechRecognitionCtor;
  };
  return win.SpeechRecognition ?? win.webkitSpeechRecognition ?? null;
}

export function useOrionVoice(onTranscript: (text: string) => void) {
  const [voiceState, setVoiceState] = useState<VoiceState>('EN ATTENTE');
  const [lastTranscript, setLastTranscript] = useState('');
  const [recognitionSupported] = useState(() => getSpeechRecognitionCtor() !== null);
  const [synthesisSupported] = useState(
    () => typeof window !== 'undefined' && 'speechSynthesis' in window
  );
  const recognitionRef = useRef<SpeechRecognitionInstanceLike | null>(null);
  const onTranscriptRef = useRef(onTranscript);
  onTranscriptRef.current = onTranscript;

  const stop = useCallback(() => {
    try {
      recognitionRef.current?.abort();
    } catch {
      // Ignore abort errors
    }
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
    setVoiceState('ARRÊTÉ');
  }, []);

  const speak = useCallback((message: string) => {
    if (typeof window === 'undefined' || !('speechSynthesis' in window)) return false;
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(message);
    utterance.lang = 'fr-FR';
    utterance.rate = 1;
    window.speechSynthesis.speak(utterance);
    return true;
  }, []);

  const startListening = useCallback((): boolean => {
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) return false;

    try {
      recognitionRef.current?.abort();
    } catch {
      // Ignore
    }

    const recognition = new Ctor();
    recognition.lang = 'fr-FR';
    recognition.continuous = false;
    recognition.interimResults = false;

    recognition.onstart = () => {
      setVoiceState('ÉCOUTE EN COURS');
    };

    recognition.onspeechend = () => {
      setVoiceState('ANALYSE');
    };

    recognition.onresult = (event) => {
      const firstResult = event.results?.[0];
      const transcript = firstResult?.[0]?.transcript?.trim() ?? '';
      if (transcript) {
        setLastTranscript(transcript);
        onTranscriptRef.current(transcript);
      }
      setVoiceState('EN ATTENTE');
    };

    recognition.onerror = () => {
      setVoiceState('EN ATTENTE');
    };

    recognition.onend = () => {
      setVoiceState((prev) => (prev === 'ARRÊTÉ' ? 'ARRÊTÉ' : 'EN ATTENTE'));
    };

    recognitionRef.current = recognition;
    try {
      recognition.start();
      return true;
    } catch {
      setVoiceState('EN ATTENTE');
      return false;
    }
  }, []);

  useEffect(() => {
    return () => {
      try {
        recognitionRef.current?.abort();
      } catch {
        // Ignore cleanup errors
      }
      if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
        window.speechSynthesis.cancel();
      }
    };
  }, []);

  const deliverTranscript = useCallback((transcript: string) => {
    const normalized = transcript.trim();
    if (!normalized) return;
    setLastTranscript(normalized);
    onTranscriptRef.current(normalized);
    setVoiceState('EN ATTENTE');
  }, []);

  const markAnalyzing = useCallback(() => setVoiceState('ANALYSE'), []);
  const markListening = useCallback(() => setVoiceState('ÉCOUTE EN COURS'), []);
  const markStopped = useCallback(() => setVoiceState('ARRÊTÉ'), []);

  return {
    voiceState,
    lastTranscript,
    recognitionSupported,
    synthesisSupported,
    startListening,
    deliverTranscript,
    markAnalyzing,
    markListening,
    markStopped,
    stop,
    speak,
  };
}
