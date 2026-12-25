import JSZip from 'jszip';
import { describe, expect, it } from 'vitest';
import {
  decryptOrionBackup,
  encryptOrionBackup,
  exportEncryptedDataArchive,
  importEncryptedDataArchive,
  OrionBackupPayload,
} from '../core/OrionDataBackup';

const PASS = 'une-phrase-secrete-solide-2026';

function patchCentralDirectoryUncompressedSize(
  bytes: Uint8Array,
  filename: string,
  size: number
): boolean {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const encoder = new TextEncoder();
  const expectedName = encoder.encode(filename);
  for (let offset = 0; offset <= bytes.byteLength - 46; offset++) {
    if (view.getUint32(offset, true) !== 0x02014b50) continue;
    const nameLength = view.getUint16(offset + 28, true);
    const nameStart = offset + 46;
    if (nameLength !== expectedName.length || nameStart + nameLength > bytes.length) continue;
    const actualName = bytes.subarray(nameStart, nameStart + nameLength);
    if (!expectedName.every((value, index) => actualName[index] === value)) continue;
    view.setUint32(offset + 24, size, true);
    return true;
  }
  return false;
}

describe('ORIONBK1 encrypted backup cipher', () => {
  it('round-trips plaintext with PBKDF2-SHA256 + AES-256-GCM and ORIONBK1 header', async () => {
    const plain = new TextEncoder().encode('Données sensibles ORION');
    const envelope = await encryptOrionBackup(plain, PASS);

    const magic = new TextDecoder().decode(envelope.slice(0, 8));
    expect(magic).toBe('ORIONBK1');
    expect(envelope[8]).toBe(1);

    const decrypted = await decryptOrionBackup(envelope, PASS);
    expect(new TextDecoder().decode(decrypted)).toBe('Données sensibles ORION');
  });

  it('rejects short passphrases, wrong passphrases, and tampered header AAD', async () => {
    const plain = new TextEncoder().encode('secret');
    await expect(encryptOrionBackup(plain, 'tropcourt')).rejects.toThrow(/12 caractères/);

    const envelope = await encryptOrionBackup(plain, PASS);
    await expect(decryptOrionBackup(envelope, 'mauvaise-phrase-secrete')).rejects.toThrow(
      /Authentification échouée/
    );

    // Tamper with salt byte inside AAD header
    const tampered = new Uint8Array(envelope);
    tampered[15] ^= 0xff;
    await expect(decryptOrionBackup(tampered, PASS)).rejects.toThrow(/Authentification échouée/);

    // Tamper with magic
    const badMagic = new Uint8Array(envelope);
    badMagic[0] = 'X'.charCodeAt(0);
    await expect(decryptOrionBackup(badMagic, PASS)).rejects.toThrow(/inconnu/);
  });
});

describe('Encrypted data archive export/import & conflict policies', () => {
  const samplePayload: OrionBackupPayload = {
    memories: [
      {
        id: 'm1',
        subject: 'Utilisateur',
        predicate: 'appareil',
        value: 'Infinix',
        content: 'Infinix Note',
        source: 'user',
        createdAtMillis: 1700000000000,
        confidence: 0.9,
        tags: ['device'],
      },
    ],
    knowledge: [{ title: 'Doc 1', content: 'Contenu test', source: 'document-local-import:txt' }],
    history: ['MOI: Bonjour', 'ORION: Salut'],
    preferences: { theme: 'FUTURISTE' },
  };

  it('exports and imports into empty store', async () => {
    const archive = await exportEncryptedDataArchive(samplePayload, PASS);
    const result = await importEncryptedDataArchive(
      archive,
      PASS,
      { memories: [], knowledge: [], history: [] },
      'REJECT_EXISTING'
    );

    expect(result.importedFiles).toBe(4);
    expect(result.payload.memories).toEqual(samplePayload.memories);
    expect(result.payload.knowledge).toEqual(samplePayload.knowledge);
    expect(result.payload.history).toEqual(samplePayload.history);
    expect(result.payload.preferences?.theme).toBe('FUTURISTE');
  });

  it('enforces REJECT_EXISTING, KEEP_EXISTING, and REPLACE_EXISTING policies', async () => {
    const archive = await exportEncryptedDataArchive(samplePayload, PASS);
    const existing: OrionBackupPayload = {
      memories: [
        {
          id: 'old',
          subject: 'Ancien',
          predicate: 'p',
          value: 'v',
          content: 'old fact',
          source: 'old',
          createdAtMillis: 1,
          confidence: 0.5,
          tags: [],
        },
      ],
      knowledge: [],
      history: [],
    };

    await expect(
      importEncryptedDataArchive(archive, PASS, existing, 'REJECT_EXISTING')
    ).rejects.toThrow(/Conflit détecté/);

    const kept = await importEncryptedDataArchive(archive, PASS, existing, 'KEEP_EXISTING');
    expect(kept.payload.memories[0].id).toBe('old');
    expect(kept.payload.knowledge.length).toBe(1);

    const replaced = await importEncryptedDataArchive(archive, PASS, existing, 'REPLACE_EXISTING');
    expect(replaced.payload.memories[0].id).toBe('m1');
  });

  it('rejects archives containing path-traversal entries', async () => {
    const evilZip = new JSZip();
    evilZip.file('data/../evil.txt', 'bad');
    const encrypted = await encryptOrionBackup(
      await evilZip.generateAsync({ type: 'uint8array' }),
      PASS
    );

    await expect(
      importEncryptedDataArchive(
        encrypted,
        PASS,
        { memories: [], knowledge: [], history: [] },
        'REPLACE_EXISTING'
      )
    ).rejects.toThrow(/invalide|non autorisée/i);
  });


  it('rejects declared ZIP expansion above the limit before extracting an entry', async () => {
    const zip = new JSZip();
    zip.file('data/memory/facts.json', '[]');
    const bytes = await zip.generateAsync({ type: 'uint8array', compression: 'DEFLATE' });
    expect(patchCentralDirectoryUncompressedSize(bytes, 'data/memory/facts.json', 64 * 1024 * 1024 + 1)).toBe(true);
    const encrypted = await encryptOrionBackup(bytes, PASS);

    await expect(
      importEncryptedDataArchive(
        encrypted,
        PASS,
        { memories: [], knowledge: [], history: [] },
        'REPLACE_EXISTING'
      )
    ).rejects.toThrow(/taille maximale/);
  });

  it('rejects files outside the ORION backup manifest', async () => {
    const zip = new JSZip();
    zip.file('data/unknown/payload.json', '{}');
    const encrypted = await encryptOrionBackup(
      await zip.generateAsync({ type: 'uint8array' }),
      PASS
    );

    await expect(
      importEncryptedDataArchive(
        encrypted,
        PASS,
        { memories: [], knowledge: [], history: [] },
        'REPLACE_EXISTING'
      )
    ).rejects.toThrow(/non autorisée/);
  });

  it('rejects malformed non-array JSON inside an encrypted backup', async () => {
    const badZip = new JSZip();
    badZip.file('data/memory/facts.json', JSON.stringify({ not: 'an-array' }));
    const encrypted = await encryptOrionBackup(
      await badZip.generateAsync({ type: 'uint8array' }),
      PASS
    );

    await expect(
      importEncryptedDataArchive(
        encrypted,
        PASS,
        { memories: [], knowledge: [], history: [] },
        'REPLACE_EXISTING'
      )
    ).rejects.toThrow(/Format invalide/);
  });
});
