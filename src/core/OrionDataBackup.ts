import JSZip from 'jszip';
import {
  BackupConflictPolicy,
  OrionKnowledgeItem,
  OrionMemoryFact,
  OrionPreferences,
} from './types';

const MAGIC = new TextEncoder().encode('ORIONBK1');
const FORMAT_VERSION = 1;
const PBKDF2_ITERATIONS = 210_000;
const SALT_BYTES = 16;
const NONCE_BYTES = 12;
const GCM_TAG_BITS = 128;
const GCM_TAG_BYTES = GCM_TAG_BITS / 8;
const HEADER_BYTES = MAGIC.length + 1 + 4 + SALT_BYTES + NONCE_BYTES;
export const MIN_BACKUP_PASSPHRASE_LENGTH = 12;
const MAX_PLAINTEXT_BYTES = 64 * 1024 * 1024;
const MAX_ENVELOPE_BYTES = MAX_PLAINTEXT_BYTES + HEADER_BYTES + GCM_TAG_BYTES;

function toArrayBuffer(view: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(view.byteLength);
  copy.set(view);
  return copy.buffer;
}

async function deriveAesKey(
  passphrase: string,
  salt: Uint8Array,
  usage: KeyUsage[]
): Promise<CryptoKey> {
  const baseKey = await crypto.subtle.importKey(
    'raw',
    toArrayBuffer(new TextEncoder().encode(passphrase)),
    'PBKDF2',
    false,
    ['deriveKey']
  );

  return crypto.subtle.deriveKey(
    {
      name: 'PBKDF2',
      salt: toArrayBuffer(salt),
      iterations: PBKDF2_ITERATIONS,
      hash: 'SHA-256',
    },
    baseKey,
    { name: 'AES-GCM', length: 256 },
    false,
    usage
  );
}

/**
 * Exact Web Crypto port of OrionDataBackupCipher.kt (format ORIONBK1):
 * Header (41 bytes) = "ORIONBK1" | version(1) | iterations(int32 BE) | salt(16) | nonce(12)
 * Header is passed as AES-256-GCM AAD.
 */
export async function encryptOrionBackup(
  plain: Uint8Array,
  passphrase: string
): Promise<Uint8Array> {
  if (plain.byteLength > MAX_PLAINTEXT_BYTES) {
    throw new Error('La sauvegarde dépasse la taille maximale autorisée.');
  }
  if (passphrase.length < MIN_BACKUP_PASSPHRASE_LENGTH) {
    throw new Error('La phrase secrète doit contenir au moins 12 caractères.');
  }

  const salt = crypto.getRandomValues(new Uint8Array(SALT_BYTES));
  const nonce = crypto.getRandomValues(new Uint8Array(NONCE_BYTES));

  const header = new Uint8Array(HEADER_BYTES);
  const view = new DataView(header.buffer);
  header.set(MAGIC, 0);
  view.setUint8(MAGIC.length, FORMAT_VERSION);
  view.setInt32(MAGIC.length + 1, PBKDF2_ITERATIONS, false);
  header.set(salt, MAGIC.length + 1 + 4);
  header.set(nonce, MAGIC.length + 1 + 4 + SALT_BYTES);

  const key = await deriveAesKey(passphrase, salt, ['encrypt']);
  const encryptedBuffer = await crypto.subtle.encrypt(
    {
      name: 'AES-GCM',
      iv: toArrayBuffer(nonce),
      additionalData: toArrayBuffer(header),
      tagLength: GCM_TAG_BITS,
    },
    key,
    toArrayBuffer(plain)
  );

  const encrypted = new Uint8Array(encryptedBuffer);
  const envelope = new Uint8Array(header.length + encrypted.length);
  envelope.set(header, 0);
  envelope.set(encrypted, header.length);
  return envelope;
}

export async function decryptOrionBackup(
  envelope: Uint8Array,
  passphrase: string
): Promise<Uint8Array> {
  if (passphrase.length < MIN_BACKUP_PASSPHRASE_LENGTH) {
    throw new Error('La phrase secrète doit contenir au moins 12 caractères.');
  }
  if (envelope.byteLength < HEADER_BYTES + GCM_TAG_BYTES) {
    throw new Error('Archive de sauvegarde tronquée ou invalide.');
  }
  if (envelope.byteLength > MAX_ENVELOPE_BYTES) {
    throw new Error('La sauvegarde dépasse la taille maximale autorisée.');
  }

  for (let i = 0; i < MAGIC.length; i++) {
    if (envelope[i] !== MAGIC[i]) {
      throw new Error('Format de sauvegarde ORION inconnu.');
    }
  }

  const view = new DataView(envelope.buffer, envelope.byteOffset, envelope.byteLength);
  const version = view.getUint8(MAGIC.length);
  if (version !== FORMAT_VERSION) {
    throw new Error(`Version de sauvegarde non prise en charge : ${version}`);
  }

  const iterations = view.getInt32(MAGIC.length + 1, false);
  if (iterations !== PBKDF2_ITERATIONS) {
    throw new Error('Paramètres de dérivation de clé non pris en charge.');
  }

  const salt = envelope.slice(MAGIC.length + 1 + 4, MAGIC.length + 1 + 4 + SALT_BYTES);
  const nonce = envelope.slice(MAGIC.length + 1 + 4 + SALT_BYTES, HEADER_BYTES);
  const header = envelope.slice(0, HEADER_BYTES);
  const ciphertext = envelope.slice(HEADER_BYTES);

  const key = await deriveAesKey(passphrase, salt, ['decrypt']);
  try {
    const plainBuffer = await crypto.subtle.decrypt(
      {
        name: 'AES-GCM',
        iv: toArrayBuffer(nonce),
        additionalData: toArrayBuffer(header),
        tagLength: GCM_TAG_BITS,
      },
      key,
      toArrayBuffer(ciphertext)
    );
    const plain = new Uint8Array(plainBuffer);
    if (plain.byteLength > MAX_PLAINTEXT_BYTES) {
      throw new Error('La sauvegarde déchiffrée dépasse la taille maximale autorisée.');
    }
    return plain;
  } catch {
    throw new Error(
      'Authentification échouée : phrase secrète incorrecte ou données modifiées.'
    );
  }
}

export interface OrionBackupPayload {
  memories: OrionMemoryFact[];
  knowledge: OrionKnowledgeItem[];
  history: string[];
  preferences?: Partial<OrionPreferences>;
}

/**
 * Exports all ORION local data into an encrypted ZIP (.orionbackup) using ORIONBK1 format.
 */
export async function exportEncryptedDataArchive(
  payload: OrionBackupPayload,
  passphrase: string
): Promise<Uint8Array> {
  const zip = new JSZip();
  zip.file('data/memory/facts.json', JSON.stringify(payload.memories, null, 2));
  zip.file('data/knowledge/knowledge.json', JSON.stringify(payload.knowledge, null, 2));
  zip.file('data/conversations/history.json', JSON.stringify(payload.history, null, 2));
  if (payload.preferences) {
    zip.file(
      'data/preferences/settings.json',
      JSON.stringify(
        {
          theme: payload.preferences.theme,
          termuxAutoStart: payload.preferences.termuxAutoStart,
          personalMemoryEnabled: payload.preferences.personalMemoryEnabled,
        },
        null,
        2
      )
    );
  }
  const zipBytes = await zip.generateAsync({ type: 'uint8array', compression: 'DEFLATE' });
  return encryptOrionBackup(zipBytes, passphrase);
}

/**
 * Decrypts and validates an .orionbackup archive, applying the selected conflict policy.
 */
export async function importEncryptedDataArchive(
  envelope: Uint8Array,
  passphrase: string,
  current: OrionBackupPayload,
  conflictPolicy: BackupConflictPolicy = 'REJECT_EXISTING'
): Promise<{ importedFiles: number; payload: OrionBackupPayload }> {
  const zipBytes = await decryptOrionBackup(envelope, passphrase);
  const zip = await JSZip.loadAsync(zipBytes);

  const fileKeys = Object.keys(zip.files).filter((name) => !zip.files[name].dir);
  if (fileKeys.length === 0) {
    throw new Error('La sauvegarde ne contient aucun fichier ORION DATA.');
  }

  for (const name of fileKeys) {
    if (!name.startsWith('data/') || name.includes('..') || name.includes('\\')) {
      throw new Error(`Chemin d'entrée invalide dans la sauvegarde : ${name}`);
    }
  }

  const next: OrionBackupPayload = {
    memories: [...current.memories],
    knowledge: [...current.knowledge],
    history: [...current.history],
    preferences: current.preferences ? { ...current.preferences } : undefined,
  };

  let importedFiles = 0;

  const checkConflict = (label: string, hasExisting: boolean): boolean => {
    if (!hasExisting) return true;
    if (conflictPolicy === 'REJECT_EXISTING') {
      throw new Error(`Conflit détecté : ORION DATA contient déjà « ${label} ».`);
    }
    if (conflictPolicy === 'KEEP_EXISTING') {
      return false;
    }
    return true;
  };

  const memoryFile = zip.file('data/memory/facts.json');
  if (memoryFile && checkConflict('data/memory/facts.json', current.memories.length > 0)) {
    const parsed = JSON.parse(await memoryFile.async('string')) as OrionMemoryFact[];
    if (Array.isArray(parsed)) {
      next.memories = parsed;
      importedFiles++;
    }
  }

  const knowledgeFile = zip.file('data/knowledge/knowledge.json');
  if (knowledgeFile && checkConflict('data/knowledge/knowledge.json', current.knowledge.length > 0)) {
    const parsed = JSON.parse(await knowledgeFile.async('string')) as OrionKnowledgeItem[];
    if (Array.isArray(parsed)) {
      next.knowledge = parsed;
      importedFiles++;
    }
  }

  const historyFile = zip.file('data/conversations/history.json');
  if (historyFile && checkConflict('data/conversations/history.json', current.history.length > 0)) {
    const parsed = JSON.parse(await historyFile.async('string')) as string[];
    if (Array.isArray(parsed)) {
      next.history = parsed.slice(-200);
      importedFiles++;
    }
  }

  const prefsFile = zip.file('data/preferences/settings.json');
  if (prefsFile) {
    const parsed = JSON.parse(await prefsFile.async('string')) as Partial<OrionPreferences>;
    next.preferences = { ...(next.preferences ?? {}), ...parsed };
    importedFiles++;
  }

  return { importedFiles, payload: next };
}
