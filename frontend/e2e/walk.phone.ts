import { mkdirSync } from 'node:fs';
import { expect, test, type Page } from '@playwright/test';
import { ADMIN, applyAround, PEOPLE, settle, setUp, tokensOf, type Seeded } from './people';

/**
 * Walks through every screen as four invented people and takes a picture of each. What a phone must never
 * show is checked on the way: something wider than the screen, or a window whose title is under the clock.
 */
const CLOCK = 59;
const OUT = process.env.PICTURES ?? 'e2e/pictures';
let folder = OUT;
let wide = false;
/** Set to look at an older build, which is not held to today's rules. */
const ONLY_LOOK = process.env.ONLY_LOOK === '1';
const found: string[] = [];
let part = 'tech';
let n = 0;

/** Waits until what slides or fades has arrived: a picture halfway through says nothing. */
async function still(page: Page) {
  await page.waitForTimeout(250);
  await page.evaluate(async () => {
    const moving = document
      .getAnimations()
      .filter((a) => a.effect?.getComputedTiming().iterations !== Infinity)
      .map((a) => a.finished.catch(() => undefined));
    await Promise.race([Promise.all(moving), new Promise((done) => setTimeout(done, 3000))]);
  });
}

/** Opens a page once the one before it has finished with the address. */
async function go(page: Page, path: string) {
  await page.waitForTimeout(400);
  await page.goto(path).catch(async () => {
    await page.waitForTimeout(800);
    await page.goto(path);
  });
}

async function shot(page: Page, name: string, full = false) {
  await still(page);
  n += 1;
  const file = `${folder}/${part}-${String(n).padStart(2, '0')}-${name}`;
  await page.screenshot({ path: `${file}.png` });
  if (full) await page.screenshot({ path: `${file}-full.png`, fullPage: true });
  const sizes = await page.evaluate(() => {
    const w = document.documentElement.clientWidth;
    const over = [...document.querySelectorAll<HTMLElement>('main *, dialog[open] *')]
      .filter((e) => {
        const r = e.getBoundingClientRect();
        if (r.width === 0 || r.right <= w + 1) return false;
        // What scrolls sideways on purpose may be wider.
        for (let p = e.parentElement; p && p !== document.body; p = p.parentElement)
          if (/auto|scroll|hidden|clip/.test(getComputedStyle(p).overflowX)) return false;
        if (getComputedStyle(e).pointerEvents === 'none') return false;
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
  if (sizes.over.length > 0 && !wide)
    found.push(`WIDER THAN THE SCREEN on ${name}: ${sizes.over.join(' | ')}`);
  console.log(
    `PIC ${name} height=${sizes.height}${sizes.over.length ? ` WIDE ${sizes.over.join(' | ')}` : ''}${sizes.small.length ? ` SMALL ${sizes.small.join(' | ')}` : ''}`,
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
  await still(page);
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
  if (!ONLY_LOOK && !wide) {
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

/** Opens one of the job page's windows from its own button, or from the menu behind the three dots. */
const openFor = async (page: Page, item: RegExp) => {
  await page.getByRole('heading', { name: 'Description' }).waitFor();
  await page.waitForTimeout(600);
  const button = page.locator('main').getByRole('button', { name: item }).first();
  if (await button.isVisible()) return button.click();
  await page.getByRole('button', { name: 'More', exact: true }).first().click();
  await page.getByRole('button', { name: item }).last().click();
};

const seeded: Seeded[] = [];
test.beforeAll(async ({ browserName: _engine }, { project }) => {
  folder = `${OUT}/${project.name}`;
  wide = project.name === 'laptop';
  mkdirSync(folder, { recursive: true });
  const all = PEOPLE.flatMap((p) => p.jobs);
  for (const p of PEOPLE)
    seeded.push(await settle(p, [...p.jobs, ...all.filter((j) => !p.jobs.includes(j))]));
  await applyAround(seeded[0]);
});
test.afterAll(() => {
  if (!ONLY_LOOK) expect.soft(found, 'steps that could not be done').toEqual([]);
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
    await go(page, '/');
    await page.getByRole('heading').first().waitFor();
    await page.waitForTimeout(1500);
    await shot(page, 'radar', true);
  });

  await step('cv from pasted text', async () => {
    await go(page, '/cv');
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
      await go(page, `/cv?tab=${tab}`);
      await page.waitForTimeout(900);
      await shot(page, `cv-tab-${tab}`, true);
    });

  await step('matches', async () => {
    await go(page, '/matches');
    await page.getByRole('article').first().or(page.locator('main li').first()).waitFor();
    await shot(page, 'matches', true);
    if (wide) return;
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
    await go(page, job);
    await page.getByRole('heading', { name: 'Description' }).waitFor();
    await page.waitForTimeout(1200);
    await shot(page, 'job', true);
    await page.locator('main').getByRole('button', { name: 'More', exact: true }).first().click();
    await shot(page, 'job-more-menu');
    await page.keyboard.press('Escape');
  });

  await step('interview', async () => {
    await go(page, `${job}?practise=1`);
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
    await go(page, job);
    await page.getByRole('button', { name: 'Tailor CV' }).first().click();
    await page.locator('dialog[open] h2').waitFor();
    await page.waitForTimeout(3500);
    await shot(page, 'tailor');
    await windowIsRight(page, 'tailor');
    for (const y of [520, 1100, 1700]) {
      await scrollIn(page, y);
      await shot(page, `tailor-${String(y)}`);
    }
    // One page, never two. This server has no AI key, so the rules do the work and the window says why.
    const pages = await page.locator('dialog [role=document] canvas').count();
    if (pages !== 1) throw new Error(`the tailored CV is drawn on ${String(pages)} pages`);
    await page.locator('dialog').getByRole('button', { name: 'Fit with AI' }).click();
    await page.getByText(/The built-in rules fitted this CV/).waitFor();
    await shot(page, 'tailor-no-ai');
    await page.evaluate(() => localStorage.removeItem('jobradar.tailor.ai'));
    await close(page);
  });

  for (const [id, item] of [
    ['cold-email', /cold email/i],
    ['cover-letter', /cover letter/i],
    ['form', /details for the form/i],
  ] as const)
    await step(id, async () => {
      await go(page, job);
      await openFor(page, item);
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
    await go(page, job);
    await openFor(page, /cold email/i);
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
    await go(page, '/applications?tab=queue');
    await page
      .getByRole('button', { name: /^Approve/ })
      .first()
      .waitFor();
    await shot(page, 'queue', true);
    // The one that goes by email gets its CV first, then asks before it is sent.
    const attach = page.getByRole('button', { name: 'Attach a CV' });
    if (await attach.isVisible()) {
      await attach.click();
      await page.locator('dialog[open] h2').waitFor({ timeout: 30_000 });
      await page.waitForTimeout(1500);
      await shot(page, 'queue-cv-attached');
      await close(page);
    }
    await page.getByRole('button', { name: /^Approve Full Stack/ }).click();
    await shot(page, 'queue-approve-email');
    await close(page);
    await page.getByRole('button', { name: /^Approve Junior Backend/ }).click();
    await shot(page, 'queue-approved');
    await page
      .getByRole('listitem')
      .filter({ hasText: 'Data Engineer' })
      .getByRole('button', { name: 'Skip' })
      .click();
    await shot(page, 'queue-skipped');
  });
  for (const tab of ['tracker', 'followUps', 'stats'])
    await step(tab, async () => {
      await go(page, `/applications?tab=${tab}`);
      await page.waitForTimeout(900);
      await shot(page, tab, true);
    });

  await step('copilot', async () => {
    await go(page, '/copilot');
    await page.waitForTimeout(900);
    await shot(page, 'copilot');
    const box = page.getByRole('textbox').last();
    await box.fill('Which of my matches should I apply to first?');
    await box.press('Enter');
    await page.waitForTimeout(3000);
    await shot(page, 'copilot-asked');
  });

  await step('bell', async () => {
    await go(page, '/matches');
    await page.getByRole('button', { name: /^Notifications/ }).click();
    await shot(page, 'bell');
  });
  await step('account menu', async () => {
    await go(page, '/matches');
    await page.getByRole('button', { name: 'Account and settings' }).click();
    await shot(page, 'account-menu');
  });
  for (const path of ['notifications', 'share', 'help', 'settings', 'nowhere'])
    await step(path, async () => {
      await go(page, `/${path}`);
      await page.waitForTimeout(900);
      await shot(page, path, true);
    });
  await step('settings tabs', async () => {
    await go(page, '/settings');
    await page.getByRole('tab').first().waitFor();
    const tabs = await page.getByRole('tab').all();
    for (const [i, tab] of tabs.entries()) {
      const name = (await tab.textContent())?.trim().toLowerCase().replace(/\W+/g, '-') ?? String(i);
      await tab.click();
      await page.waitForTimeout(700);
      await shot(page, `settings-${name}`, true);
    }
  });
  await step('search, save and hide', async () => {
    if (wide) return;
    await go(page, '/matches?band=ALL');
    await page.locator('main h3').first().waitFor();
    await page
      .getByPlaceholder(/search|job, company/i)
      .first()
      .fill('developer');
    await page.waitForTimeout(1500);
    await shot(page, 'matches-search', true);
    await page.locator('main').getByRole('button', { name: /^Save/ }).last().click();
    await page.locator('main').getByRole('button', { name: /^Hide/ }).last().click();
    await shot(page, 'matches-hidden');
  });
  await step('move an application', async () => {
    await go(page, '/applications?tab=tracker');
    const move = page.locator('main select').first();
    await move.waitFor();
    await move.selectOption({ index: 1 });
    await page.waitForTimeout(800);
    await shot(page, 'tracker-moved', true);
  });
  await step('job added by its text', async () => {
    await go(page, '/share');
    await page.getByRole('button', { name: /paste the text/i }).click();
    await shot(page, 'share-text', true);
  });
  await step('light theme', async () => {
    await go(page, '/');
    await page.getByRole('button', { name: 'Account and settings' }).click();
    await page.getByText(/light theme/i).click();
    for (const [name, path] of [
      ['radar', '/'],
      ['matches', '/matches?band=ALL'],
      ['job', job],
      ['queue', '/applications?tab=queue'],
      ['cv', '/cv'],
      ['settings', '/settings'],
    ] as const) {
      await go(page, path);
      await page.waitForTimeout(1200);
      await shot(page, `light-${name}`);
    }
  });
  await step('sign out', async () => {
    await page.getByRole('button', { name: 'Account and settings' }).click();
    await page.getByText('Sign out', { exact: true }).click();
    await page.waitForTimeout(1500);
    await shot(page, 'signed-out');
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
      await go(page, '/');
      await page.waitForTimeout(2200);
      await shot(page, 'radar', true);
    });
    await step(`${tag} matches`, async () => {
      await go(page, '/matches');
      await page.waitForTimeout(1200);
      await shot(page, 'matches', true);
    });
    await step(`${tag} job`, async () => {
      await go(page, `/postings/${me.jobs[0].id}`);
      await page.waitForTimeout(1500);
      await shot(page, 'job', true);
    });
  });

test('someone new signs up', async ({ page }) => {
  part = 'new';
  n = 0;
  await step('landing', async () => {
    await go(page, '/start');
    await page.waitForTimeout(1500);
    await shot(page, 'landing', true);
  });
  await step('sign in, wrong password', async () => {
    await go(page, '/sign-in');
    await shot(page, 'sign-in');
    await page.getByLabel('Email').fill('nobody@example.com');
    await page.getByLabel('Password', { exact: true }).fill('Wrong-Pass-999');
    await page.locator('form button[type=submit]').click();
    await page.waitForTimeout(2500);
    await shot(page, 'sign-in-wrong');
  });
  await step('sign up', async () => {
    await go(page, '/join');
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

test('the admin', async ({ page }) => {
  part = 'admin';
  n = 0;
  const me = seeded[0];
  const tokens = await tokensOf(ADMIN);
  await setUp({ ...me.person, name: 'Admin' }, tokens);
  await signIn(page, { ...me, tokens });
  for (const at of ['overview', 'people', 'invites', 'sources'])
    await step(`admin ${at}`, async () => {
      await go(page, `/admin/${at}`);
      await page.waitForTimeout(1200);
      await shot(page, `admin-${at}`, true);
    });
});
