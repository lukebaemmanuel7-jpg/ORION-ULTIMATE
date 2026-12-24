import { describe, it, expect, beforeEach } from 'vitest';
import {
  AndroidOrionFederationIdentityService,
  AndroidKeystoreFederationRevocationOutboxStore,
  AndroidOrionFederationRevocationHttpsTransport,
  OrionFederationRevocationAckVerifier,
  OrionFederationRevocationDeliveryCoordinator,
  SignedAck
} from '../core/OrionFederationRevocation';

describe('Orion Federation Revocation & Sync Outbox', () => {
  let identityService: AndroidOrionFederationIdentityService;
  let outboxStore: AndroidKeystoreFederationRevocationOutboxStore;
  let transport: AndroidOrionFederationRevocationHttpsTransport;
  let ackVerifier: OrionFederationRevocationAckVerifier;
  let coordinator: OrionFederationRevocationDeliveryCoordinator;

  beforeEach(() => {
    identityService = new AndroidOrionFederationIdentityService();
    outboxStore = new AndroidKeystoreFederationRevocationOutboxStore();
    transport = new AndroidOrionFederationRevocationHttpsTransport();
    ackVerifier = new OrionFederationRevocationAckVerifier();
    coordinator = new OrionFederationRevocationDeliveryCoordinator(outboxStore, transport, ackVerifier, identityService);
  });

  it('should queue and process outbox events successfully', async () => {
    const entry = coordinator.queueEvent('peer-target-01', 'sync-payload-data');
    expect(entry.status).toBe('PENDING');

    await coordinator.processOutbox();
    const updated = outboxStore.get(entry.eventId);
    expect(updated?.status).toBe('CONFIRMED');
  });

  it('should enforce revocation priority and reject pending events for revoked peers', async () => {
    const entry = coordinator.queueEvent('peer-target-02', 'sync-payload-02');
    expect(entry.status).toBe('PENDING');

    coordinator.revokePeer('peer-target-02');
    await coordinator.processOutbox();

    const updated = outboxStore.get(entry.eventId);
    expect(updated?.status).toBe('REJECTED');
  });

  it('should verify signed ACKs with anti-replay protection', () => {
    const timestamp = Math.floor(Date.now() / 1000);
    const ack: SignedAck = {
      eventId: 'evt-100',
      peerId: 'peer-01',
      timestamp,
      nonce: 'nonce-abc-123',
      ackSignature: 'valid-sig-hash-padded',
      status: 'CONFIRMED'
    };

    const payloadBytes = new TextEncoder().encode('test');
    const valid = ackVerifier.verifyAck(ack, payloadBytes);
    expect(valid).toBe(true);

    const replayValid = ackVerifier.verifyAck(ack, payloadBytes);
    expect(replayValid).toBe(false);
  });

  it('should fail-closed if identity service is unprovisioned', () => {
    const unprovisionedIdentity = new AndroidOrionFederationIdentityService('peer-id', 'key', false);
    const badCoord = new OrionFederationRevocationDeliveryCoordinator(outboxStore, transport, ackVerifier, unprovisionedIdentity);

    expect(() => badCoord.queueEvent('peer-03', 'payload')).toThrow();
  });
});
