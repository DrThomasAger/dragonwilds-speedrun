// The public guide in speedrunning-guide, opened the way a reader opens it: the index and every post at three
// sizes, the players of three posts, and a press on a time of the transcript.
// The files themselves are judged by `bb guide:check`.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test, expect } from '@playwright/test';

const ROOT = fileURLToPath(new URL('..', import.meta.url));
const GUIDE = '/speedrunning-guide';
const POSTS = JSON.parse(readFileSync(join(ROOT, 'speedrunning-guide', 'manifest.json'), 'utf8')).posts;
const PAGES = [{ path: `${GUIDE}/index.html` }, ...POSTS.map(p => ({ path: `${GUIDE}/${p.slug}/index.html`, title: p.title }))];
const THREE = [POSTS[0], POSTS[Math.floor(POSTS.length / 2)], POSTS[POSTS.length - 1]];

// The guide asks nothing of another site, so every error counts here, a file that did not load among them.
function watchErrors(page) {
  const errs = [];
  page.on('pageerror', e => errs.push(String(e)));
  page.on('console', m => { if (m.type() === 'error') errs.push(`${page.url()}: ${m.text()}`); });
  page.on('request', r => { const u = new URL(r.url()); if (/^http/.test(u.protocol) && u.hostname !== 'localhost') errs.push(`${page.url()} asks for ${r.url()}`); });
  return errs;
}

const SIZES = { phone: { width: 412, height: 915 }, fold: { width: 884, height: 1000 }, desktop: { width: 1440, height: 900 } };
for (const [size, vp] of Object.entries(SIZES)) {
  test(`guide: the index and every post at ${size} size: h1, no errors, no sideways scroll`, async ({ page }) => {
    test.setTimeout(300_000);
    const errs = watchErrors(page);
    await page.setViewportSize(vp);
    for (const { path, title } of PAGES) {
      await page.goto(path);
      await expect(page.locator('h1'), path).toHaveCount(1);
      await expect(page.locator('h1'), path).toBeVisible();
      if (title) await expect(page.locator('h1'), path).toHaveText(title);
      const overflow = await page.evaluate(() => {
        document.querySelectorAll('details').forEach(d => { d.open = true; }); // the transcript is measured open
        return document.documentElement.scrollWidth - window.innerWidth;
      });
      expect(overflow, `${path} scrolls sideways at ${size}`).toBeLessThanOrEqual(0);
    }
    expect(errs).toEqual([]);
  });
}

for (const { slug } of THREE) {
  test(`guide: audio, video and captions load in ${slug}`, async ({ page }) => {
    const errs = watchErrors(page);
    await page.goto(`${GUIDE}/${slug}/index.html`);
    for (const kind of ['audio', 'video']) {
      const player = page.locator(kind);
      await expect(player).toBeVisible();
      await player.evaluate(el => { el.preload = 'metadata'; el.load(); });
      await expect.poll(() => player.evaluate(el => (el.error ? el.error.message || el.error.code : el.readyState >= 1 && el.duration)), { message: `the length of the ${kind}`, timeout: 20_000 }).toBeGreaterThan(0);
    }
    const [audio, video] = await page.evaluate(() => ['audio', 'video'].map(k => document.querySelector(k).duration));
    expect(Math.abs(audio - video)).toBeLessThan(0.5);
    const track = page.locator('video track[kind=captions]');
    await track.evaluate(el => { el.track.mode = 'showing'; });
    await expect.poll(() => track.evaluate(el => el.readyState), { message: 'the captions' }).toBe(2);
    const cues = await track.evaluate(el => ({ n: el.track.cues.length, last: el.track.cues[el.track.cues.length - 1].endTime }));
    expect(cues.n).toBeGreaterThan(0);
    expect(Math.abs(cues.last - video)).toBeLessThan(0.5);
    expect(errs).toEqual([]);
  });
}

// scripts/serve.mjs answers in byte ranges, as GitHub Pages does, and a player jumps only where a server gives them.
test('guide: a time of the transcript plays the video from there, with its captions', async ({ page }) => {
  const part = await page.request.get(`${GUIDE}/${THREE[1].slug}/index.html`, { headers: { Range: 'bytes=22-44' } });
  expect([part.status(), (await part.body()).length]).toEqual([206, 23]);

  const errs = watchErrors(page);
  await page.setViewportSize(SIZES.phone);
  await page.goto(`${GUIDE}/${THREE[1].slug}/index.html`);
  await page.locator('#transcript summary').click();
  const times = page.locator('#transcript a[data-t]');
  const line = times.nth(Math.floor(await times.count() / 2));
  const from = Number(await line.getAttribute('data-t'));
  expect(from).toBeGreaterThan(60);
  await line.click();
  await expect.poll(() => page.evaluate(() => document.querySelector('video').currentTime), { timeout: 20_000 }).toBeGreaterThan(from + 0.5);
  const now = await page.evaluate(() => {
    const v = document.querySelector('video'); const t = document.querySelector('track').track; t.mode = 'showing';
    return { at: v.currentTime, paused: v.paused };
  });
  expect(now.paused).toBe(false);
  expect(now.at).toBeLessThan(from + 20);
  await expect.poll(() => page.evaluate(() => { const c = document.querySelector('track').track.activeCues; return c && c.length ? c[0].text : ''; })).not.toBe('');

  // the line being read is marked, its own time pauses it, and one player is heard at a time
  const read = page.locator('#transcript a[aria-current]');
  await expect(read).toHaveCount(1);
  await expect(read).toHaveAttribute('aria-label', /^Pause at \d+:\d\d$/);
  await page.evaluate(() => { document.querySelector('audio').muted = true; return document.querySelector('audio').play(); });
  const playing = () => page.evaluate(() => [...document.querySelectorAll('audio, video')].filter(p => !p.paused).map(p => p.tagName));
  await expect.poll(playing).toEqual(['AUDIO']);
  await times.nth(3).click();
  await expect.poll(() => page.evaluate(() => document.querySelector('audio').currentTime)).toBeGreaterThan(Number(await times.nth(3).getAttribute('data-t')));
  expect(await playing()).toEqual(['AUDIO']);
  await read.click();
  await expect.poll(playing).toEqual([]);
  await expect(read).toHaveCount(0);
  await expect(times.nth(3)).toHaveAttribute('aria-label', /^Play from \d+:\d\d$/);
  expect(errs).toEqual([]);
});
