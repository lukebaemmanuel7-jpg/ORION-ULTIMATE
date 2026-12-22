#!/usr/bin/env bash
# Raccourci Termux:Widget — Démarrer ORION et ouvrir l'interface Web locale
export ORION_OPEN_BROWSER="${ORION_OPEN_BROWSER:-1}"
exec "__ORION_WIDGET_ROOT__/bin/orion-start"
