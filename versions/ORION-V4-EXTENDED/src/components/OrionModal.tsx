import React, { useEffect } from 'react';
import { X } from 'lucide-react';

interface OrionModalProps {
  open: boolean;
  title: string;
  onClose: () => void;
  children: React.ReactNode;
  footer?: React.ReactNode;
  maxWidthClass?: string;
}

export const OrionModal: React.FC<OrionModalProps> = ({
  open,
  title,
  onClose,
  children,
  footer,
  maxWidthClass = 'max-w-lg',
}) => {
  useEffect(() => {
    if (!open) return;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [open, onClose]);

  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4"
      style={{ backgroundColor: 'rgba(2, 6, 15, 0.72)' }}
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onClick={onClose}
    >
      <div
        className={`w-full ${maxWidthClass} rounded-2xl border p-6 shadow-2xl`}
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
          color: 'var(--orion-text)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-4 flex items-center justify-between gap-4">
          <h3 className="font-display text-lg font-semibold tracking-tight">{title}</h3>
          <button
            type="button"
            onClick={onClose}
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg border transition-colors"
            style={{
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text-muted)',
            }}
            aria-label="Fermer"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="text-sm leading-relaxed" style={{ color: 'var(--orion-text)' }}>
          {children}
        </div>

        {footer && (
          <div className="mt-6 flex flex-wrap items-center justify-end gap-3">{footer}</div>
        )}
      </div>
    </div>
  );
};

interface OrionToastProps {
  message: string | null;
  onDismiss: () => void;
}

export const OrionToast: React.FC<OrionToastProps> = ({ message, onDismiss }) => {
  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(onDismiss, 4200);
    return () => window.clearTimeout(timer);
  }, [message, onDismiss]);

  if (!message) return null;

  return (
    <div
      className="fixed bottom-5 right-5 z-50 max-w-sm rounded-xl border px-4 py-3 text-sm shadow-lg"
      style={{
        backgroundColor: 'var(--orion-panel-elevated)',
        borderColor: 'var(--orion-accent-border)',
        color: 'var(--orion-text)',
      }}
      role="status"
      aria-live="polite"
    >
      <div className="flex items-start justify-between gap-3">
        <span>{message}</span>
        <button
          type="button"
          onClick={onDismiss}
          className="shrink-0 opacity-70 hover:opacity-100"
          aria-label="Fermer la notification"
        >
          <X className="h-4 w-4" />
        </button>
      </div>
    </div>
  );
};
