import React, { useEffect, useRef } from 'react';

interface OrionOrbProps {
  size?: number;
  className?: string;
}

/**
 * Faithfully ported HTML5 Canvas version of com.orion.assistant.ui.design.OrionOrbView:
 * outer cyan/purple telemetry arcs, radial ambient glow, three counter-rotating orbital
 * ellipses (-32°, +54°, +105°), and dark core rim. Honors prefers-reduced-motion.
 */
export const OrionOrb: React.FC<OrionOrbProps> = ({ size = 240, className = '' }) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = Math.round(size * dpr);
    canvas.height = Math.round(size * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;

    let cyanColor = '#70dcee';
    let purpleColor = '#be96f0';
    let accentColor = '#00beff';
    const syncPalette = () => {
      const rootStyle = getComputedStyle(document.documentElement);
      cyanColor = rootStyle.getPropertyValue('--orion-cyan').trim() || '#70dcee';
      purpleColor = rootStyle.getPropertyValue('--orion-purple').trim() || '#be96f0';
      accentColor = rootStyle.getPropertyValue('--orion-accent').trim() || '#00beff';
    };
    syncPalette();

    const observer = new MutationObserver(() => {
      syncPalette();
      if (reducedMotion) drawFrame(performance.now());
    });
    observer.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ['data-orion-theme'],
    });

    let rafId = 0;
    const startTime = performance.now();

    const drawFrame = (now: number) => {
      ctx.clearRect(0, 0, size, size);
      const cx = size / 2;
      const cy = size / 2;
      const r = size * 0.305;
      const rotationDeg = reducedMotion ? 0 : ((now - startTime) / 90) % 360;
      const degToRad = (deg: number) => (deg * Math.PI) / 180;

      // Outer subtle ring
      ctx.beginPath();
      ctx.arc(cx, cy, r * 1.52, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(180, 220, 235, 0.18)';
      ctx.lineWidth = 1;
      ctx.stroke();

      // Cyan arc (205° -> +72°)
      ctx.beginPath();
      ctx.arc(cx, cy, r * 1.52, degToRad(205), degToRad(277));
      ctx.strokeStyle = cyanColor;
      ctx.lineCap = 'round';
      ctx.lineWidth = 2;
      ctx.stroke();

      // Purple arc (35° -> +54°)
      ctx.beginPath();
      ctx.arc(cx, cy, r * 1.52, degToRad(35), degToRad(89));
      ctx.strokeStyle = purpleColor;
      ctx.lineCap = 'round';
      ctx.lineWidth = 2;
      ctx.stroke();

      // Ambient radial glow
      const halo = ctx.createRadialGradient(cx, cy, 0, cx, cy, r * 1.22);
      halo.addColorStop(0, 'rgba(70, 205, 235, 0.32)');
      halo.addColorStop(0.62, 'rgba(50, 150, 190, 0.08)');
      halo.addColorStop(1, 'rgba(50, 150, 190, 0)');
      ctx.beginPath();
      ctx.arc(cx, cy, r * 1.22, 0, Math.PI * 2);
      ctx.fillStyle = halo;
      ctx.fill();

      // Three counter-rotating orbital ellipses
      const drawOrbit = (angleDeg: number, alpha: number) => {
        ctx.save();
        ctx.translate(cx, cy);
        ctx.rotate(degToRad(angleDeg));
        ctx.beginPath();
        ctx.ellipse(0, 0, r * 0.92, r * 0.62, 0, 0, Math.PI * 2);
        ctx.strokeStyle = `rgba(205, 230, 245, ${alpha})`;
        ctx.lineWidth = 2;
        ctx.stroke();
        ctx.restore();
      };

      drawOrbit(-32 + rotationDeg, 0.82);
      drawOrbit(54 - rotationDeg * 0.72, 0.7);
      drawOrbit(105 + rotationDeg * 0.42, 0.58);

      // Inner dark core
      const core = ctx.createRadialGradient(cx, cy, r * 0.05, cx, cy, r * 0.7);
      core.addColorStop(0, 'rgb(22, 58, 72)');
      core.addColorStop(0.75, 'rgb(5, 14, 22)');
      core.addColorStop(1, '#000000');
      ctx.beginPath();
      ctx.arc(cx, cy, r * 0.62, 0, Math.PI * 2);
      ctx.fillStyle = core;
      ctx.fill();

      // Bright core rim
      ctx.beginPath();
      ctx.arc(cx, cy, r * 0.62, 0, Math.PI * 2);
      ctx.strokeStyle = accentColor;
      ctx.globalAlpha = 0.75;
      ctx.lineWidth = 2;
      ctx.stroke();
      ctx.globalAlpha = 1;

      if (!reducedMotion) {
        rafId = window.requestAnimationFrame(drawFrame);
      }
    };

    drawFrame(startTime);

    return () => {
      observer.disconnect();
      if (rafId) window.cancelAnimationFrame(rafId);
    };
  }, [size]);

  return (
    <canvas
      ref={canvasRef}
      style={{ width: size, height: size }}
      className={className}
      aria-hidden="true"
    />
  );
};
