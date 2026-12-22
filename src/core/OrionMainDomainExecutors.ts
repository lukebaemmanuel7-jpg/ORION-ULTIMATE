import type { OrionMainDomainDefinition } from './OrionMainDomainCatalog';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from './OrionMainDomainCatalog';

export interface OrionMainDomainExecutionContext {
  readonly taskId: string;
  readonly requestedBy: 'core';
  readonly signal?: AbortSignal;
  readonly metadata?: Readonly<Record<string, unknown>>;
}

export interface OrionMainDomainExecutionResult {
  readonly domainId: string;
  readonly domainName: string;
  readonly capability: string;
  readonly ok: boolean;
  readonly status: 'EXECUTED' | 'CAPABILITY_UNAVAILABLE' | 'PERMISSION_DENIED' | 'INVALID_INPUT' | 'EXECUTION_FAILED' | 'ABORTED';
  readonly output?: unknown;
  readonly summary: string;
  readonly warnings: readonly string[];
  readonly startedAtMillis: number;
  readonly completedAtMillis: number;
}

export type OrionMainDomainCapabilityHandler = (
  input: Readonly<Record<string, unknown>>,
  context: OrionMainDomainExecutionContext,
  domain: OrionMainDomainDefinition
) => Promise<unknown> | unknown;

export type OrionMainDomainCapabilityHandlers = Readonly<Record<string, OrionMainDomainCapabilityHandler>>;

export type OrionMainDomainAuthorizer = (
  domain: OrionMainDomainDefinition,
  capability: string,
  input: Readonly<Record<string, unknown>>,
  context: OrionMainDomainExecutionContext
) => boolean | Promise<boolean>;

export interface OrionMainDomainExecutor {
  readonly domainId: string;
  readonly domainName: string;
  readonly capabilities: readonly string[];
  execute(
    capability: string,
    input: Readonly<Record<string, unknown>>,
    context: OrionMainDomainExecutionContext,
    handlers: OrionMainDomainCapabilityHandlers,
    authorize?: OrionMainDomainAuthorizer
  ): Promise<OrionMainDomainExecutionResult>;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function createExecutor(domain: OrionMainDomainDefinition): OrionMainDomainExecutor {
  return {
    domainId: domain.id,
    domainName: domain.name,
    capabilities: [...domain.capabilities],
    async execute(capability, input, context, handlers, authorize) {
      const startedAtMillis = Date.now();
      const finish = (
        status: OrionMainDomainExecutionResult['status'],
        summary: string,
        output?: unknown,
        warnings: readonly string[] = []
      ): OrionMainDomainExecutionResult => ({
        domainId: domain.id,
        domainName: domain.name,
        capability,
        ok: status === 'EXECUTED',
        status,
        ...(output === undefined ? {} : { output }),
        summary,
        warnings,
        startedAtMillis,
        completedAtMillis: Date.now(),
      });

      if (context.signal?.aborted) return finish('ABORTED', 'Exécution annulée avant son démarrage.');
      if (!isRecord(input)) return finish('INVALID_INPUT', 'Les entrées doivent être un objet.');
      if (!domain.capabilities.includes(capability)) {
        return finish('CAPABILITY_UNAVAILABLE', 'Cette capacité ne fait pas partie du contrat du domaine.');
      }
      const handler = handlers[domain.id + ':' + capability];
      if (!handler) {
        return finish('CAPABILITY_UNAVAILABLE', 'Aucun gestionnaire opérationnel n’est encore raccordé à cette capacité.');
      }
      if (!authorize) {
        return finish('PERMISSION_DENIED', 'CORE ne dispose pas d’un contrôleur d’autorisation pour cette exécution.');
      }

      try {
        const permitted = await authorize(domain, capability, input, context);
        if (!permitted) return finish('PERMISSION_DENIED', 'CORE a refusé l’exécution : autorisation absente ou insuffisante.');
        if (context.signal?.aborted) return finish('ABORTED', 'Exécution annulée avant l’appel de la capacité.');
        const output = await handler(input, context, domain);
        if (context.signal?.aborted) return finish('ABORTED', 'Exécution annulée; le résultat n’est pas déclaré comme validé.');
        if (output === undefined) return finish('EXECUTION_FAILED', 'Le gestionnaire n’a retourné aucun résultat.');
        return finish('EXECUTED', 'Capacité exécutée; validation finale réservée à CORE.', output);
      } catch (error) {
        const message = error instanceof Error ? error.message : 'Erreur inconnue du gestionnaire.';
        return finish('EXECUTION_FAILED', 'Échec isolé de la capacité : ' + message);
      }
    },
  };
}

/** One isolated executor per main domain; capability work is supplied through explicit CORE-owned ports. */
export const ORION_MAIN_DOMAIN_EXECUTORS: readonly OrionMainDomainExecutor[] =
  ORION_MAIN_DOMAIN_DEFINITIONS.map(createExecutor);

const EXECUTOR_INDEX: ReadonlyMap<string, OrionMainDomainExecutor> =
  new Map(ORION_MAIN_DOMAIN_EXECUTORS.map((executor) => [executor.domainId, executor]));

export function getOrionMainDomainExecutor(domainId: string): OrionMainDomainExecutor | null {
  return EXECUTOR_INDEX.get(domainId) ?? null;
}

export function getOrionMainDomainExecutorCoverage(): {
  totalDomains: number;
  executorSlots: number;
  capabilityHandlers: number;
  connectedDomains: number;
  missingExecutorDomains: string[];
} {
  return {
    totalDomains: ORION_MAIN_DOMAIN_DEFINITIONS.length,
    executorSlots: ORION_MAIN_DOMAIN_EXECUTORS.length,
    capabilityHandlers: 0,
    connectedDomains: 0,
    missingExecutorDomains: ORION_MAIN_DOMAIN_DEFINITIONS
      .filter((domain) => !EXECUTOR_INDEX.has(domain.id))
      .map((domain) => domain.id),
  };
}
