/**
 * Gestionnaire de bibliothèque hors ligne Kiwix / ZIM pour ORION.
 *
 * Principes stricts :
 * - Aucune ressource externe n'est supposée installée : état initial honnête `RESSOURCE_ABSENTE`.
 * - Aucune empreinte SHA-256 factice : `expectedSha256` reste `null` tant qu'une valeur officielle n'est pas fournie.
 * - Vérification d'intégrité réelle via Web Crypto (`crypto.subtle.digest('SHA-256', ...)`).
 * - Liste blanche HTTPS stricte pour les sources de téléchargement Kiwix officielles.
 * - Budget de stockage avec réserve de sécurité obligatoire et consentement explicite > 200 Mo.
 */

export type KiwixArchiveStatus =
  | 'RESSOURCE_ABSENTE'
  | 'TELECHARGEMENT_EN_COURS'
  | 'INSTALLE_NON_VERIFIE'
  | 'VERIFIE'
  | 'ERREUR_INTEGRITE';

export type KiwixCategory =
  | 'encyclopedie'
  | 'medecine'
  | 'sciences'
  | 'education'
  | 'langue'
  | 'technique';

export interface KiwixCatalogEntry {
  id: string;
  title: string;
  description: string;
  language: string;
  category: KiwixCategory;
  filename: string;
  sizeMb: number;
  sourceUrl: string;
  /** Empreinte SHA-256 hexadécimale officielle si connue, sinon null (jamais inventée). */
  expectedSha256: string | null;
  verifiedSha256: string | null;
  installed: boolean;
  downloadedBytes: number;
  lastCheckedAt: string | null;
  indexedForCore: boolean;
  status: KiwixArchiveStatus;
}

export interface StorageBudgetResult {
  allowed: boolean;
  freeMb: number;
  requiredMb: number;
  reserveMb: number;
  remainingAfterMb: number;
  reason: string;
}

export interface DownloadPlanResult {
  allowed: boolean;
  requiresExplicitConsent: boolean;
  sourceAllowed: boolean;
  budget: StorageBudgetResult;
  resumeFromBytes: number;
  totalBytesEstimate: number;
  status: KiwixArchiveStatus;
  reason: string;
  commandHint: string | null;
}

export interface Sha256VerificationResult {
  computedSha256: string;
  expectedSha256: string | null;
  verified: boolean;
  status: KiwixArchiveStatus;
  reason: string;
  byteLength: number;
}

export const KIWIX_ALLOWED_HOSTS: readonly string[] = [
  'download.kiwix.org',
  'library.kiwix.org',
  'mirror.download.kiwix.org',
];

export const DEFAULT_STORAGE_RESERVE_MB = 500;
export const LARGE_DOWNLOAD_THRESHOLD_MB = 200;

const BYTES_PER_MB = 1024 * 1024;
const SHA256_HEX_REGEX = /^[a-f0-9]{64}$/i;

export function isAllowedKiwixSourceUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== 'https:') return false;
    return KIWIX_ALLOWED_HOSTS.includes(parsed.hostname.toLowerCase());
  } catch {
    return false;
  }
}

export function createDefaultKiwixCatalog(): KiwixCatalogEntry[] {
  return [
    {
      id: 'wikipedia_fr_all_mini',
      title: 'Wikipédia FR (Mini)',
      description: 'Sélection compacte d’articles francophones (résumés essentiels, optimisé mobile).',
      language: 'fr',
      category: 'encyclopedie',
      filename: 'wikipedia_fr_all_mini.zim',
      sizeMb: 3800,
      sourceUrl: 'https://download.kiwix.org/zim/wikipedia/',
      expectedSha256: null,
      verifiedSha256: null,
      installed: false,
      downloadedBytes: 0,
      lastCheckedAt: null,
      indexedForCore: false,
      status: 'RESSOURCE_ABSENTE',
    },
    {
      id: 'wikipedia_fr_top_nopic',
      title: 'Wikipédia FR (Essentiel sans images)',
      description: 'Articles majeurs sans médias lourds, bon compromis espace / richesse.',
      language: 'fr',
      category: 'encyclopedie',
      filename: 'wikipedia_fr_top_nopic.zim',
      sizeMb: 1200,
      sourceUrl: 'https://download.kiwix.org/zim/wikipedia/',
      expectedSha256: null,
      verifiedSha256: null,
      installed: false,
      downloadedBytes: 0,
      lastCheckedAt: null,
      indexedForCore: false,
      status: 'RESSOURCE_ABSENTE',
    },
    {
      id: 'wikimed_fr_all',
      title: 'Wikimed FR (Référence médicale)',
      description: 'Base documentaire médicale hors ligne (information générale, non substitutif à un médecin).',
      language: 'fr',
      category: 'medecine',
      filename: 'wikimed_fr_all_maxi.zim',
      sizeMb: 450,
      sourceUrl: 'https://download.kiwix.org/zim/other/',
      expectedSha256: null,
      verifiedSha256: null,
      installed: false,
      downloadedBytes: 0,
      lastCheckedAt: null,
      indexedForCore: false,
      status: 'RESSOURCE_ABSENTE',
    },
    {
      id: 'wiktionary_fr_all_nopic',
      title: 'Wiktionnaire FR (Sans images)',
      description: 'Dictionnaire complet francophone pour consultation lexicale locale.',
      language: 'fr',
      category: 'langue',
      filename: 'wiktionary_fr_all_nopic.zim',
      sizeMb: 620,
      sourceUrl: 'https://download.kiwix.org/zim/wiktionary/',
      expectedSha256: null,
      verifiedSha256: null,
      installed: false,
      downloadedBytes: 0,
      lastCheckedAt: null,
      indexedForCore: false,
      status: 'RESSOURCE_ABSENTE',
    },
    {
      id: 'wikibooks_fr_all_nopic',
      title: 'Wikilivres FR (Sans images)',
      description: 'Manuels libres techniques, scientifiques et éducatifs consultables hors ligne.',
      language: 'fr',
      category: 'education',
      filename: 'wikibooks_fr_all_nopic.zim',
      sizeMb: 190,
      sourceUrl: 'https://download.kiwix.org/zim/wikibooks/',
      expectedSha256: null,
      verifiedSha256: null,
      installed: false,
      downloadedBytes: 0,
      lastCheckedAt: null,
      indexedForCore: false,
      status: 'RESSOURCE_ABSENTE',
    },
    {
      id: 'zimgit_medicine_fr_pocket',
      title: 'Fiches premiers secours & prévention FR',
      description: 'Compact pour stockage restreint ; rappel : information éducative uniquement.',
      language: 'fr',
      category: 'medecine',
      filename: 'zimgit-medicine_fr.zim',
      sizeMb: 85,
      sourceUrl: 'https://download.kiwix.org/zim/other/',
      expectedSha256: null,
      verifiedSha256: null,
      installed: false,
      downloadedBytes: 0,
      lastCheckedAt: null,
      indexedForCore: false,
      status: 'RESSOURCE_ABSENTE',
    },
  ];
}

export async function computeSha256Hex(input: ArrayBuffer | Uint8Array): Promise<string> {
  if (!globalThis.crypto || !globalThis.crypto.subtle) {
    throw new Error('Web Crypto SHA-256 indisponible dans cet environnement.');
  }
  const view = input instanceof Uint8Array ? input : new Uint8Array(input);
  // Copie sur un ArrayBuffer standard pour compatibilité stricte TypeScript 5 / Web Crypto.
  const buffer = new ArrayBuffer(view.byteLength);
  new Uint8Array(buffer).set(view);
  const digest = await globalThis.crypto.subtle.digest('SHA-256', buffer);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export async function verifyArchiveSha256(
  bytes: ArrayBuffer | Uint8Array,
  expectedSha256: string | null,
): Promise<Sha256VerificationResult> {
  const byteLength = bytes instanceof Uint8Array ? bytes.byteLength : bytes.byteLength;
  const computedSha256 = await computeSha256Hex(bytes);

  if (!expectedSha256 || !expectedSha256.trim()) {
    return {
      computedSha256,
      expectedSha256: null,
      verified: false,
      status: 'INSTALLE_NON_VERIFIE',
      reason: 'Empreinte calculée avec succès, mais aucune empreinte officielle attendue n’est fournie pour validation croisée.',
      byteLength,
    };
  }

  const normalizedExpected = expectedSha256.trim().toLowerCase();
  if (!SHA256_HEX_REGEX.test(normalizedExpected)) {
    return {
      computedSha256,
      expectedSha256: normalizedExpected,
      verified: false,
      status: 'ERREUR_INTEGRITE',
      reason: 'Format d’empreinte SHA-256 attendue invalide (64 caractères hexadécimaux requis).',
      byteLength,
    };
  }

  if (computedSha256 === normalizedExpected) {
    return {
      computedSha256,
      expectedSha256: normalizedExpected,
      verified: true,
      status: 'VERIFIE',
      reason: 'Intégrité SHA-256 confirmée.',
      byteLength,
    };
  }

  return {
    computedSha256,
    expectedSha256: normalizedExpected,
    verified: false,
    status: 'ERREUR_INTEGRITE',
    reason: 'Empreinte SHA-256 différente de la valeur officielle attendue — archive rejetée.',
    byteLength,
  };
}

export function evaluateStorageBudget(
  entry: Pick<KiwixCatalogEntry, 'sizeMb' | 'downloadedBytes'>,
  freeMb: number,
  reserveMb: number = DEFAULT_STORAGE_RESERVE_MB,
): StorageBudgetResult {
  const safeFreeMb = Math.max(0, Number.isFinite(freeMb) ? freeMb : 0);
  const safeReserveMb = Math.max(0, Number.isFinite(reserveMb) ? reserveMb : DEFAULT_STORAGE_RESERVE_MB);
  const alreadyDownloadedMb = Math.min(entry.sizeMb, Math.max(0, entry.downloadedBytes / BYTES_PER_MB));
  const remainingDownloadMb = Math.max(0, entry.sizeMb - alreadyDownloadedMb);
  const remainingAfterMb = Math.round((safeFreeMb - remainingDownloadMb) * 10) / 10;

  if (remainingAfterMb < safeReserveMb) {
    return {
      allowed: false,
      freeMb: safeFreeMb,
      requiredMb: Math.round(remainingDownloadMb * 10) / 10,
      reserveMb: safeReserveMb,
      remainingAfterMb,
      reason: `Espace insuffisant : ${Math.round(remainingDownloadMb)} Mo requis + réserve de sécurité de ${safeReserveMb} Mo (disponible : ${Math.round(safeFreeMb)} Mo).`,
    };
  }

  return {
    allowed: true,
    freeMb: safeFreeMb,
    requiredMb: Math.round(remainingDownloadMb * 10) / 10,
    reserveMb: safeReserveMb,
    remainingAfterMb,
    reason: `Budget valide : environ ${Math.round(remainingAfterMb)} Mo resteront libres après installation.`,
  };
}

export class OrionKiwixLibrary {
  private entries: KiwixCatalogEntry[];

  constructor(initialEntries?: KiwixCatalogEntry[]) {
    this.entries = (initialEntries ?? createDefaultKiwixCatalog()).map((entry) => ({ ...entry }));
  }

  getCatalog(): KiwixCatalogEntry[] {
    return this.entries.map((entry) => ({ ...entry }));
  }

  getEntry(id: string): KiwixCatalogEntry | undefined {
    const found = this.entries.find((e) => e.id === id);
    return found ? { ...found } : undefined;
  }

  searchCatalog(query: string, language?: string, category?: KiwixCategory): KiwixCatalogEntry[] {
    const q = query.trim().toLowerCase();
    return this.entries
      .filter((entry) => {
        if (language && entry.language.toLowerCase() !== language.toLowerCase()) return false;
        if (category && entry.category !== category) return false;
        if (!q) return true;
        return (
          entry.title.toLowerCase().includes(q) ||
          entry.description.toLowerCase().includes(q) ||
          entry.category.toLowerCase().includes(q) ||
          entry.filename.toLowerCase().includes(q)
        );
      })
      .map((entry) => ({ ...entry }));
  }

  getSummary(): {
    totalEntries: number;
    installedCount: number;
    verifiedCount: number;
    absentCount: number;
    totalCatalogMb: number;
    installedMb: number;
  } {
    let installedCount = 0;
    let verifiedCount = 0;
    let absentCount = 0;
    let totalCatalogMb = 0;
    let installedMb = 0;
    for (const e of this.entries) {
      totalCatalogMb += e.sizeMb;
      if (e.installed) {
        installedCount += 1;
        installedMb += e.sizeMb;
      }
      if (e.status === 'VERIFIE') verifiedCount += 1;
      if (e.status === 'RESSOURCE_ABSENTE') absentCount += 1;
    }
    return {
      totalEntries: this.entries.length,
      installedCount,
      verifiedCount,
      absentCount,
      totalCatalogMb,
      installedMb,
    };
  }

  planDownload(
    id: string,
    options: {
      freeMb: number;
      userAuthorizedLargeDownload: boolean;
      reserveMb?: number;
    },
  ): DownloadPlanResult {
    const entry = this.entries.find((e) => e.id === id);
    if (!entry) {
      throw new Error(`Archive Kiwix introuvable : ${id}`);
    }

    const sourceAllowed = isAllowedKiwixSourceUrl(entry.sourceUrl);
    const budget = evaluateStorageBudget(entry, options.freeMb, options.reserveMb);
    const requiresExplicitConsent = entry.sizeMb > LARGE_DOWNLOAD_THRESHOLD_MB;
    const totalBytesEstimate = Math.round(entry.sizeMb * BYTES_PER_MB);

    if (!sourceAllowed) {
      return {
        allowed: false,
        requiresExplicitConsent,
        sourceAllowed: false,
        budget,
        resumeFromBytes: entry.downloadedBytes,
        totalBytesEstimate,
        status: entry.status,
        reason: 'Source refusée : seule une URL HTTPS provenant des domaines Kiwix autorisés est acceptée.',
        commandHint: null,
      };
    }

    if (!budget.allowed) {
      return {
        allowed: false,
        requiresExplicitConsent,
        sourceAllowed: true,
        budget,
        resumeFromBytes: entry.downloadedBytes,
        totalBytesEstimate,
        status: entry.status,
        reason: budget.reason,
        commandHint: null,
      };
    }

    if (requiresExplicitConsent && !options.userAuthorizedLargeDownload) {
      return {
        allowed: false,
        requiresExplicitConsent: true,
        sourceAllowed: true,
        budget,
        resumeFromBytes: entry.downloadedBytes,
        totalBytesEstimate,
        status: entry.status,
        reason: `Autorisation explicite requise : cette archive (${entry.sizeMb} Mo) dépasse le seuil de ${LARGE_DOWNLOAD_THRESHOLD_MB} Mo.`,
        commandHint: null,
      };
    }

    const commandHint = `curl -fL -C - -o "$ORION_HOME/kiwix/${entry.filename}" "${entry.sourceUrl}${entry.filename}"`;
    return {
      allowed: true,
      requiresExplicitConsent,
      sourceAllowed: true,
      budget,
      resumeFromBytes: entry.downloadedBytes,
      totalBytesEstimate,
      status: entry.downloadedBytes > 0 ? 'TELECHARGEMENT_EN_COURS' : entry.status,
      reason: entry.downloadedBytes > 0
        ? `Reprise autorisée à partir de ${Math.round(entry.downloadedBytes / BYTES_PER_MB)} Mo via Termux.`
        : 'Plan validé. Exécuter le téléchargement dans Termux puis vérifier le SHA-256 local.',
      commandHint,
    };
  }

  recordPartialProgress(id: string, downloadedBytes: number): KiwixCatalogEntry {
    const entry = this.entries.find((e) => e.id === id);
    if (!entry) throw new Error(`Archive Kiwix introuvable : ${id}`);
    const maxBytes = Math.round(entry.sizeMb * BYTES_PER_MB);
    const clamped = Math.max(0, Math.min(maxBytes, Math.round(downloadedBytes)));
    entry.downloadedBytes = clamped;
    entry.lastCheckedAt = new Date().toISOString();
    if (clamped === 0) {
      entry.installed = false;
      entry.status = 'RESSOURCE_ABSENTE';
    } else if (clamped < maxBytes) {
      entry.installed = false;
      entry.status = 'TELECHARGEMENT_EN_COURS';
    } else {
      entry.installed = true;
      entry.status = entry.verifiedSha256 ? 'VERIFIE' : 'INSTALLE_NON_VERIFIE';
    }
    return { ...entry };
  }

  async verifyEntryBytes(
    id: string,
    bytes: ArrayBuffer | Uint8Array,
    overrideExpectedSha256?: string | null,
  ): Promise<{ entry: KiwixCatalogEntry; verification: Sha256VerificationResult }> {
    const entry = this.entries.find((e) => e.id === id);
    if (!entry) throw new Error(`Archive Kiwix introuvable : ${id}`);
    const expected = overrideExpectedSha256 !== undefined ? overrideExpectedSha256 : entry.expectedSha256;
    const verification = await verifyArchiveSha256(bytes, expected);
    entry.lastCheckedAt = new Date().toISOString();
    entry.verifiedSha256 = verification.verified ? verification.computedSha256 : null;
    entry.status = verification.status;
    entry.installed = verification.status === 'VERIFIE' || verification.status === 'INSTALLE_NON_VERIFIE';
    if (entry.installed) {
      entry.downloadedBytes = Math.max(entry.downloadedBytes, verification.byteLength);
      entry.indexedForCore = verification.verified;
    } else {
      entry.indexedForCore = false;
    }
    return { entry: { ...entry }, verification };
  }

  removeEntry(id: string, authorized: boolean): KiwixCatalogEntry {
    if (!authorized) {
      throw new Error('Suppression refusée : confirmation utilisateur explicite requise.');
    }
    const entry = this.entries.find((e) => e.id === id);
    if (!entry) throw new Error(`Archive Kiwix introuvable : ${id}`);
    entry.installed = false;
    entry.downloadedBytes = 0;
    entry.verifiedSha256 = null;
    entry.indexedForCore = false;
    entry.status = 'RESSOURCE_ABSENTE';
    entry.lastCheckedAt = new Date().toISOString();
    return { ...entry };
  }

  exportCatalogManifest(): {
    schema: 'orion.kiwix.manifest/v1';
    exportedAt: string;
    allowedHosts: string[];
    reserveMb: number;
    largeDownloadThresholdMb: number;
    summary: ReturnType<OrionKiwixLibrary['getSummary']>;
    entries: KiwixCatalogEntry[];
  } {
    return {
      schema: 'orion.kiwix.manifest/v1',
      exportedAt: new Date().toISOString(),
      allowedHosts: [...KIWIX_ALLOWED_HOSTS],
      reserveMb: DEFAULT_STORAGE_RESERVE_MB,
      largeDownloadThresholdMb: LARGE_DOWNLOAD_THRESHOLD_MB,
      summary: this.getSummary(),
      entries: this.getCatalog(),
    };
  }
}
