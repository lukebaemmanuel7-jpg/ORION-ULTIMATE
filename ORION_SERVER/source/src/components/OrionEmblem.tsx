import React from 'react';

interface OrionEmblemProps {
  size?: number;
  className?: string;
}

/**
 * Vector emblem ported from android-app/app/src/main/res/drawable/ic_orion_launcher.xml
 */
export const OrionEmblem: React.FC<OrionEmblemProps> = ({ size = 40, className = '' }) => {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      viewBox="0 0 108 108"
      width={size}
      height={size}
      className={className}
      aria-hidden="true"
    >
      <circle cx="54" cy="54" r="46" fill="var(--orion-panel)" />
      <circle cx="54" cy="54" r="38" fill="var(--orion-bg)" />
      <circle cx="54" cy="54" r="43" fill="none" stroke="var(--orion-accent)" strokeWidth="2.8" />
      <circle cx="54" cy="54" r="30" fill="none" stroke="var(--orion-accent)" strokeWidth="1.5" opacity="0.7" />
      <circle cx="54" cy="54" r="22" fill="var(--orion-accent)" />
      <circle cx="54" cy="54" r="16" fill="var(--orion-bg)" />
      <circle cx="54" cy="54" r="11" fill="var(--orion-text)" />
      <circle cx="54" cy="54" r="6" fill="var(--orion-accent)" />
      <path
        d="M52,2h4v9h-4zM52,97h4v9h-4zM2,52h9v4h-9zM97,52h9v4h-9z"
        fill="var(--orion-accent)"
      />
    </svg>
  );
};
