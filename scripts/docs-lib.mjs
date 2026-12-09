// @ts-check
/**
 * Shared model of the docs knowledge base (docs/README.md): document kinds, header metadata,
 * and the generated index tables that `npm run docs:index` writes and `npm run check` verifies.
 *
 * Every indexed document starts with `# Title` followed by `- **Key:** value` header bullets.
 * The bullets end at the first `## ` heading.
 */

import fs from 'node:fs';
import path from 'node:path';

/** Recursively list files under `rel` (repo-relative, forward slashes), skipping build and dot dirs. */
export function walk(root, rel) {
  const abs = path.join(root, rel);
  if (!fs.existsSync(abs)) return [];
  /** @type {string[]} */
  const out = [];
  for (const entry of fs.readdirSync(abs, { withFileTypes: true })) {
    const child = `${rel}/${entry.name}`;
    if (entry.isDirectory()) {
      if (entry.name === 'build' || entry.name.startsWith('.')) continue;
      out.push(...walk(root, child));
    } else out.push(child);
  }
  return out;
}

/**
 * Document kinds. `files` picks a kind's documents from a list of repo paths.
 * `budget` is a soft size limit in bytes that keeps each document cheap to load.
 */
export const KINDS = {
  decision: {
    files: (/** @type {string[]} */ all) => all.filter((f) => /^docs\/decisions\/\d{4}-[a-z0-9-]+\.md$/.test(f)),
    required: ['Status', 'Date', 'Scope', 'Summary'],
    enums: { Status: ['proposed', 'accepted', 'superseded', 'deprecated', 'rejected'] },
    budget: 6000,
  },
  journal: {
    files: (/** @type {string[]} */ all) => all.filter((f) => /^docs\/journal\/\d{4}-\d{2}-\d{2}-[a-z0-9-]+\.md$/.test(f)),
    required: ['Date', 'Scope', 'Summary'],
    enums: {},
    budget: 8000,
  },
  spec: {
    files: (/** @type {string[]} */ all) => all.filter((f) => /^docs\/specs\/[a-z0-9-]+-spec\.md$/.test(f)),
    required: ['Status', 'Updated', 'App', 'Summary'],
    enums: { Status: ['proposed', 'planned', 'in-progress', 'shipped', 'retired'] },
    budget: 12000,
  },
  plan: {
    files: (/** @type {string[]} */ all) => all.filter((f) => /^docs\/plans\/(master|active)\/[a-z0-9-]+\.md$/.test(f)),
    required: ['Status', 'Tier', 'Progress', 'Updated', 'Summary'],
    enums: { Status: ['draft', 'in-progress', 'blocked', 'completed'], Tier: ['master', 'feature'] },
    budget: 12000,
  },
  dossier: {
    files: (/** @type {string[]} */ all) => all.filter((f) => /^docs\/apps\/[a-z0-9-]+\/README\.md$/.test(f)),
    required: ['App', 'Updated', 'Summary'],
    enums: {},
    budget: 16000,
  },
};

/** Directories whose committed text must stay free of vendor code (journal, dossiers, ADRs, specs, plans). */
export const KNOWLEDGE_DIRS = ['docs/journal', 'docs/apps', 'docs/decisions', 'docs/specs', 'docs/plans'];

/** Strip backticks and surrounding space from a header value. */
export const plain = (/** @type {string | undefined} */ v) => (v ?? '').replace(/`/g, '').trim();

/** First word of a header value, e.g. "`in-progress` (since …)" → "in-progress". */
export const firstWord = (/** @type {string | undefined} */ v) => plain(v).split(/[\s,;|(]/)[0] ?? '';

/** Parse `# Title` and the `- **Key:** value` header bullets before the first `## ` heading. */
export function parseMeta(text) {
  let title = '';
  /** @type {Record<string, string>} */
  const meta = {};
  for (const line of text.split('\n')) {
    if (line.startsWith('## ')) break;
    if (!title && line.startsWith('# ')) {
      title = line.slice(2).trim();
      continue;
    }
    const m = line.match(/^- \*\*([A-Za-z][A-Za-z ()]*?):\*\*\s*(.*)$/);
    if (m && !(m[1] in meta)) meta[m[1]] = m[2].trim();
  }
  return { title, meta };
}

/** `Progress: X / Y` from a header or body line, or null. */
export function progressOf(text) {
  const m = text.match(/Progress:\**\s*`?(\d+)\s*\/\s*(\d+)/);
  return m ? { done: Number(m[1]), total: Number(m[2]) } : null;
}

/** Checked and total checkbox counts. */
export function checkboxes(text) {
  const done = (text.match(/^\s*- \[x\]/gim) ?? []).length;
  return { done, total: done + (text.match(/^\s*- \[ \]/gm) ?? []).length };
}

/**
 * @typedef {{ kind: keyof typeof KINDS, rel: string, name: string, title: string,
 *   meta: Record<string, string>, text: string }} Doc
 */

/** Collect every indexed document under docs/. @returns {Doc[]} */
export function collectDocs(root) {
  const all = walk(root, 'docs');
  /** @type {Doc[]} */
  const docs = [];
  for (const [kind, def] of Object.entries(KINDS)) {
    for (const rel of def.files(all).sort()) {
      const text = fs.readFileSync(path.join(root, rel), 'utf8');
      const { title, meta } = parseMeta(text);
      docs.push({ kind: /** @type {keyof typeof KINDS} */ (kind), rel, name: path.basename(rel), title, meta, text });
    }
  }
  return docs;
}

const cell = (/** @type {string | undefined} */ s = '') => s.replace(/\|/g, '\\|').replace(/\n/g, ' ').trim() || '—';
const link = (/** @type {string} */ label, /** @type {string} */ from, /** @type {string} */ to) =>
  `[${cell(label)}](${path.posix.relative(path.posix.dirname(from), to)})`;
const table = (/** @type {string[]} */ head, /** @type {string[][]} */ rows) =>
  [`| ${head.join(' | ')} |`, `|${head.map(() => '---').join('|')}|`, ...rows.map((r) => `| ${r.join(' | ')} |`)].join('\n');
const none = (/** @type {string} */ what) => `_No ${what} yet._`;

/**
 * Generated index sections: README path → markdown that goes between the index markers.
 * @param {Doc[]} docs
 * @returns {Record<string, string>}
 */
export function renderIndexes(docs) {
  const of = (/** @type {string} */ kind) => docs.filter((d) => d.kind === kind);
  /** @type {Record<string, string>} */
  const out = {};

  const adrFile = 'docs/decisions/README.md';
  const adrs = of('decision');
  out[adrFile] = adrs.length
    ? table(
        ['ADR', 'Status', 'Scope', 'Summary'],
        adrs.map((d) => [link(d.title, adrFile, d.rel), cell(firstWord(d.meta.Status)), cell(plain(d.meta.Scope)), cell(d.meta.Summary)]),
      )
    : none('decisions');

  const journalFile = 'docs/journal/README.md';
  const entries = of('journal').sort((a, b) => b.name.localeCompare(a.name));
  out[journalFile] = entries.length
    ? table(
        ['Date', 'Entry', 'Scope', 'Summary'],
        entries.map((d) => [cell(plain(d.meta.Date)), link(d.title, journalFile, d.rel), cell(plain(d.meta.Scope)), cell(d.meta.Summary)]),
      )
    : none('journal entries');

  const specFile = 'docs/specs/README.md';
  const specs = of('spec');
  out[specFile] = specs.length
    ? table(
        ['Spec', 'App', 'Status', 'Summary'],
        specs.map((d) => [link(d.title, specFile, d.rel), cell(plain(d.meta.App)), cell(firstWord(d.meta.Status)), cell(d.meta.Summary)]),
      )
    : none('specs');

  const planFile = 'docs/plans/README.md';
  const plans = of('plan');
  const planRows = (/** @type {string} */ tier) =>
    plans
      .filter((d) => firstWord(d.meta.Tier) === tier)
      .map((d) => {
        const p = progressOf(d.text);
        const row = [link(d.title, planFile, d.rel), cell(firstWord(d.meta.Status)), p ? `${p.done} / ${p.total}` : '—'];
        if (tier === 'feature') row.push(cell(plain(d.meta.Parent).replace(/^.*\/|\.md.*$/g, '')));
        row.push(cell(d.meta.Summary));
        return row;
      });
  const masters = planRows('master');
  const features = planRows('feature');
  out[planFile] = [
    '### Master plans',
    '',
    masters.length ? table(['Plan', 'Status', 'Progress', 'Summary'], masters) : none('master plans'),
    '',
    '### Feature plans',
    '',
    features.length ? table(['Plan', 'Status', 'Progress', 'Parent', 'Summary'], features) : none('feature plans'),
  ].join('\n');

  const appsFile = 'docs/apps/README.md';
  const dossiers = of('dossier');
  out[appsFile] = dossiers.length
    ? table(
        ['App', 'Package', 'Summary'],
        dossiers.map((d) => [link(d.title, appsFile, d.rel), cell(plain(d.meta.App)), cell(d.meta.Summary)]),
      )
    : none('app dossiers');

  return out;
}

export const INDEX_START = '<!-- index:start (generated by `npm run docs:index`; do not edit) -->';
export const INDEX_END = '<!-- index:end -->';

/** Replace the generated section of `text`, or return null when the markers are missing. */
export function applyIndex(text, body) {
  const start = text.indexOf(INDEX_START);
  const end = text.indexOf(INDEX_END);
  if (start < 0 || end < start) return null;
  return `${text.slice(0, start + INDEX_START.length)}\n${body}\n${text.slice(end)}`;
}
