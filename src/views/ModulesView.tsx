import React, { useRef, useState } from 'react';
import {
  Brain,
  Compass,
  Database,
  FileUp,
  Globe,
  Library,
  Mic,
  Search,
  Shield,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import {
  OrionCapabilityDescriptor,
  OrionKnowledgeItem,
  OrionPageId,
} from '../core/types';
import { OrionModal } from '../components/OrionModal';
import type { OrionCore } from '../core/OrionCore';
import type { BridgeStatusPayload } from '../core/OrionApiAdapter';
import { toSafeExternalUrl } from '../core/OrionApiAdapter';
import {
  DEFAULT_STORAGE_RESERVE_MB,
  KiwixCatalogEntry,
  LARGE_DOWNLOAD_THRESHOLD_MB,
  OrionKiwixLibrary,
} from '../core/OrionKiwixLibrary';

interface ModulesViewProps {
  architectureOverview: ReturnType<OrionCore['getArchitectureOverview']>;
  interfaceRoutes: Array<{ id: string; title: string }>;
  onTestVision: (file: File) => void;
  onTestMedia: (mediaType: 'audio-tone' | 'video-title') => void;
  bridgeStatus?: BridgeStatusPayload | null;
  capabilities: OrionCapabilityDescriptor[];
  importingDocument: boolean;
  kiwixLibrary?: OrionKiwixLibrary;
  availableStorageMb?: number | null;
  onNotify?: (message: string) => void;
  onNavigate: (page: OrionPageId) => void;
  onImportDocument: (file: File) => void;
  onTestSearch: (query: string) => Promise<OrionKnowledgeItem[]>;
}

export const ModulesView: React.FC<ModulesViewProps> = ({
  architectureOverview,
  interfaceRoutes,
  onTestVision,
  onTestMedia,
  bridgeStatus = null,
  capabilities,
  importingDocument,
  kiwixLibrary,
  availableStorageMb = null,
  onNotify,
  onNavigate,
  onImportDocument,
  onTestSearch,
}) => {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const visionFileInputRef = useRef<HTMLInputElement | null>(null);
  const zimFileInputRef = useRef<HTMLInputElement | null>(null);
  const [searchModalOpen, setSearchModalOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<OrionKnowledgeItem[] | null>(null);
  const [searching, setSearching] = useState(false);
  const [systemModalOpen, setSystemModalOpen] = useState(false);
  const [kiwixModalOpen, setKiwixModalOpen] = useState(false);
  const [kiwixQuery, setKiwixQuery] = useState('');
  const [kiwixTick, setKiwixTick] = useState(0);
  const [kiwixConsent, setKiwixConsent] = useState(false);
  const [selectedKiwixId, setSelectedKiwixId] = useState<string | null>(null);
  const [expectedShaInput, setExpectedShaInput] = useState('');
  const [kiwixFeedback, setKiwixFeedback] = useState<string | null>(null);
  const [verifyingZim, setVerifyingZim] = useState(false);
  const verifyTargetIdRef = useRef<string | null>(null);
  const executionCoverage = architectureOverview.runtimeArchitecture.mainDomainExecutionCoverage;

  const handleFileChange = (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (file) onImportDocument(file);
  };

  const handleSearch = async (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = searchQuery.trim();
    if (!trimmed) return;
    setSearching(true);
    try {
      const results = await onTestSearch(trimmed);
      setSearchResults(results);
    } finally {
      setSearching(false);
    }
  };

  const modules = [
    {
      title: 'Intelligence artificielle',
      description: 'État du moteur Qwen / Termux, profil matériel et diagnostic du routeur.',
      icon: Brain,
      action: () => onNavigate('INTELLIGENCE'),
    },
    {
      title: 'Voix',
      description: 'Reconnaissance et synthèse vocale française via Web Speech API.',
      icon: Mic,
      action: () => onNavigate('VOIX'),
    },
    {
      title: 'Mémoire',
      description: 'Conservation locale structurée, base de connaissances et historique.',
      icon: Database,
      action: () => onNavigate('MEMOIRE'),
    },
    {
      title: 'Recherche',
      description:
        'Recherche distante via Wikipédia en français. Tester une requête et examiner les sources.',
      icon: Globe,
      action: () => setSearchModalOpen(true),
    },
    {
      title: 'Master Agent',
      description:
        'Décomposer une demande, mobiliser la mémoire et la recherche, puis coordonner la synthèse.',
      icon: Compass,
      action: () => onNavigate('MASTER_AGENT'),
    },
    {
      title: 'Importer un document',
      description: importingDocument
        ? 'Import et extraction du document en cours…'
        : 'Importer TXT, Markdown, CSV, JSON, XML, DOCX, XLSX ou PPTX dans la base locale.',
      icon: FileUp,
      action: () => fileInputRef.current?.click(),
    },
    {
      title: 'Système',
      description: 'Registre des capacités CORE et état des autorisations du navigateur.',
      icon: Shield,
      action: () => setSystemModalOpen(true),
    },
    ...(kiwixLibrary
      ? [
          {
            title: 'Bibliothèque hors ligne Kiwix / ZIM',
            description:
              'Catalogue hors ligne, contrôle du budget stockage et vérification SHA-256 réelle.',
            icon: Library,
            action: () => setKiwixModalOpen(true),
          },
        ]
      : []),
  ];

  const kiwixEntries: KiwixCatalogEntry[] = kiwixLibrary
    ? kiwixLibrary.searchCatalog(kiwixQuery)
    : [];
  const kiwixSummary = kiwixLibrary ? kiwixLibrary.getSummary() : null;
  void kiwixTick;

  const handlePlanKiwixDownload = (entryId: string) => {
    if (!kiwixLibrary) return;
    const freeMb = availableStorageMb ?? 2048;
    const plan = kiwixLibrary.planDownload(entryId, {
      freeMb,
      userAuthorizedLargeDownload: kiwixConsent,
    });
    setSelectedKiwixId(entryId);
    setKiwixFeedback(
      plan.commandHint ? `${plan.reason}\nCommande Termux : ${plan.commandHint}` : plan.reason,
    );
    if (!plan.allowed && onNotify) onNotify(plan.reason);
  };

  const handleTriggerVerifyZim = (entryId: string) => {
    verifyTargetIdRef.current = entryId;
    zimFileInputRef.current?.click();
  };

  const handleVerifyZimFile = async (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    const targetId = verifyTargetIdRef.current;
    if (!file || !targetId || !kiwixLibrary) return;
    setVerifyingZim(true);
    try {
      const bytes = await file.arrayBuffer();
      const { verification } = await kiwixLibrary.verifyEntryBytes(
        targetId,
        bytes,
        expectedShaInput.trim() ? expectedShaInput.trim() : undefined,
      );
      setKiwixTick((t) => t + 1);
      setKiwixFeedback(
        `${verification.reason}\nFichier : ${file.name} (${file.size} octets)\nSHA-256 calculé : ${verification.computedSha256}`,
      );
      onNotify?.(verification.reason);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Échec de la vérification SHA-256.';
      setKiwixFeedback(message);
      onNotify?.(message);
    } finally {
      setVerifyingZim(false);
    }
  };

  const handleRemoveKiwixEntry = (entryId: string) => {
    if (!kiwixLibrary) return;
    kiwixLibrary.removeEntry(entryId, true);
    setKiwixTick((t) => t + 1);
    setKiwixFeedback('Entrée réinitialisée à RESSOURCE_ABSENTE.');
    onNotify?.('Référence Kiwix réinitialisée.');
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <div>
        <h2 className="font-display text-2xl font-bold">Architecture ORION</h2>
        <p className="mt-1 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
          Vue de référence et état réel des raccordements connus par CORE.
        </p>
      </div>

      <section
        className="space-y-4 rounded-2xl border p-4"
        style={{ backgroundColor: 'var(--orion-panel)', borderColor: 'var(--orion-border)' }}
        aria-label="Tableau de bord de l'architecture ORION"
      >
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="font-display text-lg font-semibold" style={{ color: 'var(--orion-accent)' }}>
              Référentiel architectural vivant
            </h3>
            <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              Les statuts distinguent les spécifications, les raccordements et les exécutions démontrées.
            </p>
          </div>
          <span className="rounded-full border px-3 py-1 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
            CORE · {architectureOverview.runtimeArchitecture.validation.valid ? 'Structure cohérente' : 'Vérification requise'}
          </span>
        </div>

        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {[
            ['Familles', architectureOverview.families.length],
            ['Domaines principaux', architectureOverview.runtimeArchitecture.mainDomains.length],
            ['Domaines spécialisés', architectureOverview.specializedDomains.length],
            ['Groupes transversaux', architectureOverview.transversalGroups.length],
            ['Regroupements', architectureOverview.runtimeArchitecture.groupings.length],
            ['États de cycle de vie', architectureOverview.lifecycleStates.length],
            ['Espaces mémoire', architectureOverview.runtimeArchitecture.memories.length],
            ['Connexions', architectureOverview.runtimeArchitecture.connections.length],
          ].map(([label, value]) => (
            <div key={String(label)} className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <div className="font-display text-2xl font-bold tabular-nums">{value}</div>
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>{label}</div>
            </div>
          ))}
        </div>

        <section className="rounded-xl border p-4 space-y-3" style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-panel)' }} aria-label="Banc d'essai local des capacités">
          <div>
            <h3 className="font-semibold">Banc d’essai des capacités locales</h3>
            <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              Chaque essai passe par l’exécuteur du domaine concerné et CORE. Les résultats sont locaux et ne sont pas enregistrés automatiquement.
            </p>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
            <button type="button" onClick={() => visionFileInputRef.current?.click()}
              className="rounded-lg border p-3 text-left text-sm font-semibold" style={{ borderColor: 'var(--orion-border)' }}>
              Tester la vision sur une image
              <span className="mt-1 block text-xs font-normal" style={{ color: 'var(--orion-text-muted)' }}>Image fournie · 8 Mio maximum · aucune caméra</span>
            </button>
            <button type="button" onClick={() => onTestMedia('audio-tone')}
              className="rounded-lg border p-3 text-left text-sm font-semibold" style={{ borderColor: 'var(--orion-border)' }}>
              Tester la génération audio
              <span className="mt-1 block text-xs font-normal" style={{ color: 'var(--orion-text-muted)' }}>Signal WAV synthétique de 2 secondes</span>
            </button>
            <button type="button" onClick={() => onTestMedia('video-title')}
              className="rounded-lg border p-3 text-left text-sm font-semibold" style={{ borderColor: 'var(--orion-border)' }}>
              Tester la génération vidéo
              <span className="mt-1 block text-xs font-normal" style={{ color: 'var(--orion-text-muted)' }}>Carton WebM animé de 3 secondes</span>
            </button>
          </div>
        </section>

        <section className="rounded-xl border p-4 space-y-3" style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-panel)' }} aria-label="Interfaces de l'application ORION">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="font-semibold">Interfaces raccordées à l’application</h3>
            <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>{interfaceRoutes.length} vues déclarées dans le shell React</span>
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
            {interfaceRoutes.map((route) => (
              <button key={route.id} type="button" onClick={() => onNavigate(route.id as OrionPageId)}
                className="rounded-lg border p-2 text-left text-xs transition-colors"
                style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-bg)' }}>
                <span className="block font-semibold">{route.title}</span>
                <span style={{ color: 'var(--orion-text-muted)' }}>{route.id}</span>
              </button>
            ))}
          </div>
          <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Cette liste vérifie les routes déclarées dans le shell principal. Elle ne prétend pas valider chaque interaction interne ni les interfaces natives Android.
          </p>
        </section>

        <section className="rounded-xl border p-4 space-y-3" style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-panel)' }} aria-label="État des six espaces mémoire">
          <div className="flex items-center justify-between gap-2">
            <h3 className="font-semibold">Six espaces mémoire — raccordement des backends</h3>
            <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              {architectureOverview.runtimeArchitecture.memoryBackendCoverage.filter((space) => space.connected).length}/6 connectés
            </span>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
            {architectureOverview.runtimeArchitecture.memoryBackendCoverage.map((space) => (
              <div key={space.space} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <div className="flex items-center justify-between gap-2 text-sm">
                  <strong>{space.space}</strong>
                  <span>{space.connected ? 'Backend présent' : 'Backend absent'}</span>
                </div>
                <div className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{space.owner}</div>
              </div>
            ))}
          </div>
          <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Un backend déclaré connecté ne suffit pas à démontrer l’intégrité des données, la persistance après redémarrage ou l’application complète des permissions.
          </p>
        </section>

        <section className="rounded-xl border p-4 space-y-3" style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-panel)' }} aria-label="Raccordement réel des domaines CORE">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="font-semibold">Raccordement réel à CORE</h3>
            <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>Mesure des gestionnaires et adaptateurs présents au démarrage</span>
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
            <div className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <div className="text-2xl font-bold tabular-nums">{executionCoverage.totalDomains}</div>
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>Domaines définis</div>
            </div>
            <div className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <div className="text-2xl font-bold tabular-nums">{executionCoverage.executorSlots}</div>
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>Emplacements exécuteurs</div>
            </div>
            <div className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <div className="text-2xl font-bold tabular-nums">{executionCoverage.capabilityHandlers}</div>
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>Gestionnaires enregistrés</div>
            </div>
            <div className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <div className="text-2xl font-bold tabular-nums">{executionCoverage.domainsWithHandlersAndRequiredAdapters}</div>
              <div className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>Domaines avec raccordements requis</div>
            </div>
          </div>
          <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Un gestionnaire présent ne prouve pas à lui seul qu’un service externe, un appareil ou une capacité avancée est disponible. Les essais réels restent distincts.
          </p>
          {(executionCoverage.missingCapabilityHandlers.length > 0 || executionCoverage.missingRuntimeAdapters.length > 0) && (
            <details className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
              <summary className="cursor-pointer text-sm font-medium">Éléments encore non raccordés ({executionCoverage.missingCapabilityHandlers.length + executionCoverage.missingRuntimeAdapters.length})</summary>
              <div className="mt-2 space-y-1 text-xs">
                {executionCoverage.missingRuntimeAdapters.map((id: string) => (
                  <div key={'adapter-' + id}>Adaptateur requis absent : {id}</div>
                ))}
                {executionCoverage.missingCapabilityHandlers.map((id: string) => (
                  <div key={'handler-' + id}>Gestionnaire absent : {id}</div>
                ))}
              </div>
            </details>
          )}
        </section>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">8 familles et 32 domaines principaux</summary>
          <div className="mt-3 space-y-3">
            {architectureOverview.families.map((family) => (
              <div key={family.id} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <div className="flex items-center justify-between gap-2">
                  <strong>{family.id}. {family.name}</strong>
                  <span className="text-xs tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
                    {architectureOverview.mainDomains32.filter((domain) => domain.familyId === family.id).length} domaines
                  </span>
                </div>
                <div className="mt-2 space-y-2">
                  {architectureOverview.runtimeArchitecture.mainDomains
                    .filter((domain) => domain.familyId === family.id)
                    .map((domain) => (
                      <div key={domain.id} className="border-t pt-2" style={{ borderColor: 'var(--orion-border)' }}>
                        <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                          <span>{domain.ordinal}. {domain.name}</span>
                          <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                            {domain.capabilities.every((capability) => !executionCoverage.missingCapabilityHandlers.includes(domain.id + ':' + capability)) &&
                              !executionCoverage.missingRuntimeAdapters.includes(domain.id)
                              ? 'Gestionnaires et adaptateurs présents'
                              : 'Raccordement incomplet — ' + domain.capabilities.filter((capability) => executionCoverage.missingCapabilityHandlers.includes(domain.id + ':' + capability)).length + ' capacité(s) manquante(s)'}
                          </span>
                        </div>
                        <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{domain.mission}</p>
                        <p className="mt-1 text-xs">Responsabilités : {domain.responsibilities.join(' · ')}</p>
                        <p className="mt-1 text-xs">Capacités : {domain.capabilities.join(' · ')}</p>
                        <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                          Entrées : {domain.inputContract.join(', ')} · Sorties : {domain.outputContract.join(', ')}
                        </p>
                        <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                          Mode : {domain.executionMode} · Risque : {domain.riskClass} · Dépendances : {domain.dependencies.join(', ') || 'aucune déclarée'}
                        </p>
                      </div>
                    ))}
                </div>
              </div>
            ))}
          </div>
        </details>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">10 domaines spécialisés — activation à la demande</summary>
          <div className="mt-3 grid gap-2 sm:grid-cols-2">
            {architectureOverview.specializedDomains.map((domain) => (
              <div key={domain.id} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <div className="flex items-center justify-between gap-2">
                  <strong className="text-sm">{domain.name}</strong>
                  <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>{domain.state}</span>
                </div>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{domain.description}</p>
                <p className="mt-2 text-xs">Activation : à la demande · Retour au repos après invocation.</p>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  Permissions : {domain.permissions.join(', ') || 'aucune permission spéciale déclarée'}.
                </p>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  Analyse approfondie via Qwen : {domain.requiresQwenForDeepAnalysis ? 'possible si runtime local disponible' : 'non requise'}.
                </p>
              </div>
            ))}
          </div>
          <p className="mt-2 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Le retour à IDLE est géré par le moteur; le déchargement physique du code n'est pas démontré.
          </p>
        </details>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">11 regroupements fonctionnels</summary>
          <div className="mt-3 space-y-2">
            {architectureOverview.runtimeArchitecture.groupings.map((group) => (
              <div key={group.id} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <strong className="text-sm">{group.id}. {group.name}</strong>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{group.primaryOwner}</p>
                <p className="mt-1 text-xs">{group.purpose}</p>
                <p className="mt-1 text-xs">Responsabilités : {group.responsibilities.join(' · ')}</p>
                <p className="mt-1 text-xs">Entrées : {group.inputs.join(', ')} · Sorties : {group.outputs.join(', ')}</p>
                <p className="mt-1 text-xs">Domaines associés : {group.domainIds.map((id) => id.replace('main-domain-', '')).join(', ') || 'À définir'}.</p>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  Contraintes : {group.constraints.join(' · ')}. Association dérivée du catalogue, à valider.
                </p>
              </div>
            ))}
          </div>
        </details>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">12 groupes transversaux et cycle de vie</summary>
          <div className="mt-3 grid gap-2 sm:grid-cols-2">
            {architectureOverview.transversalGroups.map((group) => (
              <div key={group.id} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <strong className="text-sm">Groupe {group.id} · {group.name}</strong>
                <p className="mt-1 text-xs">{group.classification} · {group.state}</p>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{group.mission}</p>
              </div>
            ))}
          </div>
          <div className="mt-3 flex flex-wrap gap-2">
            {architectureOverview.lifecycleStates.map((state) => (
              <span key={state} className="rounded-full border px-2 py-1 text-xs" style={{ borderColor: 'var(--orion-border)' }}>{state}</span>
            ))}
          </div>
          <p className="mt-2 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Le gestionnaire suit désormais les familles, domaines catalogués, spécialisations, groupes, regroupements, mémoires, connexions et l'interface.
          </p>
          <div className="mt-3 max-h-64 space-y-1 overflow-y-auto rounded-lg border p-2" style={{ borderColor: 'var(--orion-border)' }}>
            {architectureOverview.lifecycle.map((record) => (
              <div key={record.componentId} className="flex flex-wrap items-center justify-between gap-2 border-b py-1 text-xs last:border-b-0" style={{ borderColor: 'var(--orion-border)' }}>
                <span>{record.label} <span style={{ color: 'var(--orion-text-muted)' }}>({record.componentId})</span></span>
                <strong>{record.state}</strong>
              </div>
            ))}
          </div>
        </details>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">6 espaces mémoire et raccordement des stockages</summary>
          <div className="mt-3 space-y-2">
            {architectureOverview.runtimeArchitecture.memories.map((memory) => {
              const coverage = architectureOverview.runtimeArchitecture.memoryBackendCoverage.find((item) => item.space === memory.id);
              return (
                <div key={memory.id} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                  <div className="flex items-center justify-between gap-2">
                    <strong className="text-sm">{memory.label}</strong>
                    <span className="text-xs">
                      {coverage?.connected
                        ? memory.persistenceEvidence === 'NOT_PROVEN_HERE'
                          ? 'Gestionnaire présent · persistance à vérifier'
                          : 'Backend relié'
                        : 'Backend manquant'}
                    </span>
                  </div>
                  <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{memory.backingStore}</p>
                  <p className="mt-1 text-xs">{memory.notes}</p>
                </div>
              );
            })}
          </div>
          <p className="mt-3 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Façade six backends : {architectureOverview.runtimeArchitecture.memoryFacadeComplete ? 'connectée' : 'incomplète'}.
            Tous les chemins CORE utilisent la façade : {architectureOverview.runtimeArchitecture.memoryAccessRoutedByCore ? 'oui' : 'pas encore'}.
          </p>
        </details>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">12 connexions et raccordements</summary>
          <div className="mt-3 space-y-2">
            {architectureOverview.runtimeArchitecture.connections.map((connection) => {
              const observed = architectureOverview.runtimeArchitecture.connectionObservations.find(
                (record) => record.id === connection.id,
              );
              return (
                <div key={connection.id} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                  <div className="flex items-center justify-between gap-2">
                    <strong className="text-sm">{connection.id}</strong>
                    <span className="text-xs">
                      {observed?.status ?? connection.currentStatus}
                      {' · '}
                      {observed?.validationStatus ?? 'NON_SONDE'}
                    </span>
                  </div>
                  <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{connection.source} → {connection.destination}</p>
                  <p className="mt-1 text-xs">Vérifié : {connection.verifiedScope}</p>
                  <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>À faire : {connection.missingWork}</p>
                  {observed && <p className="mt-1 text-xs">{observed.detail}</p>}
                </div>
              );
            })}
          </div>
        </details>

        <details className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)' }}>
          <summary className="cursor-pointer font-semibold">Qwen / llama.cpp et interface officielle</summary>
          <div className="mt-3 space-y-2 text-xs">
            <p><strong>Bridge Termux :</strong> {architectureOverview.runtimeArchitecture.qwenLlama.bridgeEndpoint}</p>
            <p><strong>Serveur llama.cpp :</strong> {architectureOverview.runtimeArchitecture.qwenLlama.llamaServerEndpoint}</p>
            <p><strong>API :</strong> {architectureOverview.runtimeArchitecture.qwenLlama.bridgeGenerationEndpoint} via le bridge, puis relais vers llama-server.</p>
            <p><strong>Repli :</strong> CORE natif et services déterministes lorsque le runtime local est indisponible.</p>
            <p><strong>État bridge :</strong> {bridgeStatus ? bridgeStatus.status : 'aucune observation récente'}.</p>
            <p><strong>Modèle :</strong> {bridgeStatus ? bridgeStatus.modelReady ? 'prêt selon le bridge' : 'indisponible selon le bridge' : 'non confirmé'}.</p>
            <p><strong>Verrou séquentiel :</strong> {bridgeStatus ? bridgeStatus.sequentialLock ? 'actif' : 'désactivé' : 'non confirmé'} · inférence : {bridgeStatus ? bridgeStatus.sequentialBusy ? 'occupée' : 'libre' : 'non confirmée'}.</p>
            <p><strong>Ressources runtime :</strong> RAM disponible {bridgeStatus?.memory.availableMb ?? '—'} Mo · stockage libre {bridgeStatus?.storage.freeMb ?? '—'} Mo · CPU {bridgeStatus?.cpuCores ?? '—'} cœurs.</p>
            <p><strong>Interface :</strong> PWA Jarvis sombre/bleue; tableau architectural partiel, panneaux de santé et commandes à approfondir.</p>
            <p style={{ color: 'var(--orion-text-muted)' }}>
              Le bundle Web ne démarre pas lui-même llama-server et ne contient pas les fichiers GGUF.
            </p>
          </div>
        </details>
      </section>

      <input
        ref={fileInputRef}
        type="file"
        accept=".txt,.md,.csv,.json,.xml,.docx,.xlsx,.pptx,.pdf,.jpg,.jpeg,.png,.webp"
        onChange={handleFileChange}
        className="hidden"
      />
      <input
        ref={visionFileInputRef}
        type="file"
        accept="image/png,image/jpeg,image/webp"
        onChange={(event) => {
          const file = event.target.files?.[0];
          event.target.value = '';
          if (file) onTestVision(file);
        }}
        className="hidden"
      />

      <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
        {modules.map((mod) => {
          const Icon = mod.icon;
          return (
            <button
              key={mod.title}
              type="button"
              onClick={mod.action}
              disabled={mod.title === 'Importer un document' && importingDocument}
              className="flex flex-col gap-2 rounded-2xl border p-5 text-left transition-colors hover:opacity-95 disabled:opacity-50"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="flex items-center justify-between gap-3">
                <h3
                  className="font-display text-base font-semibold"
                  style={{ color: 'var(--orion-accent)' }}
                >
                  {mod.title}
                </h3>
                <Icon className="h-4 w-4 shrink-0 opacity-80" />
              </div>
              <p className="text-sm leading-relaxed" style={{ color: 'var(--orion-text)' }}>
                {mod.description}
              </p>
            </button>
          );
        })}
      </div>

      {/* Live Wikipedia FR Search Modal */}
      <OrionModal
        open={searchModalOpen}
        title="Recherche Wikipédia FR"
        onClose={() => setSearchModalOpen(false)}
        maxWidthClass="max-w-2xl"
      >
        <p className="mb-4 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
          ORION interroge directement l’API publique de Wikipédia en français. Dans un navigateur,
          les adaptateurs DuckDuckGo Instant Answer et Bing RSS sont limités par CORS et restent
          côté natif Android/Termux.
        </p>

        <form onSubmit={handleSearch} className="flex gap-2">
          <div className="relative flex-1">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2"
              style={{ color: 'var(--orion-text-muted)' }}
            />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Rechercher un sujet…"
              className="h-10 w-full rounded-lg border pl-9 pr-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </div>
          <button
            type="submit"
            disabled={!searchQuery.trim() || searching}
            className="rounded-lg px-4 text-sm font-semibold disabled:opacity-40 whitespace-nowrap"
            style={{
              backgroundColor: 'var(--orion-accent)',
              color: 'var(--orion-accent-ink)',
            }}
          >
            {searching ? 'Recherche…' : 'Rechercher'}
          </button>
        </form>

        {searchResults && (
          <div className="mt-4 max-h-80 space-y-3 overflow-y-auto pr-1">
            {searchResults.length === 0 ? (
              <p className="text-sm" style={{ color: 'var(--orion-text-muted)' }}>
                Aucun résultat trouvé pour cette requête.
              </p>
            ) : (
              searchResults.map((item, idx) => (
                <div
                  key={idx}
                  className="rounded-xl border p-3.5 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div className="font-semibold" style={{ color: 'var(--orion-accent)' }}>
                    {item.title}
                  </div>
                  <p className="mt-1 text-xs leading-relaxed">{item.content}</p>
                  {item.source && (() => {
                    const safeHref = toSafeExternalUrl(item.source);
                    return safeHref ? (
                      <a
                        href={safeHref}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="mt-1.5 inline-block text-xs underline break-all"
                        style={{ color: 'var(--orion-accent)' }}
                      >
                        {item.source}
                      </a>
                    ) : (
                      <span
                        className="mt-1.5 inline-block text-xs break-all"
                        style={{ color: 'var(--orion-text-muted)' }}
                      >
                        {item.source}
                      </span>
                    );
                  })()}
                </div>
              ))
            )}
          </div>
        )}
      </OrionModal>

      {/* Capability Registry Modal */}
      <OrionModal
        open={systemModalOpen}
        title="Registre des capacités ORION"
        onClose={() => setSystemModalOpen(false)}
        maxWidthClass="max-w-2xl"
      >
        <div className="max-h-96 divide-y overflow-y-auto pr-1" style={{ borderColor: 'var(--orion-border)' }}>
          {capabilities.map((cap) => (
            <div
              key={cap.id}
              className="flex flex-col justify-between gap-1 py-3 sm:flex-row sm:items-start"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              <div className="space-y-0.5 pr-3">
                <div className="text-sm font-semibold">
                  {cap.title}{' '}
                  <span className="font-mono-data text-xs opacity-60">({cap.id})</span>
                </div>
                <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {cap.description}
                </p>
              </div>
              <span
                className="shrink-0 text-xs font-semibold whitespace-nowrap"
                style={{
                  color: cap.granted ? 'var(--orion-success)' : 'var(--orion-warning)',
                }}
              >
                {cap.granted ? 'Autorisée' : 'Indisponible'}
              </span>
            </div>
          ))}
        </div>
      </OrionModal>

      {/* Kiwix / ZIM Offline Library Modal */}
      {kiwixLibrary && (
        <OrionModal
          open={kiwixModalOpen}
          title="Bibliothèque hors ligne Kiwix / ZIM"
          onClose={() => setKiwixModalOpen(false)}
          maxWidthClass="max-w-3xl"
        >
          <input
            ref={zimFileInputRef}
            type="file"
            onChange={(e) => void handleVerifyZimFile(e)}
            className="hidden"
          />
          <div className="space-y-4">
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              Aucune archive <span className="font-mono-data">.zim</span> n’est préinstallée : l’état initial
              reste honnêtement <span className="font-mono-data">RESSOURCE_ABSENTE</span>. Stockage pris en
              compte :{' '}
              <span className="font-mono-data">
                {availableStorageMb != null
                  ? `${Math.round(availableStorageMb)} Mo (mesuré Termux)`
                  : '2048 Mo (estimation navigateur)'}
              </span>
              , réserve de sécurité obligatoire :{' '}
              <span className="font-mono-data">{DEFAULT_STORAGE_RESERVE_MB} Mo</span>.
            </p>

            {kiwixSummary && (
              <div className="flex flex-wrap gap-4 font-mono-data text-xs tabular-nums">
                <span>Catalogue : {kiwixSummary.totalEntries}</span>
                <span>Absentes : {kiwixSummary.absentCount}</span>
                <span>Vérifiées : {kiwixSummary.verifiedCount}</span>
              </div>
            )}

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <input
                type="text"
                value={kiwixQuery}
                onChange={(e) => setKiwixQuery(e.target.value)}
                placeholder="Filtrer le catalogue (ex. wikipédia, médicale)…"
                className="h-10 rounded-lg border px-3 text-sm"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
              <input
                type="text"
                value={expectedShaInput}
                onChange={(e) => setExpectedShaInput(e.target.value)}
                placeholder="SHA-256 officiel attendu (optionnel, 64 hex)"
                className="h-10 rounded-lg border px-3 font-mono-data text-xs"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
            </div>

            <label className="flex items-center gap-2 text-xs">
              <input
                type="checkbox"
                checked={kiwixConsent}
                onChange={(e) => setKiwixConsent(e.target.checked)}
              />
              <span>
                J’autorise explicitement la préparation de téléchargements dépassant{' '}
                {LARGE_DOWNLOAD_THRESHOLD_MB} Mo.
              </span>
            </label>

            {kiwixFeedback && (
              <pre
                className="whitespace-pre-wrap break-all rounded-xl border p-3 font-mono-data text-xs"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              >
                {kiwixFeedback}
              </pre>
            )}

            <div className="max-h-80 space-y-2.5 overflow-y-auto pr-1">
              {kiwixEntries.map((entry) => (
                <div
                  key={entry.id}
                  className="rounded-xl border p-3.5 text-xs space-y-2"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor:
                      selectedKiwixId === entry.id
                        ? 'var(--orion-accent)'
                        : 'var(--orion-border)',
                  }}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-sm font-semibold">{entry.title}</span>
                    <span
                      className="font-mono-data font-semibold"
                      style={{
                        color:
                          entry.status === 'VERIFIE'
                            ? 'var(--orion-success)'
                            : entry.status === 'ERREUR_INTEGRITE'
                              ? 'var(--orion-danger)'
                              : 'var(--orion-warning)',
                      }}
                    >
                      {entry.status}
                    </span>
                  </div>
                  <p style={{ color: 'var(--orion-text-muted)' }}>{entry.description}</p>
                  <div className="flex flex-wrap items-center justify-between gap-2 font-mono-data opacity-80">
                    <span>
                      {entry.filename} · ~{entry.sizeMb} Mo · {entry.language.toUpperCase()}
                    </span>
                    <div className="flex flex-wrap items-center gap-2 font-sans">
                      <button
                        type="button"
                        onClick={() => handlePlanKiwixDownload(entry.id)}
                        className="rounded-lg border px-2.5 py-1 text-xs font-medium"
                        style={{
                          borderColor: 'var(--orion-border)',
                          color: 'var(--orion-accent)',
                        }}
                      >
                        Vérifier budget / plan
                      </button>
                      <button
                        type="button"
                        disabled={verifyingZim}
                        onClick={() => handleTriggerVerifyZim(entry.id)}
                        className="flex items-center gap-1 rounded-lg border px-2.5 py-1 text-xs font-medium disabled:opacity-50"
                        style={{
                          borderColor: 'var(--orion-border)',
                          color: 'var(--orion-text)',
                        }}
                      >
                        <ShieldCheck className="h-3.5 w-3.5" />
                        Vérifier SHA-256 local
                      </button>
                      {(entry.installed || entry.downloadedBytes > 0) && (
                        <button
                          type="button"
                          onClick={() => handleRemoveKiwixEntry(entry.id)}
                          className="flex items-center gap-1 rounded-lg border px-2 py-1 text-xs"
                          style={{
                            borderColor: 'var(--orion-border)',
                            color: 'var(--orion-danger)',
                          }}
                          aria-label={`Réinitialiser ${entry.title}`}
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </OrionModal>
      )}
    </div>
  );
};
