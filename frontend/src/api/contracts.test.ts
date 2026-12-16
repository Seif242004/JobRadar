import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { server } from '@/mocks/server';
import { signInDemo } from '@/test/render';
import { agentApi } from './agent';
import { applicationsApi, nextStatuses } from './applications';
import { identityApi } from './identity';
import { ingestionApi } from './ingestion';
import { llmApi } from './llm';
import { matchingApi } from './matching';
import { notificationsApi } from './notifications';
import { profileApi } from './profile';
import { tailoringApi } from './tailoring';

describe('nextStatuses', () => {
  it('never offers approving or sending from the tracker', () => {
    expect(nextStatuses({ status: 'PROPOSED' })).toEqual(['APPLIED_MANUALLY', 'WITHDRAWN']);
    expect(nextStatuses({ status: 'APPROVED', sendState: 'FAILED' })).not.toContain('SENT');
    expect(nextStatuses({ status: 'APPROVED', sendState: 'IN_FLIGHT' })).toEqual([]);
  });

  it('offers SENT only to confirm a send whose outcome was unclear', () => {
    expect(nextStatuses({ status: 'APPROVED', sendState: 'UNCERTAIN' })).toEqual(['SENT', 'WITHDRAWN']);
  });

  it('follows the reply states of the server', () => {
    expect(nextStatuses({ status: 'INTERVIEW' })).toEqual(['OFFER', 'REJECTED', 'WITHDRAWN']);
    expect(nextStatuses({ status: 'OFFER' })).toEqual([]);
  });
});

describe('tailoringApi.tailorAndWait', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('polls a 202 PENDING version until it is READY', async () => {
    signInDemo();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let gets = 0;
    const base = { id: 'cv-1', postingId: 'p-1', bulletIds: [], status: 'PENDING' };
    server.use(
      http.post('/api/cv', ({ request }) => {
        expect(request.headers.get('Idempotency-Key')).toBeTruthy();
        return HttpResponse.json(base, { status: 202 });
      }),
      http.get('/api/cv/cv-1', () => {
        gets += 1;
        return HttpResponse.json(
          gets < 2 ? base : { ...base, status: 'READY', pdfUrl: '/api/cv/cv-1/pdf', atsScore: 81 },
        );
      }),
    );
    const done = tailoringApi.tailorAndWait('p-1');
    await vi.advanceTimersByTimeAsync(4000);
    const version = await done;
    expect(version.status).toBe('READY');
    expect(version.pdfUrl).toBe('/api/cv/cv-1/pdf');
    expect(gets).toBe(2);
  });
});

describe('agentApi.list', () => {
  it('reads a cursor page and maps the DEFAULT alias to GENERAL', async () => {
    signInDemo();
    server.use(
      http.get('/api/agent', () =>
        HttpResponse.json({
          items: [{ id: 'c1', title: null, mode: 'DEFAULT', createdAt: '2026-12-01T10:00:00Z' }],
          nextCursor: null,
        }),
      ),
    );
    const page = await agentApi.list();
    expect(page.items[0]).toMatchObject({ id: 'c1', title: '', mode: 'GENERAL' });
  });
});

describe('mock backend', () => {
  it('answers every read the screens make with shapes the schemas accept', async () => {
    signInDemo();
    await identityApi.me();
    const profile = await profileApi.get();
    expect(profile.preferences.onboardingCompletedAt).toBeTruthy();
    expect((await profileApi.onboarding()).completed).toBe(true);
    expect(await profileApi.suggestions()).not.toHaveLength(0);
    const matches = await matchingApi.list({ band: 'HOT' });
    const first = matches.items[0]!;
    const detail = await matchingApi.detail(first.postingId);
    expect(detail.explanation?.signals.embedding).toBeGreaterThan(1);
    await ingestionApi.posting(first.postingId);
    await matchingApi.stats();
    await matchingApi.search('backend java');
    await tailoringApi.list({});
    await tailoringApi.ats(first.postingId);
    await applicationsApi.list({});
    await applicationsApi.stats();
    await applicationsApi.followUpsDue();
    await applicationsApi.gmail();
    await notificationsApi.list();
    await notificationsApi.unreadCount();
    await notificationsApi.preferences();
    await notificationsApi.channels();
    await notificationsApi.webPushKey();
    const bind = await notificationsApi.telegramBind();
    expect(bind.link).toMatch(/^https:\/\/t\.me\//);
    await llmApi.usage(30);
    await agentApi.list();
  });
});
