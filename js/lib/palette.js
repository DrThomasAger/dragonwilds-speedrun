// Command palette (Ctrl+K / 🔍): jump to any page, split, skip, wiki entry, video or reel.
import { h, fill } from './util.js';
import { SPLITS } from '../data/raid.js';
import { ROUTE, TECH } from '../data/route.js';
import { VIDEOS } from '../data/videos.js';

let items = null;
async function build() {
  const out = [
    ['Beat 6:50 today', '#/today', 'page'], ['HQ', '#/hq', 'page'], ['Run navigator', '#/run', 'page'], ['Race the WR', '#/compare', 'page'], ['Split-aligned compare', '#/compare?mode=split', 'page'],
    ['Route', '#/route', 'page'], ['Reel Studio', '#/studio', 'page'], ['Practice', '#/practice', 'page'], ['Split timer', '#/timer', 'page'],
    ['Mechanics wiki', '#/wiki', 'page'], ['Knowledge base', '#/kb', 'page'], ['Knowledge graph', '#/kb?v=graph', 'page'], ['Knowledge tables', '#/kb?v=tables', 'page'], ['Daily notes', '#/kb?v=daily', 'page'], ['Patch notes', '#/patches', 'page'], ['Library', '#/library', 'page'], ['Hardcore 1→Max', '#/hardcore', 'page'], ['Hardcore Run mode', 'hardcore-run.html', 'page'],
    ['6:38 community composite reel', '#/studio?id=p-sob', 'reel'],
  ];
  SPLITS.forEach((s, k) => { out.push([`${k + 1}. ${s.name} — route`, `#/route?split=${k}`, 'split'], [`${k + 1}. ${s.name} — every record side by side`, `#/compare?mode=split&seg=${k}`, 'split'], [`${k + 1}. ${s.name} — reel`, `#/studio?id=p-seg${k}`, 'reel']); });
  ROUTE.forEach((sp, k) => sp.skips.forEach(s => out.push([`Drill: ${s.name}`, `#/practice?skip=${s.id}`, SPLITS[k].short])));
  TECH.forEach(s => out.push([`Drill: ${s.name}`, `#/practice?skip=${s.id}`, 'tech']));
  try { const { WIKI } = await import('../data/wiki.js'); WIKI.forEach(e => out.push([`Wiki: ${e.title}`, `#/wiki?id=${e.id}`, e.cat])); } catch { /* none */ }
  VIDEOS.forEach(v => out.push([`${v.author} — ${v.title}`, `#/library?q=${encodeURIComponent(v.author)}`, 'video']));
  try {
    const g = await (await fetch('data/kb/graph.json')).json();
    g.nodes.filter(n => n.type !== 'day').forEach(n => out.push([`KB: ${n.title}`, `#/kb?p=${encodeURIComponent(n.id)}`, n.type]));
  } catch { /* knowledge base not built */ }
  return out.map(([label, href, tag]) => ({ label, href, tag, l: label.toLowerCase() }));
}

export function initPalette(button) {
  const input = h('input', { type: 'search', placeholder: 'Jump to a page, split, skip, wiki entry or video…', 'aria-label': 'Search everything' });
  const list = h('div', { class: 'pal-list', role: 'listbox' });
  const dlg = h('dialog', { class: 'palette', 'aria-label': 'Command palette' }, input, list);
  document.body.append(dlg);
  let sel = 0, hits = [], loading = null, enter = false;   // enter: pressed while the index was still loading
  const go = () => { location.href = hits[sel].href; dlg.close(); };
  const paint = () => {
    const q = input.value.toLowerCase().trim().split(/\s+/).filter(Boolean);
    hits = (items || []).filter(it => q.every(w => it.l.includes(w))).slice(0, 40);
    sel = Math.min(sel, Math.max(0, hits.length - 1));
    fill(list, hits.length ? hits.map((it, i) => h('a', { href: it.href, class: i === sel ? 'on' : '', role: 'option', onclick: () => dlg.close() }, h('span', {}, it.label), h('small', {}, it.tag))) : h('div', { class: 'note', style: { padding: '10px' } }, items ? 'No matches.' : 'Loading every page, split, skip and video…'));
    const on = list.querySelector('.on'); on && on.scrollIntoView({ block: 'nearest' });
  };
  input.addEventListener('input', () => { sel = 0; enter = false; paint(); });
  input.addEventListener('keydown', e => {
    if (e.key === 'ArrowDown') { e.preventDefault(); sel = Math.min(hits.length - 1, sel + 1); paint(); }
    else if (e.key === 'ArrowUp') { e.preventDefault(); sel = Math.max(0, sel - 1); paint(); }
    else if (e.key === 'Enter') { e.preventDefault(); if (hits[sel]) go(); else enter = !items; }
  });
  dlg.addEventListener('click', e => { if (e.target === dlg) dlg.close(); });
  // The box opens at once and keeps what is typed while the index loads. When it opened after the index,
  // those letters went to the page's one-key shortcuts and moved it to another view.
  const open = async () => {
    input.value = ''; sel = 0; enter = false; paint(); if (!dlg.open) dlg.showModal(); input.focus();
    if (!items) { items = await (loading ||= build()); paint(); if (enter && dlg.open && hits[sel]) go(); }
  };
  button.addEventListener('click', open);
  document.addEventListener('keydown', e => { if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); open(); } });
}
