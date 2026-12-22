import React, { useEffect } from 'react';
import { X } from 'lucide-react';

interface OrionModalProps {
  open: boolean;
  title: string;
  onClose: () => void;
  children: React.ReactNode;
  footer?: React.ReactNode;
}

export const OrionModal: React.FC<OrionModalProps> = ({ open, title, onClose, children, footer }) => {
  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open, onClose]);

  if (!open) return null;
  return (
    <div className="orion-modal-backdrop" role="presentation" onMouseDown={onClose}>
      <section className="orion-modal" role="dialog" aria-modal="true" aria-label={title}
        onMouseDown={(event) => event.stopPropagation()}>
        <header className="orion-modal-header">
          <h2>{title}</h2>
          <button className="icon-button" type="button" onClick={onClose} aria-label="Fermer"><X size={18} /></button>
        </header>
        <div className="orion-modal-content">{children}</div>
        {footer && <footer className="orion-modal-footer">{footer}</footer>}
      </section>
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
  return <div className="orion-toast" role="status" aria-live="polite">
    <span>{message}</span>
    <button type="button" className="icon-button" onClick={onDismiss} aria-label="Fermer la notification"><X size={16} /></button>
  </div>;
};