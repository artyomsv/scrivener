// Makes the reference set from the chosen mock-up: one HTML file and JPG pictures for each page, state and dialog.
// Use: node design/reference/make.mjs [path of Edge or Chrome]. It needs no packages. It replaces pages/, dialogs/, css/ and index.json.
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const mock = path.join(here, '..', 'mocks', 'v1-desk');
const browser = process.argv[2] ?? process.env.BROWSER_PATH ?? 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const TABS = 5, MAX_HEIGHT = 4000;
const SIZES = { desktop: [1280, 900], phone: [390, 844] };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const types = { html: 'text/html', css: 'text/css', js: 'text/javascript' };
const server = http.createServer((req, res) => {
  const file = path.join(mock, path.basename(new URL(req.url, 'http://x').pathname));
  if (!fs.existsSync(file)) { res.statusCode = 404; return res.end(); }
  res.setHeader('content-type', types[file.split('.').pop()] ?? 'text/plain');
  res.end(fs.readFileSync(file));
});
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${server.address().port}/index.html`;

const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'mock-reference-'));
const child = spawn(browser, ['--headless=new', '--disable-gpu', '--no-first-run', '--hide-scrollbars', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore' });
// the browser writes its address into this file (on Windows it prints nothing)
const portFile = path.join(profile, 'DevToolsActivePort');
for (let i = 0; i < 150 && !fs.existsSync(portFile); i++) await sleep(100);
await sleep(100);
const [port, wsPath] = fs.readFileSync(portFile, 'utf8').trim().split(/\r?\n/);
const wsUrl = `ws://127.0.0.1:${port}${wsPath}`;
const ws = new WebSocket(wsUrl);
await new Promise((r) => { ws.onopen = r; });
let nextId = 0;
const waiting = new Map();
ws.onmessage = (e) => {
  const m = JSON.parse(e.data), w = waiting.get(m.id);
  if (w) { waiting.delete(m.id); m.error ? w.reject(Error(m.error.message)) : w.resolve(m.result); }
};
const send = (method, params = {}, sessionId) => new Promise((resolve, reject) => { const id = ++nextId; waiting.set(id, { resolve, reject }); ws.send(JSON.stringify({ id, method, params, sessionId })); });

async function openTab() {
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
  const cdp = (method, params) => send(method, params, sessionId);
  await cdp('Page.enable');
  await cdp('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] });
  const run = async (expression) => { const r = await cdp('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }); if (r.exceptionDetails) throw Error(r.exceptionDetails.exception?.description ?? r.exceptionDetails.text); return r.result.value; };
  let loads = 0;
  return {
    run,
    size: (w, h) => cdp('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: w < 600 }),
    async load(theme, hash) {
      // the counter makes each address new, so that each picture starts from a fresh page
      await cdp('Page.navigate', { url: `${base}?app=1&theme=${theme}&n=${++loads}${hash}` });
      for (let i = 0; i < 100; i++) { if (await run(`location.search.endsWith('n=${loads}') && document.readyState === 'complete' && !!(window.Mock && Mock.ctx)`).catch(() => false)) break; await sleep(40); }
      await run('document.fonts.ready.then(() => 1)');
      await sleep(120);
    },
    picture: async (file) => fs.writeFileSync(file, Buffer.from((await cdp('Page.captureScreenshot', { format: 'jpeg', quality: 72 })).data, 'base64')),
  };
}

// the extra height that is needed so that no part of the page is hidden in a scroll area
const extraHeight = `(() => { let m = document.documentElement.scrollHeight - innerHeight; for (const e of document.querySelectorAll('body *')) { const s = getComputedStyle(e).overflowY; if ((s === 'auto' || s === 'scroll') && e.clientHeight > 200) m = Math.max(m, e.scrollHeight - e.clientHeight); } return Math.max(0, Math.ceil(m)); })()`;
const snapshot = `(() => { const d = document.documentElement.cloneNode(true); d.querySelectorAll('script, .k-toasts:empty, dialog:not([open]), meta[name^="claude"]').forEach((x) => x.remove()); d.querySelectorAll('link[rel=stylesheet]').forEach((l) => { const h = l.getAttribute('href'); if (!h.includes('//')) l.setAttribute('href', '../../css/' + h); }); return '<!DOCTYPE html>\\n' + d.outerHTML + '\\n'; })()`;

for (const d of ['pages', 'dialogs', 'css']) fs.rmSync(path.join(here, d), { recursive: true, force: true });
fs.mkdirSync(path.join(here, 'css'));
for (const f of fs.readdirSync(mock).filter((f) => f.endsWith('.css'))) fs.copyFileSync(path.join(mock, f), path.join(here, 'css', f));

const tabs = await Promise.all(Array.from({ length: TABS }, openTab));
await tabs[0].size(...SIZES.desktop);
await tabs[0].load('light', '#p04');
const { pages, dialogs } = await tabs[0].run(`({ pages: Object.keys(Mock.pages).sort().map((id) => ({ id, title: Mock.pages[id].title.replace(/^X\\d /, ''), states: ['ready', ...Mock.pages[id].states.filter((s) => s !== 'ready')] })), dialogs: Object.keys(Mock.dialogs).sort() })`);

const jobs = [], index = { source: 'design/mocks/v1-desk', pages: [], dialogs: [] };
const views = [['desktop', 'light'], ['desktop', 'dark'], ['phone', 'light']];
for (const p of pages) {
  const entry = { id: p.id, title: p.title, states: [] };
  index.pages.push(entry);
  for (const state of p.states) {
    const s = { state, html: `pages/${p.id}/${state}.html`, pictures: [] };
    entry.states.push(s);
    jobs.push({ item: s, dir: `pages/${p.id}`, name: state, hash: `#${p.id}${state === 'ready' ? '' : '-' + state}`, views: state === 'ready' ? views : views.slice(0, 1) });
  }
}
for (const d of dialogs) {
  const s = { id: d, html: `dialogs/${d}/dialog.html`, pictures: [] };
  index.dialogs.push(s);
  jobs.push({ item: s, dir: `dialogs/${d}`, name: 'dialog', hash: '#p04', dialog: d, views: [views[0], views[2]] });
}
for (const j of jobs) fs.mkdirSync(path.join(here, j.dir), { recursive: true });

const queue = [...jobs], failed = [];
await Promise.all(tabs.map(async (tab) => {
  for (let j; (j = queue.shift());) {
    try {
      for (const [device, theme] of j.views) {
        const [w, h] = SIZES[device];
        await tab.size(w, h);
        await tab.load(theme, j.hash);
        if (j.dialog) { await tab.run(`Mock.dialog(${JSON.stringify(j.dialog)}); 1`); await sleep(120); }
        if (device === 'desktop' && theme === 'light') fs.writeFileSync(path.join(here, j.item.html), await tab.run(snapshot));
        let height = h;
        if (!j.dialog) for (let i = 0; i < 3; i++) { const more = await tab.run(extraHeight); if (more < 2 || height >= MAX_HEIGHT) break; height = Math.min(MAX_HEIGHT, height + more); await tab.size(w, height); await sleep(60); }
        const file = `${j.dir}/${j.name}-${device}-${theme}.jpg`;
        await tab.picture(path.join(here, file));
        j.item.pictures.push({ file, device, theme, width: w, height });
      }
    } catch (e) { failed.push(`${j.hash} ${j.dialog ?? ''} ${e.message}`); }
  }
}));
fs.writeFileSync(path.join(here, 'index.json'), JSON.stringify(index, null, 1) + '\n');
console.log(`${pages.length} pages, ${index.pages.reduce((n, p) => n + p.states.length, 0)} states, ${dialogs.length} dialogs, ${jobs.reduce((n, j) => n + j.item.pictures.length, 0)} pictures, ${failed.length} failed`);
failed.forEach((f) => console.log(f));
await send('Browser.close').catch(() => {}); child.kill(); server.close();
await sleep(500);
try { fs.rmSync(profile, { recursive: true, force: true }); } catch { /* the browser can hold a file for a moment */ }
process.exit(failed.length ? 1 : 0);
