import JSZip from 'jszip';
import { OrionMemorySpaceRecord } from './OrionMemorySpaces';
import {
  BackupConflictPolicy,
  OrionKnowledgeItem,
  OrionMemoryFact,
  OrionPersonalTask,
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
  if (passphrase.length < MIN_BACKUP_PASSPHRASE_LENGTH || !passphrase.trim()) {
    throw new Error('La phrase secrète doit contenir au moins 12 caractères non vides.');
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
  if (passphrase.length < MIN_BACKUP_PASSPHRASE_LENGTH || !passphrase.trim()) {
    throw new Error('La phrase secrète doit contenir au moins 12 caractères non vides.');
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
  tasks?: OrionPersonalTask[];
  experiential?: OrionMemorySpaceRecord[];
  privateVault?: OrionMemorySpaceRecord[];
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
  if (payload.tasks) {
    zip.file('data/tasks/tasks.json', JSON.stringify(payload.tasks, null, 2));
  }
  if (payload.experiential && payload.experiential.length > 0) {
    zip.file('data/memory/experiential.json', JSON.stringify(payload.experiential, null, 2));
  }
  if (payload.privateVault && payload.privateVault.length > 0) {
    zip.file('data/memory/private_vault.json', JSON.stringify(payload.privateVault, null, 2));
  }
  if (payload.preferences) {
    zip.file(
      'data/preferences/settings.json',
      JSON.stringify(
        {
          theme: payload.preferences.theme,
          termuxAutoStart: payload.preferences.termuxAutoStart,
          personalMemoryEnabled: payload.preferences.personalMemoryEnabled,
          externalSearchEnabled: payload.preferences.externalSearchEnabled,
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
 * Validate ZIP metadata directly from the authenticated plaintext before JSZip parses
 * entries or allocates decompressed buffers. This deliberately supports classic,
 * single-disk ZIP only; ZIP64 and ambiguous layouts are rejected.
 */
function preflightZipArchive(bytes: Uint8Array): void {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const minEocd = Math.max(0, bytes.byteLength - 22 - 0xffff);
  let eocd = -1;
  for (let offset = bytes.byteLength - 22; offset >= minEocd; offset--) {
    if (view.getUint32(offset, true) === 0x06054b50) {
      const commentLength = view.getUint16(offset + 20, true);
      if (offset + 22 + commentLength === bytes.byteLength) {
        eocd = offset;
        break;
      }
    }
  }
  if (eocd < 0) throw new Error('Structure ZIP invalide : fin centrale introuvable.');

  const diskNumber = view.getUint16(eocd + 4, true);
  const centralDisk = view.getUint16(eocd + 6, true);
  const entriesOnDisk = view.getUint16(eocd + 8, true);
  const totalEntries = view.getUint16(eocd + 10, true);
  const centralSize = view.getUint32(eocd + 12, true);
  const centralOffset = view.getUint32(eocd + 16, true);
  if (
    diskNumber !== 0 || centralDisk !== 0 || entriesOnDisk !== totalEntries ||
    totalEntries === 0xffff || centralSize === 0xffffffff ||
    centralOffset === 0xffffffff || centralOffset + centralSize !== eocd
  ) {
    throw new Error('Archive ZIP multi-disque, ZIP64 ou structure incohérente non prise en charge.');
  }
  if (totalEntries === 0 || totalEntries > 4096) {
    throw new Error('La sauvegarde contient un nombre de fichiers invalide ou excessif.');
  }

  const allowedFiles = new Set([
    'data/memory/facts.json',
    'data/knowledge/knowledge.json',
    'data/conversations/history.json',
    'data/tasks/tasks.json',
    'data/memory/experiential.json',
    'data/memory/private_vault.json',
    'data/preferences/settings.json',
  ]);
  const allowedDirectories = new Set([
    'data/',
    'data/memory/',
    'data/knowledge/',
    'data/conversations/',
    'data/tasks/',
    'data/preferences/',
  ]);
  const decoder = new TextDecoder('utf-8', { fatal: true });
  const seen = new Set<string>();
  let expandedBytes = 0;
  let cursor = centralOffset;

  for (let index = 0; index < totalEntries; index++) {
    if (cursor + 46 > eocd || view.getUint32(cursor, true) !== 0x02014b50) {
      throw new Error('Structure ZIP invalide : entrée centrale tronquée.');
    }
    const madeBy = view.getUint8(cursor + 5);
    const flags = view.getUint16(cursor + 8, true);
    const method = view.getUint16(cursor + 10, true);
    const compressedSize = view.getUint32(cursor + 20, true);
    const uncompressedSize = view.getUint32(cursor + 24, true);
    const nameLength = view.getUint16(cursor + 28, true);
    const extraLength = view.getUint16(cursor + 30, true);
    const commentLength = view.getUint16(cursor + 32, true);
    const diskStart = view.getUint16(cursor + 34, true);
    const externalAttributes = view.getUint32(cursor + 38, true);
    const localOffset = view.getUint32(cursor + 42, true);
    const recordEnd = cursor + 46 + nameLength + extraLength + commentLength;
    if (
      recordEnd > eocd || diskStart !== 0 ||
      compressedSize === 0xffffffff || uncompressedSize === 0xffffffff ||
      localOffset === 0xffffffff || (flags & 0x0001) !== 0 ||
      (method !== 0 && method !== 8)
    ) {
      throw new Error('Métadonnées ZIP invalides ou non prises en charge.');
    }

    let name: string;
    try {
      name = decoder.decode(bytes.subarray(cursor + 46, cursor + 46 + nameLength));
    } catch {
      throw new Error('Nom de fichier ZIP non UTF-8.');
    }
    if (!name || name.startsWith('/') || name.includes('\\') || name.split('/').includes('..') || seen.has(name)) {
      throw new Error(`Chemin ZIP invalide ou dupliqué : ${name}`);
    }
    seen.add(name);
    const isDirectory = name.endsWith('/');
    if (isDirectory) {
      if (!allowedDirectories.has(name) || uncompressedSize !== 0) {
        throw new Error(`Répertoire ZIP non autorisé : ${name}`);
      }
    } else {
      if (!allowedFiles.has(name)) {
        throw new Error(`Entrée non autorisée dans la sauvegarde ORION : ${name}`);
      }
      const unixMode = madeBy === 3 ? (externalAttributes >>> 16) & 0xffff : 0;
      if ((unixMode & 0o170000) === 0o120000) {
        throw new Error(`Lien symbolique interdit dans la sauvegarde : ${name}`);
      }
      expandedBytes += uncompressedSize;
      if (!Number.isSafeInteger(expandedBytes) || expandedBytes > MAX_PLAINTEXT_BYTES) {
        throw new Error('La sauvegarde décompressée dépasse la taille maximale autorisée.');
      }
    }

    if (localOffset + 30 > centralOffset || view.getUint32(localOffset, true) !== 0x04034b50) {
      throw new Error('En-tête local ZIP invalide.');
    }
    const localNameLength = view.getUint16(localOffset + 26, true);
    const localExtraLength = view.getUint16(localOffset + 28, true);
    const localNameStart = localOffset + 30;
    const localDataStart = localNameStart + localNameLength + localExtraLength;
    const centralName = bytes.subarray(cursor + 46, cursor + 46 + nameLength);
    const localName = bytes.subarray(localNameStart, localNameStart + localNameLength);
    if (
      localDataStart > centralOffset || localDataStart + compressedSize > centralOffset ||
      localNameLength !== nameLength ||
      localName.some((value, i) => value !== centralName[i])
    ) {
      throw new Error('En-tête local et répertoire central ZIP incohérents.');
    }
    cursor = recordEnd;
  }
  if (cursor !== centralOffset + centralSize) {
    throw new Error('Taille du répertoire central ZIP incohérente.');
  }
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
  preflightZipArchive(zipBytes);
  const zip = await JSZip.loadAsync(zipBytes);

  const fileKeys = Object.keys(zip.files).filter((name) => !zip.files[name].dir);
  if (fileKeys.length === 0) {
    throw new Error('La sauvegarde ne contient aucun fichier ORION DATA.');
  }
  if (fileKeys.length > 4096) {
    throw new Error('La sauvegarde contient trop de fichiers.');
  }

  const allowedFiles = new Set([
    'data/memory/facts.json',
    'data/knowledge/knowledge.json',
    'data/conversations/history.json',
    'data/tasks/tasks.json',
    'data/memory/experiential.json',
    'data/memory/private_vault.json',
    'data/preferences/settings.json',
  ]);
  let declaredExpandedBytes = 0;

  for (const name of fileKeys) {
    const entry = zip.files[name];
    const unixMode = typeof entry.unixPermissions === 'number' ? entry.unixPermissions : 0;
    const isSymlink = (unixMode & 0o170000) === 0o120000;
    if (isSymlink || !allowedFiles.has(name)) {
      throw new Error(`Entrée non autorisée dans la sauvegarde ORION : ${name}`);
    }

    // JSZip exposes the central-directory size on its compressed object.
    // Check it before calling async(), which would allocate the expanded entry.
    const compressedData = (entry as unknown as {
      _data?: { uncompressedSize?: unknown };
    })._data;
    const declaredSize = compressedData?.uncompressedSize;
    if (
      typeof declaredSize !== 'number' ||
      !Number.isSafeInteger(declaredSize) ||
      declaredSize < 0
    ) {
      throw new Error(`Taille déclarée invalide dans la sauvegarde : ${name}`);
    }
    declaredExpandedBytes += declaredSize;
    if (declaredExpandedBytes > MAX_PLAINTEXT_BYTES) {
      throw new Error('La sauvegarde décompressée dépasse la taille maximale autorisée.');
    }
  }

  const next: OrionBackupPayload = {
    memories: [...current.memories],
    knowledge: [...current.knowledge],
    history: [...current.history],
    tasks: current.tasks ? [...current.tasks] : undefined,
    experiential: current.experiential ? [...current.experiential] : undefined,
    privateVault: current.privateVault ? [...current.privateVault] : undefined,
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

  let totalExpandedBytes = 0;
  const readEntrySafely = async (entry: JSZip.JSZipObject): Promise<string> => {
    const declaredSize = (entry as unknown as {
      _data?: { uncompressedSize?: unknown };
    })._data?.uncompressedSize;
    if (
      typeof declaredSize !== 'number' ||
      !Number.isSafeInteger(declaredSize) ||
      declaredSize < 0 ||
      totalExpandedBytes + declaredSize > MAX_PLAINTEXT_BYTES
    ) {
      throw new Error('La sauvegarde décompressée dépasse la taille maximale autorisée.');
    }

    const raw = await entry.async('uint8array');
    if (raw.byteLength !== declaredSize) {
      throw new Error('Taille décompressée incohérente dans la sauvegarde.');
    }
    totalExpandedBytes += raw.byteLength;
    try {
      return new TextDecoder('utf-8', { fatal: true }).decode(raw);
    } catch {
      throw new Error('Encodage UTF-8 invalide dans la sauvegarde.');
    }
  };

  const VALID_PRIORITIES = new Set(['low', 'medium', 'high']);
  const VALID_STATUSES = new Set(['pending', 'in_progress', 'completed', 'cancelled']);

  const memoryFile = zip.file('data/memory/facts.json');
  if (memoryFile && checkConflict('data/memory/facts.json', current.memories.length > 0)) {
    const parsed: unknown = JSON.parse(await readEntrySafely(memoryFile));
    if (!Array.isArray(parsed)) {
      throw new Error('Format invalide pour data/memory/facts.json.');
    }
    next.memories = parsed
      .filter(
        (f): f is Record<string, unknown> =>
          Boolean(f) &&
          typeof f === 'object' &&
          typeof (f as Record<string, unknown>).id === 'string' &&
          typeof (f as Record<string, unknown>).subject === 'string' &&
          typeof (f as Record<string, unknown>).predicate === 'string' &&
          typeof (f as Record<string, unknown>).content === 'string'
      )
      .map((f) => {
        const fact: OrionMemoryFact = {
          id: f.id as string,
          subject: (f.subject as string).trim(),
          predicate: (f.predicate as string).trim(),
          value: typeof f.value === 'string' && f.value.trim() ? f.value.trim() : (f.content as string).trim(),
          content: (f.content as string).trim(),
          source: typeof f.source === 'string' && f.source.trim() ? f.source.trim() : 'backup:import',
          createdAtMillis:
            typeof f.createdAtMillis === 'number' && Number.isFinite(f.createdAtMillis)
              ? f.createdAtMillis
              : Date.now(),
          confidence:
            typeof f.confidence === 'number' && Number.isFinite(f.confidence)
              ? Math.max(0, Math.min(1, f.confidence))
              : 0.5,
          tags: Array.isArray(f.tags)
            ? f.tags.filter((t): t is string => typeof t === 'string' && t.trim().length > 0)
            : [],
        };
        if (f.scope === 'mission' || f.scope === 'personal') {
          fact.scope = f.scope;
        }
        return fact;
      });
    importedFiles++;
  }

  const knowledgeFile = zip.file('data/knowledge/knowledge.json');
  if (knowledgeFile && checkConflict('data/knowledge/knowledge.json', current.knowledge.length > 0)) {
    const parsed: unknown = JSON.parse(await readEntrySafely(knowledgeFile));
    if (!Array.isArray(parsed)) {
      throw new Error('Format invalide pour data/knowledge/knowledge.json.');
    }
    next.knowledge = parsed
      .filter(
        (k): k is Record<string, unknown> =>
          Boolean(k) &&
          typeof k === 'object' &&
          typeof (k as Record<string, unknown>).title === 'string' &&
          typeof (k as Record<string, unknown>).content === 'string'
      )
      .map((k) => {
        const item: OrionKnowledgeItem = {
          title: (k.title as string).trim(),
          content: (k.content as string).trim(),
          source: typeof k.source === 'string' ? k.source : null,
        };
        if (typeof k.createdAtMillis === 'number' && Number.isFinite(k.createdAtMillis)) {
          item.createdAtMillis = k.createdAtMillis;
        }
        return item;
      });
    importedFiles++;
  }

  const historyFile = zip.file('data/conversations/history.json');
  if (historyFile && checkConflict('data/conversations/history.json', current.history.length > 0)) {
    const parsed: unknown = JSON.parse(await readEntrySafely(historyFile));
    if (!Array.isArray(parsed)) {
      throw new Error('Format invalide pour data/conversations/history.json.');
    }
    next.history = parsed.filter((h): h is string => typeof h === 'string').slice(-200);
    importedFiles++;
  }

  const tasksFile = zip.file('data/tasks/tasks.json');
  if (tasksFile && checkConflict('data/tasks/tasks.json', (current.tasks?.length ?? 0) > 0)) {
    const parsed: unknown = JSON.parse(await readEntrySafely(tasksFile));
    if (!Array.isArray(parsed)) {
      throw new Error('Format invalide pour data/tasks/tasks.json.');
    }
    next.tasks = parsed
      .filter(
        (t): t is Record<string, unknown> =>
          Boolean(t) &&
          typeof t === 'object' &&
          typeof (t as Record<string, unknown>).id === 'string' &&
          typeof (t as Record<string, unknown>).title === 'string' &&
          ((t as Record<string, unknown>).title as string).trim().length > 0
      )
      .map((t) => ({
        id: t.id as string,
        title: (t.title as string).trim(),
        notes: typeof t.notes === 'string' ? t.notes : '',
        priority: (typeof t.priority === 'string' && VALID_PRIORITIES.has(t.priority)
          ? t.priority
          : 'medium') as OrionPersonalTask['priority'],
        status: (typeof t.status === 'string' && VALID_STATUSES.has(t.status)
          ? t.status
          : 'pending') as OrionPersonalTask['status'],
        dueAtMillis:
          typeof t.dueAtMillis === 'number' && Number.isFinite(t.dueAtMillis)
            ? t.dueAtMillis
            : null,
        reminderLabel: typeof t.reminderLabel === 'string' ? t.reminderLabel : null,
        createdAtMillis:
          typeof t.createdAtMillis === 'number' && Number.isFinite(t.createdAtMillis)
            ? t.createdAtMillis
            : Date.now(),
        updatedAtMillis:
          typeof t.updatedAtMillis === 'number' && Number.isFinite(t.updatedAtMillis)
            ? t.updatedAtMillis
            : Date.now(),
      }));
    importedFiles++;
  }

  const prefsFile = zip.file('data/preferences/settings.json');
  if (prefsFile) {
    const parsed: unknown = JSON.parse(await readEntrySafely(prefsFile));
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('Format invalide pour data/preferences/settings.json.');
    }
    const rawPrefs = parsed as Partial<OrionPreferences>;
    const sanitized: Partial<OrionPreferences> = {};
    if (typeof rawPrefs.theme === 'string') sanitized.theme = rawPrefs.theme;
    if (typeof rawPrefs.termuxAutoStart === 'boolean') sanitized.termuxAutoStart = rawPrefs.termuxAutoStart;
    if (typeof rawPrefs.personalMemoryEnabled === 'boolean') {
      sanitized.personalMemoryEnabled = rawPrefs.personalMemoryEnabled;
    }
    if (typeof rawPrefs.externalSearchEnabled === 'boolean') {
      sanitized.externalSearchEnabled = rawPrefs.externalSearchEnabled;
    }
    next.preferences = { ...(next.preferences ?? {}), ...sanitized };
    importedFiles++;
  }

  const parseSpaceRecords = (
    raw: unknown,
    space: 'experiential' | 'private_vault'
  ): OrionMemorySpaceRecord[] => {
    if (!Array.isArray(raw)) {
      throw new Error(`Format invalide pour ${space}.`);
    }
    return raw
      .filter(
        (r): r is Record<string, unknown> =>
          Boolean(r) &&
          typeof r === 'object' &&
          typeof (r as Record<string, unknown>).id === 'string' &&
          typeof (r as Record<string, unknown>).title === 'string' &&
          typeof (r as Record<string, unknown>).content === 'string'
      )
      .slice(0, 100)
      .map((r) => ({
        id: r.id as string,
        space,
        title: (r.title as string).trim(),
        content: (r.content as string).trim(),
        source: typeof r.source === 'string' && r.source.trim() ? r.source.trim() : 'backup:import',
        createdAtMillis:
          typeof r.createdAtMillis === 'number' && Number.isFinite(r.createdAtMillis)
            ? r.createdAtMillis
            : Date.now(),
      }));
  };

  const expFile = zip.file('data/memory/experiential.json');
  if (expFile && checkConflict('data/memory/experiential.json', (current.experiential?.length ?? 0) > 0)) {
    next.experiential = parseSpaceRecords(JSON.parse(await readEntrySafely(expFile)), 'experiential');
    importedFiles++;
  }

  const vaultFile = zip.file('data/memory/private_vault.json');
  if (vaultFile && checkConflict('data/memory/private_vault.json', (current.privateVault?.length ?? 0) > 0)) {
    next.privateVault = parseSpaceRecords(JSON.parse(await readEntrySafely(vaultFile)), 'private_vault');
    importedFiles++;
  }

  return { importedFiles, payload: next };
}
