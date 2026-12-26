import { describe, expect, it, vi } from 'vitest';
import {
  OrionMasterAgent,
  SPECIALIST_CONVERSATION,
  SPECIALIST_MEMORY,
  SPECIALIST_RESEARCH,
  buildAgentPlan,
  createBuiltInSpecialists,
} from '../core/OrionMasterAgent';
import { OrionAgentTaskState, OrionTurnRole } from '../core/types';

describe('buildAgentPlan', () => {
  it('adds only conversation synthesis for a simple request', () => {
    const plan = buildAgentPlan('Explique le principe de fonctionnement');
    expect(plan.tasks.map((t) => t.agentId)).toEqual([SPECIALIST_CONVERSATION]);
    expect(plan.tasks[0].dependsOn).toEqual([]);
  });

  it('adds memory and research tasks when wording requests both', () => {
    const plan = buildAgentPlan(
      'Recherche sur le web les actualités spatiales et rappelle-moi mes préférences en mémoire'
    );
    expect(plan.tasks.map((t) => t.id)).toEqual([
      'retrieve-memory',
      'research-web',
      'synthesize-response',
    ]);
    const synth = plan.tasks.find((t) => t.id === 'synthesize-response');
    expect(synth?.dependsOn).toEqual(['retrieve-memory', 'research-web']);
  });

  it('rejects empty or oversized requests', () => {
    expect(() => buildAgentPlan('   ')).toThrow();
    expect(() => buildAgentPlan('a'.repeat(8193))).toThrow();
  });
});

describe('OrionMasterAgent', () => {
  it('executes independent tasks before dependent synthesis task', async () => {
    const order: string[] = [];
    const agent = new OrionMasterAgent({
      a: async () => {
        order.push('a');
        return { success: true, content: 'Result A' };
      },
      b: async () => {
        order.push('b');
        return { success: true, content: 'Result B' };
      },
      c: async (ctx) => {
        order.push('c');
        return {
          success: true,
          content: `${ctx.dependencyResults['t1'].content} + ${ctx.dependencyResults['t2'].content}`,
        };
      },
    });

    const result = await agent.execute('Run DAG', {
      tasks: [
        { id: 't1', agentId: 'a', instruction: 'do a' },
        { id: 't2', agentId: 'b', instruction: 'do b' },
        { id: 't3', agentId: 'c', instruction: 'do c', dependsOn: ['t1', 't2'] },
      ],
    });

    expect(result.success).toBe(true);
    expect(order.indexOf('c')).toBeGreaterThan(order.indexOf('t1') >= 0 ? order.indexOf('t1') : order.indexOf('a'));
    expect(result.taskResults['t3'].content).toBe('Result A + Result B');
    expect(result.executionOrder).toEqual(['t1', 't2', 't3']);
  });

  it('enforces one active specialist task even when a higher parallelism is requested', async () => {
    let active = 0;
    let maximumActive = 0;
    const worker = async () => {
      active++;
      maximumActive = Math.max(maximumActive, active);
      await new Promise((resolve) => setTimeout(resolve, 5));
      active--;
      return { success: true, content: 'done' };
    };
    const agent = new OrionMasterAgent({ worker }, { maxParallelism: 8 });
    const result = await agent.execute('Sequential policy', {
      tasks: [
        { id: 't1', agentId: 'worker', instruction: 'first' },
        { id: 't2', agentId: 'worker', instruction: 'second' },
        { id: 't3', agentId: 'worker', instruction: 'third' },
      ],
    });

    expect(result.success).toBe(true);
    expect(maximumActive).toBe(1);
    expect(result.executionOrder).toEqual(['t1', 't2', 't3']);
  });

  it('rejects cyclic dependency graphs without executing any task', async () => {
    const spy = vi.fn(async () => ({ success: true, content: 'ok' }));
    const agent = new OrionMasterAgent({ worker: spy });
    const result = await agent.execute('Cycle', {
      tasks: [
        { id: 't1', agentId: 'worker', instruction: 'step 1', dependsOn: ['t2'] },
        { id: 't2', agentId: 'worker', instruction: 'step 2', dependsOn: ['t1'] },
      ],
    });

    expect(result.success).toBe(false);
    expect(result.errorCode).toBe('cyclic_or_unresolvable_dependencies');
    expect(spy).not.toHaveBeenCalled();
  });

  it('retries retryable failures up to maxAttempts and skips dependents on failure', async () => {
    let calls = 0;
    const agent = new OrionMasterAgent(
      {
        flaky: async () => {
          calls++;
          if (calls < 2) return { success: false, content: '', retryable: true };
          return { success: true, content: 'recovered' };
        },
        broken: async () => ({ success: false, content: '', retryable: false }),
        downstream: async () => ({ success: true, content: 'should not run' }),
      },
      { maxAttempts: 2 }
    );

    const recovered = await agent.execute('retry test', {
      tasks: [{ id: 't1', agentId: 'flaky', instruction: 'try' }],
    });
    expect(recovered.success).toBe(true);
    expect(recovered.taskResults['t1'].attempts).toBe(2);

    const skipped = await agent.execute('skip test', {
      tasks: [
        { id: 't1', agentId: 'broken', instruction: 'fail' },
        { id: 't2', agentId: 'downstream', instruction: 'after', dependsOn: ['t1'] },
      ],
    });
    expect(skipped.success).toBe(false);
    expect(skipped.taskResults['t1'].state).toBe(OrionAgentTaskState.FAILED);
    expect(skipped.taskResults['t2'].state).toBe(OrionAgentTaskState.SKIPPED);
    expect(skipped.taskResults['t2'].errorCode).toBe('dependency_failed');
  });

  it('validates duplicate ids, unknown agents, and invalid artifacts', async () => {
    const agent = new OrionMasterAgent({
      badArtifact: async () => ({
        success: true,
        content: 'ok',
        artifacts: [{ title: '', content: 'missing title' }],
      }),
    });

    const dup = await agent.execute('dup', {
      tasks: [
        { id: 'same', agentId: 'badArtifact', instruction: '1' },
        { id: 'same', agentId: 'badArtifact', instruction: '2' },
      ],
    });
    expect(dup.errorCode).toBe('duplicate_task_id');

    const bad = await agent.execute('art', {
      tasks: [{ id: 't1', agentId: 'badArtifact', instruction: 'go' }],
    });
    expect(bad.success).toBe(false);
    expect(bad.taskResults['t1'].errorCode).toBe('invalid_agent_artifacts');
  });

  it('wires built-in specialists over memory, search, and model providers', async () => {
    const specialists = createBuiltInSpecialists({
      modelGateway: {
        generate: async (req) => ({
          answer: `Synthèse (${req.knowledge.length} sources)`,
          provider: 'test-model',
        }),
      },
      searchMemory: () => [
        { title: 'Utilisateur — langue', content: 'Français', source: 'memory' },
      ],
      searchProvider: {
        id: 'mock-web',
        label: 'Mock Web',
        search: async () => [
          {
            title: 'ORION',
            content: 'Constellation',
            source: 'https://fr.wikipedia.org/wiki/Orion_(constellation)',
          },
        ],
      },
    });

    const master = new OrionMasterAgent(specialists);
    const plan = buildAgentPlan('Recherche sur le web Orion et rappelle-moi ma mémoire');
    const denied = await master.execute('Recherche Orion', plan);
    expect(denied.success).toBe(false);
    expect(denied.errorCode).toBe('memory_access_not_routed_by_core');

    const res = await master.execute('Recherche Orion', plan, {
      memorySearch: () => [
        { title: 'Utilisateur — langue', content: 'Français', source: 'memory' },
      ],
    });

    expect(res.success).toBe(true);
    expect(res.taskResults['retrieve-memory'].agentId).toBe(SPECIALIST_MEMORY);
    expect(res.taskResults['research-web'].agentId).toBe(SPECIALIST_RESEARCH);
    expect(res.taskResults['synthesize-response'].content).toBe('Synthèse (2 sources)');
  });

  it('passes CORE-filtered context only to the conversation specialist and preserves provenance', async () => {
    const captured: { request?: { conversation: unknown[]; memories: Array<{ title: string; source?: string | null }>; knowledge: Array<{ title: string }> } } = {};
    const specialists = createBuiltInSpecialists({
      modelGateway: {
        generate: async (request) => {
          captured.request = request;
          return { answer: 'Réponse contextualisée', provider: 'test-model' };
        },
      },
      searchMemory: () => [],
      searchProvider: {
        id: 'mock-web',
        label: 'Mock Web',
        search: async () => [],
      },
    });
    let nonConversationContext: unknown = 'not-called';
    const master = new OrionMasterAgent({
      ...specialists,
      inspector: async (context) => {
        nonConversationContext = context.sharedContext;
        return { success: true, content: 'inspection terminée' };
      },
    });
    const result = await master.execute('Explique mon projet', {
      tasks: [
        { id: 'synthesize', agentId: SPECIALIST_CONVERSATION, instruction: 'Explique mon projet' },
        { id: 'inspect', agentId: 'inspector', instruction: 'Inspection indépendante' },
      ],
    }, {
      sharedContext: {
        conversation: [{ role: OrionTurnRole.USER, content: 'Contexte fourni par CORE' }],
        personalMemories: [{ title: 'Projet', content: 'ORION', source: 'consent:user' }],
        operationalMemories: [{ title: 'Étape', content: 'Audit', source: 'mission:42' }],
        knowledge: [{ title: 'Documentation', content: 'Source locale', source: 'docs:orion' }],
      },
    });

    expect(result.success).toBe(true);
    expect(captured.request?.conversation).toEqual([
      { role: 'USER', content: 'Contexte fourni par CORE' },
    ]);
    expect(captured.request?.memories.map((item) => item.title)).toEqual([
      '[Mémoire personnelle] Projet',
      '[Contexte opérationnel] Étape',
    ]);
    expect(captured.request?.memories.map((item) => item.source)).toEqual([
      'consent:user',
      'mission:42',
    ]);
    expect(captured.request?.knowledge.map((item) => item.title)).toEqual(['Documentation']);
    expect(nonConversationContext).toBeUndefined();
  });

});
