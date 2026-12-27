import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import { DEMO_USER_ID, profileFor } from '@/mocks/db';
import { server } from '@/mocks/server';
import { signInDemo } from '@/test/render';
import { profileApi, type BulletInput } from './profile';

const lines: BulletInput[] = ['One.', 'Two.', 'Three.'].map((text) => ({
  section: 'PROJECT',
  group: 'P',
  text,
}));
const saved = () => profileFor(DEMO_USER_ID).bullets.filter((b) => lines.some((l) => l.text === b.text));

describe('adding the lines of a CV', () => {
  beforeEach(() => {
    signInDemo();
  });

  it('sends them all in one request', async () => {
    let requests = 0;
    server.events.on('request:start', () => (requests += 1));
    expect(await profileApi.addBullets(lines)).toBe(3);
    server.events.removeAllListeners();
    expect(requests).toBe(1);
    expect(saved()).toHaveLength(3);
  });

  it('still works with a server from before that request existed', async () => {
    server.use(http.post('*/bullets/batch', () => new HttpResponse(null, { status: 405 })));
    expect(await profileApi.addBullets(lines)).toBe(3);
    expect(saved()).toHaveLength(3);
  });
});
