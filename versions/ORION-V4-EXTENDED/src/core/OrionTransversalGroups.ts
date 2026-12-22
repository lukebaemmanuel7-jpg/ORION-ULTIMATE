export type OrionGroupClassification = 'A' | 'B' | 'C';
export type OrionGroupState = 'AVAILABLE' | 'IDLE' | 'SUSPENDED' | 'ACTIVE';

export interface OrionTransversalGroup {
  id: number;
  name: string;
  classification: OrionGroupClassification;
  classificationLabel: string;
  state: OrionGroupState;
  mission: string;
  sensitiveSensor?: 'camera' | 'microphone';
  enabledByDefault: boolean;
}

const OFFICIAL_GROUPS: Array<Omit<OrionTransversalGroup, 'state'>> = [
  // Groupe A : toujours disponibles (protections & cœur CORE)
  {
    id: 1,
    name: 'Intelligence, mémoire et connaissances',
    classification: 'A',
    classificationLabel: 'Toujours disponible',
    mission: 'Raisonnement central CORE, mémoire structurée et bibliothèque locale.',
    enabledByDefault: true,
  },
  {
    id: 2,
    name: 'Communication et interaction',
    classification: 'A',
    classificationLabel: 'Toujours disponible',
    mission: 'Messagerie locale, synthèse claire et interactions utilisateur.',
    enabledByDefault: true,
  },
  {
    id: 3,
    name: 'Organisation et autonomie',
    classification: 'A',
    classificationLabel: 'Toujours disponible',
    mission: 'Tâches personnelles, échéances, planification et suivi des missions.',
    enabledByDefault: true,
  },
  {
    id: 4,
    name: 'Sécurité et gouvernance',
    classification: 'A',
    classificationLabel: 'Toujours disponible',
    mission: 'Autorité CORE, consentements, audit sans données privées et protections.',
    enabledByDefault: true,
  },
  // Groupe B : activés à la demande
  {
    id: 5,
    name: 'Systèmes et maintenance',
    classification: 'B',
    classificationLabel: 'À la demande',
    mission: 'Diagnostics matériel/Termux, sauvegardes ORIONBK1 et continuité.',
    enabledByDefault: false,
  },
  {
    id: 6,
    name: 'Données et ressources',
    classification: 'B',
    classificationLabel: 'À la demande',
    mission: 'Import/analyse de documents et suivi des quotas locaux.',
    enabledByDefault: false,
  },
  {
    id: 9,
    name: 'Connaissances spécialisées et sciences',
    classification: 'B',
    classificationLabel: 'À la demande',
    mission: 'Calcul déterministe Thoth et activation des 10 domaines spécialisés.',
    enabledByDefault: false,
  },
  {
    id: 10,
    name: 'Collaboration et relations',
    classification: 'B',
    classificationLabel: 'À la demande',
    mission: 'Préparation de réunions, Think Tank et orchestration multi-spécialistes.',
    enabledByDefault: false,
  },
  {
    id: 12,
    name: 'Analyse et optimisation',
    classification: 'B',
    classificationLabel: 'À la demande',
    mission: 'Décision multicritères (MCDA), indicateurs économiques et performance.',
    enabledByDefault: false,
  },
  // Groupe C : chargés et suspendus
  {
    id: 7,
    name: 'Appareils et infrastructures',
    classification: 'C',
    classificationLabel: 'Chargé / suspendu',
    mission: 'Pilotage matériel avancé et passerelles capteurs (caméra/micro désactivés par défaut).',
    sensitiveSensor: 'camera',
    enabledByDefault: false,
  },
  {
    id: 8,
    name: 'Recherche et documentation',
    classification: 'C',
    classificationLabel: 'Chargé / suspendu',
    mission: 'Recherche distante Wikipédia FR et indexation documentaire étendue.',
    enabledByDefault: false,
  },
  {
    id: 11,
    name: 'Simulation et production avancée',
    classification: 'C',
    classificationLabel: 'Chargé / suspendu',
    mission: 'Modélisations lourdes et ateliers spécialisés à exécution séquentielle.',
    enabledByDefault: false,
  },
];

export interface OrionSensorState {
  camera: boolean;
  microphone: boolean;
}

export class OrionTransversalGroupsManager {
  private readonly groups = new Map<number, OrionTransversalGroup>();
  private readonly sensors: OrionSensorState = {
    camera: false, // STRICTLY OFF BY DEFAULT
    microphone: false, // STRICTLY OFF BY DEFAULT
  };

  constructor() {
    for (const def of OFFICIAL_GROUPS) {
      this.groups.set(def.id, {
        ...def,
        state: def.classification === 'A' ? 'AVAILABLE' : def.classification === 'B' ? 'IDLE' : 'SUSPENDED',
      });
    }
  }

  listGroups(): OrionTransversalGroup[] {
    return Array.from(this.groups.values())
      .map((g) => ({ ...g }))
      .sort((a, b) => a.id - b.id);
  }

  getSensors(): OrionSensorState {
    return { ...this.sensors };
  }

  setSensor(sensor: 'camera' | 'microphone', enabled: boolean, explicitUserConsent: boolean): { ok: boolean; reason?: string } {
    if (enabled && !explicitUserConsent) {
      return {
        ok: false,
        reason: `L’activation du capteur ${sensor === 'camera' ? 'caméra' : 'microphone'} exige un consentement explicite de l’utilisateur.`,
      };
    }
    this.sensors[sensor] = enabled;
    return { ok: true };
  }

  activateGroup(id: number, options?: { explicitUserConsent?: boolean }): { ok: boolean; group?: OrionTransversalGroup; reason?: string } {
    const group = this.groups.get(id);
    if (!group) {
      return { ok: false, reason: `Groupe transversal inconnu : ${id}.` };
    }
    if (group.classification === 'A') {
      return { ok: true, group: { ...group } };
    }
    if (group.sensitiveSensor && !options?.explicitUserConsent) {
      return {
        ok: false,
        reason: `Le groupe ${id} (${group.name}) requiert une autorisation explicite car il concerne un capteur sensible.`,
      };
    }
    group.state = 'ACTIVE';
    return { ok: true, group: { ...group } };
  }

  suspendGroup(id: number): { ok: boolean; group?: OrionTransversalGroup; reason?: string } {
    const group = this.groups.get(id);
    if (!group) {
      return { ok: false, reason: `Groupe transversal inconnu : ${id}.` };
    }
    if (group.classification === 'A') {
      return {
        ok: false,
        reason: `Le groupe ${id} (${group.name}) appartient à la classe A et ne peut pas être suspendu.`,
      };
    }
    group.state = group.classification === 'B' ? 'IDLE' : 'SUSPENDED';
    return { ok: true, group: { ...group } };
  }
}
