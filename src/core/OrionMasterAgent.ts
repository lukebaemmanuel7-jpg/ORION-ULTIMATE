import { trySolveDeterministically } from './OrionScienceEngine';
import {
  OrionAgentPlan,
  OrionAgentTask,
  OrionAgentTaskOutcome,
  OrionAgentTaskResult,
  OrionAgentTaskState,
  OrionAgentSharedContext,
  OrionKnowledgeItem,
  OrionMasterAgentResult,
  OrionModelGateway,
  OrionSearchProvider,
  OrionSpecialistAgent,
} from './types';

export const SPECIALIST_CONVERSATION = 'conversation';
export const SPECIALIST_MEMORY = 'memory';
export const SPECIALIST_RESEARCH = 'research';
export const SPECIALIST_SCIENCE = 'science';

const TASK_ID_REGEX = /^[a-zA-Z0-9_-]{1,64}$/;
const MAX_REQUEST_CHARACTERS = 8192;

const MEMORY_INTENTS = [
  'souviens',
  'rappelle',
  'memoire',
  'historique',
  'notes',
  'deja dit',
  'deja parle',
  'ce que je t ai dit',
  'ma preference',
  'mes preferences',
];

const RESEARCH_INTENTS = [
  'recherche',
  'cherche sur internet',
  'sur le web',
  'en ligne',
  'actualite',
  'recent',
  'source',
  'verifie les informations',
  'compare les sources',
  'recherche web',
];

function normalizePlanText(value: string): string {
  return value
    .toLowerCase()
    .normalize('NFD')
    .replace(/\p{Mn}+/gu, '')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim()
    .replace(/\s+/g, ' ');
}

/**
 * Port of OrionAgentPlanBuilder.kt:
 * Deterministic intent-to-plan builder for memory, research, and conversation specialists.
 */
export function buildAgentPlan(request: string): OrionAgentPlan {
  const original = request.trim();
  if (!original) {
    throw new Error('La demande ne peut pas être vide.');
  }
  if (original.length > MAX_REQUEST_CHARACTERS) {
    throw new Error('La demande dépasse la limite autorisée.');
  }

  const normalized = normalizePlanText(original);
  const tasks: OrionAgentTask[] = [];
  const dependencies: string[] = [];

  if (MEMORY_INTENTS.some((intent) => normalized.includes(intent))) {
    tasks.push({
      id: 'retrieve-memory',
      agentId: SPECIALIST_MEMORY,
      instruction: `Retrouver les éléments pertinents dans la mémoire ORION pour cette demande : ${original}`,
    });
    dependencies.push('retrieve-memory');
  }

  if (RESEARCH_INTENTS.some((intent) => normalized.includes(intent))) {
    tasks.push({
      id: 'research-web',
      agentId: SPECIALIST_RESEARCH,
      instruction: original,
    });
    dependencies.push('research-web');
  }

  const scienceCandidate = trySolveDeterministically(original);
  const scienceIntent =
    scienceCandidate !== null ||
    /\b(calcule|calcul|ohm|puissance|convertis|conversion|statistiques|moyenne|ecart type)\b/.test(
      normalized
    );

  if (scienceIntent && scienceCandidate !== null) {
    tasks.push({
      id: 'compute-science',
      agentId: SPECIALIST_SCIENCE,
      instruction: original,
    });
    dependencies.push('compute-science');
  }

  tasks.push({
    id: 'synthesize-response',
    agentId: SPECIALIST_CONVERSATION,
    instruction: original,
    dependsOn: dependencies,
  });

  return { tasks };
}

export function createMemorySpecialist(
  searchMemory: (query: string, limit: number) => OrionKnowledgeItem[],
  retrievalLimit = 5
): OrionSpecialistAgent {
  return async (context) => {
    const hits = searchMemory(context.task.instruction, retrievalLimit)
      .filter((item) => item.title.trim() && item.content.trim());
    const output =
      hits.length === 0
        ? 'Aucun élément correspondant trouvé dans la mémoire ORION.'
        : hits
            .map((hit) =>
              [hit.title, hit.content, hit.source ? `Source : ${hit.source}` : '']
                .filter(Boolean)
                .join('\n')
            )
            .join('\n\n');
    return { success: true, content: output, artifacts: hits };
  };
}

/**
 * Port of OrionBuiltInSpecialists.kt:
 * Real adapters over memory, search, and model providers.
 */
export function createBuiltInSpecialists(params: {
  modelGateway: OrionModelGateway;
  searchMemory: (query: string, limit: number) => OrionKnowledgeItem[];
  searchProvider: OrionSearchProvider;
  retrievalLimit?: number;
}): Record<string, OrionSpecialistAgent> {
  const retrievalLimit = params.retrievalLimit ?? 5;

  const memoryAgent = createMemorySpecialist(params.searchMemory, retrievalLimit);

  const researchAgent: OrionSpecialistAgent = async (context) => {
    const hits = (
      await params.searchProvider.search(context.task.instruction, retrievalLimit, context.signal)
    ).filter((item) => item.title.trim() && item.content.trim());

    const output =
      hits.length === 0
        ? "Aucun résultat Web exploitable n'a été retourné par les fournisseurs connectés."
        : hits
            .map((hit) =>
              [hit.title, hit.content, hit.source ? `Source : ${hit.source}` : '']
                .filter(Boolean)
                .join('\n')
            )
            .join('\n\n');

    return {
      success: true,
      content: output,
      artifacts: hits,
    };
  };

  const conversationAgent: OrionSpecialistAgent = async (context) => {
    const dependencyKnowledge: OrionKnowledgeItem[] = Object.values(
      context.dependencyResults
    ).flatMap((result, index) =>
      result.artifacts.length > 0
        ? result.artifacts
        : [
            {
              title: `Résultat de tâche dépendante ${index + 1}`,
              content: result.content,
            },
          ]
    );

    const result = await params.modelGateway.generate({
      userMessage: context.task.instruction,
      conversation: [],
      memories: [
        ...context.sharedContext?.personalMemories.map((item) => ({
          ...item,
          title: `[Mémoire personnelle] ${item.title}`,
        })) ?? [],
        ...context.sharedContext?.operationalMemories.map((item) => ({
          ...item,
          title: `[Contexte opérationnel] ${item.title}`,
        })) ?? [],
      ],
      conversation: context.sharedContext?.conversation ?? [],
      knowledge: [
        ...(context.sharedContext?.knowledge ?? []),
        ...dependencyKnowledge,
      ].slice(0, 10),
    });

    if (!result || !result.answer.trim()) {
      return {
        success: false,
        content: '',
        retryable: false,
      };
    }

    return {
      success: true,
      content: result.answer.trim(),
    };
  };

  const scienceAgent: OrionSpecialistAgent = async (context) => {
    const solved = trySolveDeterministically(context.task.instruction);
    if (!solved) {
      return {
        success: false,
        content: 'Calcul déterministe non reconnu par le moteur Thoth.',
        retryable: false,
      };
    }
    return {
      success: true,
      content: solved.answer,
      artifacts: [
        {
          title: `Calcul déterministe Thoth (${solved.kind})`,
          content: solved.answer,
          source: 'orion-thoth-deterministic',
        },
      ],
    };
  };

  return {
    [SPECIALIST_CONVERSATION]: conversationAgent,
    [SPECIALIST_MEMORY]: memoryAgent,
    [SPECIALIST_RESEARCH]: researchAgent,
    [SPECIALIST_SCIENCE]: scienceAgent,
  };
}

/**
 * Port of OrionMasterAgent.kt:
 * Dependency-aware DAG task execution engine with cycle detection and sequential execution by default.
 */
export class OrionMasterAgent {
  private readonly specialists: Record<string, OrionSpecialistAgent>;
  private readonly maxTasks: number;
  private readonly maxAttempts: number;
  private readonly maxParallelism: number;
  private readonly maxInstructionCharacters: number;
  private readonly maxResultCharacters: number;

  constructor(
    specialists: Record<string, OrionSpecialistAgent>,
    options?: {
      maxTasks?: number;
      maxAttempts?: number;
      maxParallelism?: number;
      maxInstructionCharacters?: number;
      maxResultCharacters?: number;
    }
  ) {
    this.specialists = { ...specialists };
    this.maxTasks = options?.maxTasks ?? 32;
    this.maxAttempts = Math.max(1, Math.min(5, options?.maxAttempts ?? 2));
    // Canonical ORION rule: one active specialist task globally. Keep the option for API compatibility, but never parallelize execution.
    this.maxParallelism = 1;
    this.maxInstructionCharacters = options?.maxInstructionCharacters ?? 8192;
    this.maxResultCharacters = options?.maxResultCharacters ?? 16384;
  }

  async execute(
    originalRequest: string,
    plan: OrionAgentPlan,
    options?: {
      signal?: AbortSignal;
      memorySearch?: (query: string, limit: number) => OrionKnowledgeItem[];
      sharedContext?: OrionAgentSharedContext;
    }
  ): Promise<OrionMasterAgentResult> {
    if (options?.signal?.aborted) {
      return this.rejected('cancelled');
    }
    if (!originalRequest.trim() || originalRequest.length > this.maxInstructionCharacters) {
      return this.rejected('invalid_original_request');
    }

    const tasks = plan.tasks;
    if (tasks.some((task) => task.agentId === SPECIALIST_MEMORY) && !options?.memorySearch) {
      return this.rejected('memory_access_not_routed_by_core');
    }
    if (tasks.length === 0 || tasks.length > this.maxTasks) {
      return this.rejected('invalid_task_count');
    }

    const uniqueIds = new Set(tasks.map((t) => t.id));
    if (uniqueIds.size !== tasks.length) {
      return this.rejected('duplicate_task_id');
    }

    const byId = new Map<string, OrionAgentTask>(tasks.map((t) => [t.id, t]));
    for (const task of tasks) {
      const deps = task.dependsOn ?? [];
      if (
        !TASK_ID_REGEX.test(task.id) ||
        !(task.agentId in this.specialists) ||
        !task.instruction.trim() ||
        task.instruction.length > this.maxInstructionCharacters ||
        deps.includes(task.id) ||
        deps.some((dep) => !byId.has(dep))
      ) {
        return this.rejected('invalid_task_definition');
      }
    }

    // Validate full DAG before running any specialist
    const unresolved = [...tasks];
    const resolvedIds = new Set<string>();
    while (unresolved.length > 0) {
      const ready = unresolved.filter((t) => (t.dependsOn ?? []).every((dep) => resolvedIds.has(dep)));
      if (ready.length === 0) {
        return this.rejected('cyclic_or_unresolvable_dependencies');
      }
      for (const task of ready) {
        resolvedIds.add(task.id);
        const idx = unresolved.indexOf(task);
        if (idx >= 0) unresolved.splice(idx, 1);
      }
    }

    const results: Record<string, OrionAgentTaskResult> = {};
    const executionOrder: string[] = [];
    let pending = [...tasks];

    while (pending.length > 0) {
      const ready = pending.filter((t) => (t.dependsOn ?? []).every((dep) => dep in results));
      if (ready.length === 0) {
        return this.rejected('cyclic_or_unresolvable_dependencies');
      }
      const readyIds = new Set(ready.map((t) => t.id));
      pending = pending.filter((t) => !readyIds.has(t.id));

      const executable: Array<{
        task: OrionAgentTask;
        deps: Record<string, OrionAgentTaskResult>;
      }> = [];

      for (const task of ready) {
        const deps: Record<string, OrionAgentTaskResult> = {};
        for (const depId of task.dependsOn ?? []) {
          deps[depId] = results[depId];
        }
        if (Object.values(deps).some((r) => r.state !== OrionAgentTaskState.SUCCESS)) {
          results[task.id] = {
            taskId: task.id,
            agentId: task.agentId,
            state: OrionAgentTaskState.SKIPPED,
            content: '',
            attempts: 0,
            errorCode: 'dependency_failed',
            artifacts: [],
          };
        } else {
          executable.push({ task, deps });
        }
      }

      if (executable.length === 0) continue;

      for (let offset = 0; offset < executable.length; offset += this.maxParallelism) {
        if (options?.signal?.aborted) {
          for (const rem of executable.slice(offset)) {
            results[rem.task.id] = {
              taskId: rem.task.id,
              agentId: rem.task.agentId,
              state: OrionAgentTaskState.SKIPPED,
              content: '',
              attempts: 0,
              errorCode: 'cancelled',
              artifacts: [],
            };
          }
          for (const rem of pending) {
            results[rem.id] = {
              taskId: rem.id,
              agentId: rem.agentId,
              state: OrionAgentTaskState.SKIPPED,
              content: '',
              attempts: 0,
              errorCode: 'cancelled',
              artifacts: [],
            };
          }
          return {
            success: false,
            taskResults: results,
            executionOrder,
            errorCode: 'cancelled',
          };
        }
        const batch = executable.slice(offset, offset + this.maxParallelism);
        const settled = await Promise.all(
          batch.map(({ task, deps }) => this.executeTask(originalRequest, task, deps, options?.signal, options?.memorySearch, options?.sharedContext))
        );

        for (const taskResult of settled) {
          results[taskResult.taskId] = taskResult;
          if (taskResult.state === OrionAgentTaskState.SUCCESS) {
            executionOrder.push(taskResult.taskId);
          }
        }
      }
    }

    const allSucceeded =
      Object.keys(results).length === tasks.length &&
      Object.values(results).every((r) => r.state === OrionAgentTaskState.SUCCESS);

    return {
      success: allSucceeded,
      taskResults: results,
      executionOrder,
      errorCode: allSucceeded ? null : 'one_or_more_tasks_failed',
    };
  }

  private async executeTask(
    originalRequest: string,
    task: OrionAgentTask,
    dependencyResults: Record<string, OrionAgentTaskResult>,
    signal?: AbortSignal,
    memorySearch?: (query: string, limit: number) => OrionKnowledgeItem[],
    sharedContext?: OrionAgentSharedContext
  ): Promise<OrionAgentTaskResult> {
    const agent = task.agentId === SPECIALIST_MEMORY && memorySearch
      ? createMemorySpecialist(memorySearch)
      : this.specialists[task.agentId];
    let attempts = 0;
    let outcome: OrionAgentTaskOutcome | null = null;

    while (attempts < this.maxAttempts) {
      if (signal?.aborted) {
        return {
          taskId: task.id,
          agentId: task.agentId,
          state: OrionAgentTaskState.SKIPPED,
          content: '',
          attempts,
          errorCode: 'cancelled',
          artifacts: [],
        };
      }
      attempts++;
      try {
        outcome = await agent({
          originalRequest,
          task,
          dependencyResults,
          sharedContext: task.agentId === SPECIALIST_CONVERSATION ? sharedContext : undefined,
          signal,
        });
      } catch {
        outcome = { success: false, content: '', retryable: !signal?.aborted };
      }
      if (outcome.success || !outcome.retryable || signal?.aborted) break;
    }

    const content = outcome?.content?.trim() ?? '';
    const validOutput = content.length > 0 && content.length <= this.maxResultCharacters;
    const artifacts = outcome?.artifacts ?? [];
    const validArtifacts =
      artifacts.length <= 32 &&
      artifacts.every(
        (artifact) =>
          artifact.title.trim().length > 0 &&
          artifact.content.trim().length > 0 &&
          artifact.title.length <= this.maxResultCharacters &&
          artifact.content.length <= this.maxResultCharacters &&
          (artifact.source == null || artifact.source.length <= this.maxResultCharacters)
      );

    const success = Boolean(outcome?.success && validOutput && validArtifacts);
    return {
      taskId: task.id,
      agentId: task.agentId,
      state: success ? OrionAgentTaskState.SUCCESS : OrionAgentTaskState.FAILED,
      content: success ? content : '',
      attempts,
      errorCode: success
        ? null
        : outcome?.success && !validArtifacts
          ? 'invalid_agent_artifacts'
          : outcome?.success
            ? 'invalid_agent_output'
            : outcome?.retryable
              ? 'retry_limit_reached'
              : 'agent_execution_failed',
      artifacts: success ? [...artifacts] : [],
    };
  }

  private rejected(code: string): OrionMasterAgentResult {
    return {
      success: false,
      taskResults: {},
      executionOrder: [],
      errorCode: code,
    };
  }
}
