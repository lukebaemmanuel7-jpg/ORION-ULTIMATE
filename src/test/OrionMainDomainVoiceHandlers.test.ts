import { afterEach, describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain06Handlers } from '../core/OrionMainDomainVoiceHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 06 — voice interaction', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[5];
  const context = { taskId: 'voice-test', requestedBy: 'core' as const };
  const makeAdapter = () => ({
    microphoneAuthorized: vi.fn(() => true),
    perceptionGroupActive: vi.fn(() => true),
    onMicrophoneState: vi.fn(),
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('provides one handler for every declared voice capability', () => {
    const handlers = createOrionMainDomain06Handlers(makeAdapter());
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
    for (const capability of domain.capabilities) {
      expect(handlers['main-domain-06:' + capability]).toBeTypeOf('function');
    }
  });

  it('refuses recognition unless explicit consent and both CORE sensor gates are active', async () => {
    const adapter = makeAdapter();
    adapter.microphoneAuthorized.mockReturnValue(false);
    const handlers = createOrionMainDomain06Handlers(adapter);
    await expect(
      handlers['main-domain-06:Reconnaissance vocale'](
        { explicitUserConsent: true }, context, domain,
      ),
    ).rejects.toThrow('MICROPHONE_CONSENT_OR_AUTHORIZATION_REQUIRED');
    expect(adapter.onMicrophoneState).not.toHaveBeenCalled();
  });

  it('stops voice sessions and reports the microphone inactive', async () => {
    const adapter = makeAdapter();
    const handlers = createOrionMainDomain06Handlers(adapter);
    const result = await handlers['main-domain-06:Contrôle de session'](
      { command: 'stop' }, context, domain,
    );
    expect(result).toMatchObject({ stopped: true, activeSessionId: null, microphoneActive: false });
    expect(adapter.onMicrophoneState).toHaveBeenCalledWith(false);
  });

  it('rejects unsupported session commands', async () => {
    const handlers = createOrionMainDomain06Handlers(makeAdapter());
    await expect(
      handlers['main-domain-06:Contrôle de session'](
        { command: 'start' }, context, domain,
      ),
    ).rejects.toThrow('VOICE_SESSION_COMMAND_UNSUPPORTED');
  });
});
