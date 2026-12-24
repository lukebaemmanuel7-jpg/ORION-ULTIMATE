#!/usr/bin/env bash
set -euo pipefail

# Transfert atomique et non destructif d'ORION v0.5.0 vers GitHub
# Dépôt cible : lukebaemmanuel7-jpg/ORION-ULTIMATE
# Branche fonctionnelle autorisée : orion-ultimate-remix1
# Branche sauvegarde : backup/orion-ultimate-archive-20261223
# Commit de base vérifié : 48a6a40ca4677be202a577febddb5526a6a8487b

REPO_URL="${ORION_GIT_REPO_URL:-https://github.com/lukebaemmanuel7-jpg/ORION-ULTIMATE.git}"
TARGET_BRANCH="orion-ultimate-remix1"
BACKUP_BRANCH="backup/orion-ultimate-archive-20261223"
BASE_COMMIT="48a6a40ca4677be202a577febddb5526a6a8487b"
EXPECTED_HEAD="e294397ce036c2653f76eebc98079d9283dc0ca1"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUNDLE_PATH="${SCRIPT_DIR}/orion-v0.5.0-remix1-from-48a6a40.bundle"

if [ ! -f "${BUNDLE_PATH}" ]; then
  echo "ERREUR: bundle introuvable: ${BUNDLE_PATH}" >&2
  exit 1
fi

WORKDIR="$(mktemp -d /tmp/orion-v0.5.0-push.XXXXXX)"
trap 'rm -rf "${WORKDIR}"' EXIT

echo "[1/6] Clone ciblé de ${TARGET_BRANCH}..."
git clone --branch "${TARGET_BRANCH}" --single-branch "${REPO_URL}" "${WORKDIR}/repo"

cd "${WORKDIR}/repo"
ACTUAL_BASE="$(git rev-parse HEAD)"
if [ "${ACTUAL_BASE}" != "${BASE_COMMIT}" ]; then
  echo "ARRET SECURITE: HEAD distant (${ACTUAL_BASE}) != ${BASE_COMMIT}" >&2
  exit 1
fi

echo "[2/6] Vérification du bundle Git..."
git bundle verify "${BUNDLE_PATH}"

echo "[3/6] Sauvegarde distante sur ${BACKUP_BRANCH}..."
git fetch origin "${BACKUP_BRANCH}" 2>/dev/null || true
if ! git rev-parse --verify "origin/${BACKUP_BRANCH}" >/dev/null 2>&1; then
  git push origin "${BASE_COMMIT}:refs/heads/${BACKUP_BRANCH}"
else
  echo "      ${BACKUP_BRANCH} existe déjà sur origin ($(git rev-parse origin/${BACKUP_BRANCH}))."
fi

echo "[4/6] Import fast-forward du bundle vers ${TARGET_BRANCH}..."
git pull --ff-only "${BUNDLE_PATH}" "${TARGET_BRANCH}"
NEW_HEAD="$(git rev-parse HEAD)"
if [ "${NEW_HEAD}" != "${EXPECTED_HEAD}" ]; then
  echo "ARRET SECURITE: HEAD obtenu (${NEW_HEAD}) != ${EXPECTED_HEAD}" >&2
  exit 1
fi

echo "[5/6] Publication sans force push vers origin/${TARGET_BRANCH}..."
git push origin "HEAD:refs/heads/${TARGET_BRANCH}"

echo "[6/6] Vérification distante après publication..."
REMOTE_AFTER="$(git ls-remote origin "refs/heads/${TARGET_BRANCH}" | awk '{print $1}')"
if [ "${REMOTE_AFTER}" != "${EXPECTED_HEAD}" ]; then
  echo "ERREUR: HEAD distant (${REMOTE_AFTER}) != ${EXPECTED_HEAD}" >&2
  exit 1
fi

echo "SUCCES: ${TARGET_BRANCH} synchronisée à ${REMOTE_AFTER} (base ${BASE_COMMIT})."
