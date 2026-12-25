import type { OrionLifecycleManager } from './OrionArchitectureRegistry';
import type {
  OrionMainDomainDefinition,
  OrionMainDomainRegistry,
} from './OrionMainDomainRegistry';

export interface OrionMainDomainExecutionContext {
  definition: OrionMainDomainDefinition;
  input: Readonly<Record<string, unknown>>;
  signal?: AbortSignal;
}

export type OrionMainDomainHandler = (
  context: OrionMainDomainExecutionContext
) => unknown | Promise<unknown>;

export type OrionMainDomainPermissionCheck = (
  permission: string,
  definition: OrionMainDomainDefinition,
  input: Readonly<Record<string, unknown>>
) => boolean | Promise<boolean>;

export interface OrionMainDomainExecutionResult {
  ok: boolean;
  domainId: string;
  output?: unknown;
  errorCode?: string;
  detail?: string;
}

export interface OrionMainDomainPipelineStep {
  stepId: string;
  domainId: string;
  dependsOn?: readonly string[];
  input?: Record<string, unknown>;
  mapInput?: (
    completed: Readonly<Record<string, OrionMainDomainExecutionResult>>
  ) => Record<string, unknown>;
}

export interface OrionMainDomainPipelineResult {
  success: boolean;
  results: Record<string, OrionMainDomainExecutionResult>;
  executionOrder: string[];
  failedStepId?: string;
  errorCode?: string;
}

interface RegisteredHandler {
  handler: OrionMainDomainHandler;
  authorize: OrionMainDomainPermissionCheck;
}

export interface OrionMainDomainRuntimeSnapshot {
  expectedDomains: 32;
  registeredSpecifications: number;
  sourceVerifiedSpecifications: number;
  registeredExecutors: number;
  executableDomains: number;
  executions: number;
  validationStatus: 'NOT_VALIDATED';
}

/**
 * Runtime adapter registry for the 32 architectural main domains.
 * It deliberately contains no domain names or synthetic per-domain entries:
 * only source-verified definitions can acquire executable handlers.
 */
export class OrionMainDomainRuntime {
  private readonly handlers = new Map<string, RegisteredHandler>();
  private readonly inFlight = new Set<string>();
  private executions = 0;

  constructor(
    private readonly registry: OrionMainDomainRegistry,
    private readonly lifecycle: OrionLifecycleManager
  ) {}

  registerHandler(
    id: string,
    handler: OrionMainDomainHandler,
    authorize: OrionMainDomainPermissionCheck
  ): { ok: boolean; reason?: string } {
    const definition = this.registry.get(id);
    if (!definition) return { ok: false, reason: 'MAIN_DOMAIN_SPECIFICATION_MISSING' };
    if (!this.registry.isSourceVerified(id)) {
      return { ok: false, reason: 'MAIN_DOMAIN_SOURCE_NOT_VERIFIED' };
    }
    if (typeof handler !== 'function' || typeof authorize !== 'function') {
      return { ok: false, reason: 'MAIN_DOMAIN_HANDLER_OR_AUTHORIZER_REQUIRED' };
    }

    const componentId = this.lifecycleId(id);
    const existing = this.lifecycle.get(componentId);
    if (!existing) {
      this.lifecycle.register(componentId, definition.officialName, 'domain', 'PRET');
    } else if (existing.state === 'EN_ERREUR') {
      return { ok: false, reason: 'MAIN_DOMAIN_RECOVERY_REQUIRED' };
    } else if (existing.state !== 'PRET') {
      return { ok: false, reason: 'MAIN_DOMAIN_LIFECYCLE_NOT_READY' };
    }

    this.handlers.set(id, { handler, authorize });
    return { ok: true };
  }

  async execute(
    id: string,
    input: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<OrionMainDomainExecutionResult> {
    const definition = this.registry.get(id);
    if (!definition || !this.registry.isSourceVerified(id)) {
      return { ok: false, domainId: id, errorCode: 'MAIN_DOMAIN_SPECIFICATION_NOT_VERIFIED' };
    }
    const registered = this.handlers.get(id);
    if (!registered) {
      return { ok: false, domainId: id, errorCode: 'MAIN_DOMAIN_EXECUTOR_NOT_REGISTERED' };
    }
    if (!input || typeof input !== 'object' || Array.isArray(input)) {
      return { ok: false, domainId: id, errorCode: 'INVALID_MAIN_DOMAIN_INPUT' };
    }
    if (signal?.aborted) {
      return { ok: false, domainId: id, errorCode: 'CANCELLED' };
    }
    if (this.inFlight.has(id)) {
      return { ok: false, domainId: id, errorCode: 'MAIN_DOMAIN_BUSY' };
    }

    this.inFlight.add(id);
    const frozenInput = Object.freeze({ ...input });
    try {
      for (const permission of definition.permissions) {
        let allowed = false;
        try {
          allowed = await registered.authorize(permission, definition, frozenInput);
        } catch {
          allowed = false;
        }
        if (!allowed) {
          return {
            ok: false,
            domainId: id,
            errorCode: 'MAIN_DOMAIN_PERMISSION_DENIED',
            detail: permission,
          };
        }
      }

      const componentId = this.lifecycleId(id);
      const lifecycleRecord = this.lifecycle.get(componentId);
      if (!lifecycleRecord || lifecycleRecord.state !== 'PRET') {
        return {
          ok: false,
          domainId: id,
          errorCode: lifecycleRecord?.state === 'EN_ERREUR'
            ? 'MAIN_DOMAIN_RECOVERY_REQUIRED'
            : 'MAIN_DOMAIN_LIFECYCLE_NOT_READY',
          detail: lifecycleRecord?.state ?? 'LIFECYCLE_RECORD_MISSING',
        };
      }
      const activated = this.lifecycle.transition(componentId, 'ACTIF');
      if (!activated.ok) {
        return {
          ok: false,
          domainId: id,
          errorCode: 'MAIN_DOMAIN_ACTIVATION_FAILED',
          detail: activated.reason,
        };
      }

      try {
        const output = await registered.handler({ definition, input: frozenInput, signal });
        this.executions += 1;
        this.lifecycle.transition(componentId, 'PRET');
        return { ok: true, domainId: id, output };
      } catch {
        this.lifecycle.transition(componentId, 'EN_ERREUR', 'MAIN_DOMAIN_HANDLER_FAILED');
        return {
          ok: false,
          domainId: id,
          errorCode: 'MAIN_DOMAIN_HANDLER_FAILED',
        };
      }
    } finally {
      this.inFlight.delete(id);
    }
  }

  /** Recovery is explicit and requires a successful caller-supplied health check. */
  async recover(
    id: string,
    healthCheck: (definition: OrionMainDomainDefinition) => boolean | Promise<boolean>
  ): Promise<{ ok: boolean; reason?: string }> {
    const definition = this.registry.get(id);
    if (!definition || !this.registry.isSourceVerified(id)) {
      return { ok: false, reason: 'MAIN_DOMAIN_SPECIFICATION_NOT_VERIFIED' };
    }
    if (!this.handlers.has(id)) return { ok: false, reason: 'MAIN_DOMAIN_EXECUTOR_NOT_REGISTERED' };

    const componentId = this.lifecycleId(id);
    const current = this.lifecycle.get(componentId);
    if (!current || (current.state !== 'EN_ERREUR' && current.state !== 'INDISPONIBLE')) {
      return { ok: false, reason: 'MAIN_DOMAIN_NOT_IN_RECOVERABLE_STATE' };
    }

    let healthy = false;
    try {
      healthy = await healthCheck(definition);
    } catch {
      healthy = false;
    }
    if (!healthy) return { ok: false, reason: 'MAIN_DOMAIN_HEALTH_CHECK_FAILED' };

    const recovering = this.lifecycle.transitionTo(componentId, 'EN_RECUPERATION');
    if (!recovering.ok) return { ok: false, reason: recovering.reason ?? 'MAIN_DOMAIN_RECOVERY_TRANSITION_FAILED' };
    const ready = this.lifecycle.transitionTo(componentId, 'PRET');
    if (!ready.ok) return { ok: false, reason: ready.reason ?? 'MAIN_DOMAIN_RECOVERY_INCOMPLETE' };
    return { ok: true };
  }

  async executePipeline(
    steps: readonly OrionMainDomainPipelineStep[],
    signal?: AbortSignal
  ): Promise<OrionMainDomainPipelineResult> {
    if (steps.length === 0 || steps.length > 32) {
      return { success: false, results: {}, executionOrder: [], errorCode: 'INVALID_MAIN_DOMAIN_PIPELINE_SIZE' };
    }

    const stepIds = new Set<string>();
    for (let index = 0; index < steps.length; index += 1) {
      const step = steps[index];
      if (!step.stepId.trim() || stepIds.has(step.stepId)) {
        return {
          success: false, results: {}, executionOrder: [],
          failedStepId: step.stepId, errorCode: 'DUPLICATE_OR_EMPTY_STEP_ID',
        };
      }
      stepIds.add(step.stepId);
      const dependencies = step.dependsOn ?? [];
      if (dependencies.some((dependency) =>
        !stepIds.has(dependency) || steps.findIndex((candidate) => candidate.stepId === dependency) >= index
      )) {
        return {
          success: false, results: {}, executionOrder: [],
          failedStepId: step.stepId, errorCode: 'DEPENDENCY_NOT_COMPLETED',
        };
      }
    }

    const results: Record<string, OrionMainDomainExecutionResult> = {};
    const executionOrder: string[] = [];
    for (const step of steps) {
      if (signal?.aborted) {
        return {
          success: false, results, executionOrder,
          failedStepId: step.stepId, errorCode: 'CANCELLED',
        };
      }
      if ((step.dependsOn ?? []).some((dependency) => results[dependency]?.ok !== true)) {
        return {
          success: false, results, executionOrder,
          failedStepId: step.stepId, errorCode: 'DEPENDENCY_NOT_COMPLETED',
        };
      }

      let input: Record<string, unknown>;
      try {
        input = step.mapInput
          ? step.mapInput(Object.freeze({ ...results }))
          : { ...(step.input ?? {}) };
      } catch {
        return {
          success: false, results, executionOrder,
          failedStepId: step.stepId, errorCode: 'INPUT_MAPPING_FAILED',
        };
      }

      const result = await this.execute(step.domainId, input, signal);
      results[step.stepId] = result;
      if (!result.ok) {
        return {
          success: false, results, executionOrder,
          failedStepId: step.stepId, errorCode: result.errorCode ?? 'MAIN_DOMAIN_STEP_FAILED',
        };
      }
      executionOrder.push(step.stepId);
    }

    return { success: true, results, executionOrder };
  }

  getSnapshot(): OrionMainDomainRuntimeSnapshot {
    const definitions = this.registry.list();
    const verified = definitions.filter((definition) => this.registry.isSourceVerified(definition.id));
    const executableDomains = verified.filter((definition) =>
      this.handlers.has(definition.id) &&
      this.lifecycle.get(this.lifecycleId(definition.id))?.state === 'PRET'
    ).length;
    return {
      expectedDomains: 32,
      registeredSpecifications: definitions.length,
      sourceVerifiedSpecifications: verified.length,
      registeredExecutors: this.handlers.size,
      executableDomains,
      executions: this.executions,
      validationStatus: 'NOT_VALIDATED',
    };
  }

  private lifecycleId(id: string): string {
    return `main-domain:${id}`;
  }
}
