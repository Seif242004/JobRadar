import { mkdirSync } from 'node:fs';
import { expect, test, type Page } from '@playwright/test';
import { applyAround, PEOPLE, settle, type Seeded } from './people';

/**
 * Walks through every screen as four invented people and takes a picture of each. What a phone must never
 * show is checked on the way: something wider than the screen, or a window whose title is under the clock.
 */
const CLOCK = 59;
const OUT = process.env.PICTURES ?? 'e2e/pictures';
/** Set to look at an older build, which is not held to today's rules. */
const ONLY_LOOK = process.env.ONLY_LOOK === '1';
const found: string[] = [];
let part = 'tech';
let n = 0;

async function shot(page: Page, name: string, full = false) {
  await page.waitForTimeout(450);
  n += 1;
  const file = `${OUT}/${part}-${String(n).padStart(2, '0')}-${name}`;
  await page.screenshot({ path: `${file}.png` });
  if (full) await page.screenshot({ path: `${file}-full.png`, fullPage: true });
  const wide = await page.evaluate(() => {
    const w = document.documentElement.clientWidth;
    const over = [...document.querySelectorAll<HTMLElement>('main *, dialog[open] *')]
      .filter((e) => {
        const r = e.getBoundingClientRect();
        if (r.width === 0 || r.right <= w + 1) return false;
        for (let p = e.parentElement; p; p = p.parentElement)
          if (/auto|scroll|hidden|clip/.test(getComputedStyle(p).overflowX) && p !== document.body)
            return p.getBoundingClientRect().right > w + 1;
        return true;
      })
      .slice(0, 3)
      .map((e) => `${e.tagName}.${(e.getAttribute('class') ?? '').slice(0, 60)}`);
    const small = [
      ...document.querySelectorAll<HTMLElement>('button, a[href], select, input:not([type=file])'),
    ]
      .filter((e) => {
        const r = e.getBoundingClientRect();
        return (
          r.width > 0 &&
          r.height > 0 &&
          r.height < 32 &&
          e.closest('p, li, summary') === null &&
          !(e.getAttribute('class') ?? '').includes('sr-only')
        );
      })
      .map(
        (e) =>
          `${(e.getAttribute('aria-label') ?? e.textContent).trim().slice(0, 30)} ${Math.round(e.getBoundingClientRect().height)}px`,
      );
    return { over, small: [...new Set(small)].slice(0, 6), height: document.documentElement.scrollHeight };
  });
  console.log(
    `PIC ${name} height=${wide.height}${wide.over.length ? ` WIDE ${wide.over.join(' | ')}` : ''}${wide.small.length ? ` SMALL ${wide.small.join(' | ')}` : ''}`,
  );
}

/** One thing to try. What does not work is written down and the walk goes on. */
async function step(name: string, fn: () => Promise<void>) {
  try {
    await fn();
  } catch (e) {
    const line = `STUCK ${name}: ${String(e).split('\n').slice(0, 4).join(' ')}`;
    found.push(line);
    console.log(line);
  }
}

async function signIn(page: Page, s: Seeded) {
  await page.addInitScript((t) => {
    if (!localStorage.getItem('jobradar.refreshToken') && !sessionStorage.getItem('left')) {
      localStorage.setItem('jobradar.refreshToken', t.refreshToken);
      localStorage.setItem('jobradar.accessToken', t.accessToken);
      localStorage.setItem('jobradar.tour.v1', 'done');
      sessionStorage.setItem('left', '1');
    }
  }, s.tokens);
}

async function windowIsRight(page: Page, name: string) {
  const box = await page.evaluate(() => {
    const d = document.querySelector('dialog[open]');
    const h = d?.querySelector('h2');
    if (!d || !h) return null;
    const a = d.getBoundingClientRect();
    return {
      left: a.left,
      right: a.right,
      bottom: a.bottom,
      title: h.getBoundingClientRect().top,
      w: innerWidth,
      h: innerHeight,
    };
  });
  console.log(`WINDOW ${name} ${JSON.stringify(box)}`);
  if (!ONLY_LOOK) {
    expect.soft(box, name).not.toBeNull();
    if (box) {
      expect.soft(box.title, `${name}: title below the clock`).toBeGreaterThanOrEqual(CLOCK);
      expect.soft(box.left, `${name}: edge to edge`).toBe(0);
      expect.soft(box.right, `${name}: edge to edge`).toBe(box.w);
      expect.soft(Math.round(box.bottom), `${name}: down to the bottom`).toBe(box.h);
    }
  }
}

const scrollIn = (page: Page, by: number) =>
  page.evaluate((y) => {
    const d = document.querySelector('dialog[open]');
    const s = [...(d?.querySelectorAll<HTMLElement>('*') ?? [])].find(
      (e) => /auto|scroll/.test(getComputedStyle(e).overflowY) && e.scrollHeight > e.clientHeight + 4,
    );
    if (s) s.scrollTop = y;
  }, by);

const close = async (page: Page) => {
  await page.locator('dialog[open]').getByRole('button', { name: 'Close' }).first().click();
  await expect(page.locator('dialog[open]')).toHaveCount(0);
};

/** The menu behind the three dots holds plain buttons. */
const fromMore = async (page: Page, item: RegExp) => {
  await page.getByRole('button', { name: 'More', exact: true }).first().click();
  await page.getByRole('button', { name: item }).last().click();
};

const seeded: Seeded[] = [];
test.beforeAll(async () => {
  mkdirSync(OUT, { recursive: true });
  const all = PEOPLE.flatMap((p) => p.jobs);
  for (const p of PEOPLE)
    seeded.push(await settle(p, [...p.jobs, ...all.filter((j) => !p.jobs.includes(j))]));
  await applyAround(seeded[0]);
});
test.afterAll(() => {
  console.log(`\nFOUND ${String(found.length)}\n${found.join('\n')}`);
});

test('the tech graduate, every screen', async ({ page }) => {
  part = 'tech';
  n = 0;
  page.on('console', (m) => {
    if (m.type() === 'error') console.log(`CONSOLE ${m.text().slice(0, 200)}`);
  });
  page.on('pageerror', (e) => console.log(`PAGEERROR ${e.message.slice(0, 200)}`));
  const me = seeded[0];
  await signIn(page, me);

  await step('radar', async () => {
    await page.goto('/');
    await page.getByRole('heading').first().waitFor();
    await page.waitForTimeout(1500);
    await shot(page, 'radar', true);
  });

  await step('cv from pasted text', async () => {
    await page.goto('/cv');
    await shot(page, 'cv-empty', true);
    await page.getByRole('button', { name: /paste/i }).first().click();
    await shot(page, 'cv-paste-window');
    await windowIsRight(page, 'paste');
    await page.locator('dialog textarea').fill(me.person.cv);
    await page.locator('dialog').getByRole('button', { name: /read/i }).last().click();
    await page.waitForTimeout(1500);
    await shot(page, 'cv-mine', true);
  });
  for (const tab of ['bullets', 'base', 'versions', 'tracks', 'resume'])
    await step(`cv tab ${tab}`, async () => {
      await page.goto(`/cv?tab=${tab}`);
      await page.waitForTimeout(900);
      await shot(page, `cv-tab-${tab}`, true);
    });

  await step('matches', async () => {
    await page.goto('/matches');
    await page.getByRole('article').first().or(page.locator('main li').first()).waitFor();
    await shot(page, 'matches', true);
    await page
      .getByRole('button', { name: /^Filters/ })
      .first()
      .click();
    await shot(page, 'matches-filters');
    await windowIsRight(page, 'filters');
    await close(page);
  });

  const job = `/postings/${me.jobs[0].id}`;
  await step('job page', async () => {
    await page.goto(job);
    await page.getByRole('heading', { name: 'Description' }).waitFor();
    await page.waitForTimeout(1200);
    await shot(page, 'job', true);
    await page.getByRole('button', { name: 'More', exact: true }).first().click();
    await shot(page, 'job-more-menu');
    await page.keyboard.press('Escape');
  });

  await step('interview', async () => {
    await page.goto(`${job}?practise=1`);
    await page.locator('dialog[open] h2').waitFor();
    await shot(page, 'interview');
    await windowIsRight(page, 'interview');
    await scrollIn(page, 260);
    await shot(page, 'interview-scrolled');
    await scrollIn(page, 0);
    await page.locator('dialog summary').first().click();
    await page.locator('dialog [role=checkbox], dialog input[type=checkbox]').first().click();
    await shot(page, 'interview-open-question');
    await page
      .locator('dialog')
      .getByRole('button', { name: /one at a time/ })
      .click();
    await shot(page, 'interview-one');
    await page.locator('dialog').getByRole('button', { name: 'Show what to cover' }).click();
    await shot(page, 'interview-one-shown');
    await close(page);
  });

  await step('tailor', async () => {
    await page.goto(job);
    await page.getByRole('button', { name: 'Tailor CV' }).first().click();
    await page.locator('dialog[open] h2').waitFor();
    await page.waitForTimeout(3500);
    await shot(page, 'tailor');
    await windowIsRight(page, 'tailor');
    for (const y of [520, 1100, 1700]) {
      await scrollIn(page, y);
      await shot(page, `tailor-${String(y)}`);
    }
    await close(page);
  });

  for (const [id, item] of [
    ['cold-email', /cold email/i],
    ['cover-letter', /cover letter/i],
    ['form', /form/i],
  ] as const)
    await step(id, async () => {
      await page.goto(job);
      await fromMore(page, item);
      await page.locator('dialog[open] h2').waitFor();
      await shot(page, id);
      await windowIsRight(page, id);
      await scrollIn(page, 420);
      await shot(page, `${id}-scrolled`);
      const copy = page.locator('dialog').getByRole('button', { name: /copy/i }).first();
      await copy.click();
      await shot(page, `${id}-copied`);
      await close(page);
    });

  await step('cold email with the keyboard up', async () => {
    await page.goto(job);
    await fromMore(page, /cold email/i);
    await page.locator('dialog[open] h2').waitFor();
    await page.evaluate(() => {
      const vv = window.visualViewport;
      if (!vv) return;
      Object.defineProperty(vv, 'height', { configurable: true, value: 516 });
      vv.dispatchEvent(new Event('resize'));
    });
    await page.locator('dialog textarea').last().click();
    await shot(page, 'cold-email-keyboard');
  });

  await step('review queue', async () => {
    await page.goto('/applications?tab=queue');
    await page
      .getByRole('button', { name: /^Approve/ })
      .first()
      .waitFor();
    await shot(page, 'queue', true);
    await page.getByRole('button', { name: /^Approve Junior Backend/ }).click();
    await shot(page, 'queue-approved');
    await page.waitForTimeout(500);
    await page.getByRole('button', { name: /^Approve Full Stack/ }).click();
    await shot(page, 'queue-approve-email');
  });
  for (const tab of ['tracker', 'followUps', 'stats'])
    await step(tab, async () => {
      await page.goto(`/applications?tab=${tab}`);
      await page.waitForTimeout(900);
      await shot(page, tab, true);
    });

  await step('copilot', async () => {
    await page.goto('/copilot');
    await page.waitForTimeout(900);
    await shot(page, 'copilot');
    const box = page.getByRole('textbox').last();
    await box.fill('Which of my matches should I apply to first?');
    await box.press('Enter');
    await page.waitForTimeout(3000);
    await shot(page, 'copilot-asked');
  });

  await step('bell', async () => {
    await page.goto('/matches');
    await page.getByRole('button', { name: /^Notifications/ }).click();
    await shot(page, 'bell');
  });
  await step('account menu', async () => {
    await page.goto('/matches');
    await page.getByRole('button', { name: 'Account and settings' }).click();
    await shot(page, 'account-menu');
  });
  for (const path of ['notifications', 'share', 'help', 'settings', 'nowhere'])
    await step(path, async () => {
      await page.goto(`/${path}`);
      await page.waitForTimeout(900);
      await shot(page, path, true);
    });
  await step('settings tabs', async () => {
    await page.goto('/settings');
    const tabs = await page.getByRole('tab').all();
    for (const [i, tab] of tabs.entries()) {
      const name = (await tab.textContent())?.trim().toLowerCase().replace(/\W+/g, '-') ?? String(i);
      await tab.click();
      await page.waitForTimeout(700);
      await shot(page, `settings-${name}`, true);
    }
  });
  await step('job light', async () => {
    await page.emulateMedia({ colorScheme: 'light' });
    await page.evaluate(() => document.documentElement.setAttribute('data-theme', 'light'));
    await shot(page, 'settings-light');
  });
});

for (const i of [1, 2, 3])
  test(`${PEOPLE[i].field.toLowerCase()} graduate, the main screens`, async ({ page }) => {
    const me = seeded[i];
    const tag = me.person.field.toLowerCase();
    part = tag;
    n = 0;
    await signIn(page, me);
    await step(`${tag} radar`, async () => {
      await page.goto('/');
      await page.waitForTimeout(2200);
      await shot(page, 'radar', true);
    });
    await step(`${tag} matches`, async () => {
      await page.goto('/matches');
      await page.waitForTimeout(1200);
      await shot(page, 'matches', true);
    });
    await step(`${tag} job`, async () => {
      await page.goto(`/postings/${me.jobs[0].id}`);
      await page.waitForTimeout(1500);
      await shot(page, 'job', true);
    });
  });

test('someone new signs up', async ({ page }) => {
  part = 'new';
  n = 0;
  await step('landing', async () => {
    await page.goto('/start');
    await page.waitForTimeout(1500);
    await shot(page, 'landing', true);
  });
  await step('sign in, wrong password', async () => {
    await page.goto('/sign-in');
    await shot(page, 'sign-in');
    await page.getByLabel('Email').fill('nobody@example.com');
    await page.getByLabel('Password', { exact: true }).fill('Wrong-Pass-999');
    await page.locator('form button[type=submit]').click();
    await page.waitForTimeout(2500);
    await shot(page, 'sign-in-wrong');
  });
  await step('sign up', async () => {
    await page.goto('/join');
    await shot(page, 'join', true);
    const email = `new-${Date.now().toString(36)}@example.com`;
    for (const [label, value] of [
      [/invite/i, 'test-only'],
      [/name/i, 'Farida Zein'],
      [/email/i, email],
    ] as const)
      await page.getByLabel(label).first().fill(value);
    for (const box of await page.locator('input[type=password]').all()) await box.fill('Invented-Pass-123');
    await shot(page, 'join-filled');
    await page.locator('form button[type=submit]').click();
    await page.waitForURL(/welcome/);
    await page.waitForTimeout(1200);
    await shot(page, 'welcome-1-cv', true);
  });
  await step('sign up: the CV', async () => {
    await page.getByRole('button', { name: /^Tech/ }).first().click();
    await page.getByRole('button', { name: /paste/i }).first().click();
    await page.locator('dialog textarea').fill(PEOPLE[0].cv.replaceAll('Nour Hadidi', 'Farida Zein'));
    await page.locator('dialog').getByRole('button', { name: /read/i }).last().click();
    await page.waitForTimeout(1200);
    await shot(page, 'welcome-1-cv-in', true);
  });
  for (const at of ['2-details', '3-preferences', '4-tracks', '5-done'])
    await step(`sign up ${at}`, async () => {
      await page.locator('main').getByRole('button').last().click();
      await page.waitForTimeout(1600);
      await shot(page, `welcome-${at}`, true);
    });
  await step('sign up: open the radar', async () => {
    await page
      .locator('main')
      .getByRole('button', { name: /radar|matches|start/i })
      .or(page.locator('main').getByRole('link', { name: /radar|matches|start/i }))
      .first()
      .click();
    await page.waitForTimeout(2500);
    await shot(page, 'first-radar', true);
  });
});
