#!/usr/bin/env node
// @ts-check
/**
 * Fast, zero-dependency repository health checks for Tweakbox Patches (`npm run check`).
 *
 * Errors (exit 1):
 *  1. feature-map          every repo path (or glob) in docs/FEATURE-MAP.md exists
 *  2. feature-map-coverage every patch .kt and extension .java source is listed in docs/FEATURE-MAP.md
 *  3. plan-progress        docs/plans/active/*.md `Progress: X / Y` matches its checkboxes and the plan is indexed
 *  4. todo-ids             T-NNN ids in docs/TODO.md are unique
 *  5. forbidden-files      no APKs, bundles, .mpp files, signing keys or decompiled analysis/ files are tracked
 *  6. ignore-sync          .aiignore and .claudeignore are identical
 *  7. compat-pins          every Compatibility(...) pins at least one exact AppTarget version
 *  8. fail-silent          no matchOrNull()/methodOrNull-style lookups in patches (opt out: `// fail-silent: <reason>`)
 *  9. patch-description    patch descriptions end with a period
 * 10. doc-meta             ADRs, journal entries, specs, plans and app dossiers carry valid header bullets
 * 11. doc-index            generated index tables are current (fix: `npm run docs:index`)
 * 12. doc-links            relative markdown links in docs/ and AGENTS.md resolve
 * 13. vendor-code          no decompiled code, smali or obfuscated descriptors in committed knowledge docs
 * 14. spec-coverage        every app with patch sources has a spec in docs/FEATURE-MAP.md; in-progress and
 *                          shipped specs are mapped and their patch paths exist
 * 15. spec-targets         a shipped spec names every version its Compatibility pins (warning while in-progress)
 * 16. plan-tiers           feature plan parents exist; master plan items match their child plans' state
 *
 * Warnings (exit 0 unless --strict):
 *  - custom-block          `custom = {` fingerprint blocks (allowed only when unavoidable)
 *  - obfuscated-name       type descriptors that look obfuscated, e.g. "Lb3/k;" (opt out: `// not-obfuscated: <reason>`)
 *  - spec-freshness        a spec's patch or extension sources were committed after its `Updated` date
 *  - doc-budget            a document is over its size budget (keeps agent context small)
 *
 * CLI: node scripts/check-repo-health.mjs [--strict] [--root <dir>]
 */

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { applyIndex, checkboxes, collectDocs, firstWord, KINDS, KNOWLEDGE_DIRS, plain, progressOf, renderIndexes, walk } from './docs-lib.mjs';

export { walk };

export const DEFAULT_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

const PATCH_SRC = 'patches/src/main/kotlin';
const EXTENSIONS = 'extensions';
const FORBIDDEN_TRACKED = [
  /\.(apk|apkm|xapk|apks|mpp)$/i,
  /(^|\/)morphe-signing\.key$/,
  /^analysis\/(?!README\.md$)/,
  /^artifacts\//,
];

/** @param {string} root @param {string} rel */
const read = (root, rel) => fs.readFileSync(path.join(root, rel), 'utf8');
/** @param {string} root @param {string} rel */
const exists = (root, rel) => fs.existsSync(path.join(root, rel));

/** Convert a FEATURE-MAP glob (`*` within a segment, `**` across segments) to a RegExp. */
export function globToRegExp(glob) {
  let re = '';
  for (let i = 0; i < glob.length; i++) {
    const c = glob[i];
    if (c === '*' && glob[i + 1] === '*') {
      re += glob[i + 2] === '/' ? '(?:.*/)?' : '.*';
      i += glob[i + 2] === '/' ? 2 : 1;
    } else if (c === '*') re += '[^/]*';
    else re += c.replace(/[.+?^${}()|[\]\\]/g, '\\$&');
  }
  return new RegExp(`^${re}$`);
}

/** Repo paths quoted in backticks in a markdown file (anything that looks like a path to a file or dir). */
export function backtickedPaths(markdown) {
  const paths = new Set();
  for (const [, p] of markdown.matchAll(/`([^`\s]+)`/g)) {
    if (/^(patches|extensions|docs|scripts|tests|\.github|\.claude|gradle)\//.test(p) || /^[\w.-]+\.(md|kts|json|toml|mjs)$/.test(p)) {
      if (!p.includes('<')) paths.add(p.replace(/\/$/, ''));
    }
  }
  return [...paths];
}

/** @param {string} root @returns {string[]} */
function sourceFiles(root) {
  const patches = walk(root, PATCH_SRC).filter((f) => f.endsWith('.kt'));
  const ext = walk(root, EXTENSIONS).filter((f) => /\/src\/main\/java\/.*\.(java|kt)$/.test(f));
  return [...patches, ...ext];
}

/** Find the balanced-paren argument text after each `name(` occurrence. */
export function callBlocks(text, name) {
  const blocks = [];
  const re = new RegExp(`\\b${name}\\s*\\(`, 'g');
  for (let m = re.exec(text); m; m = re.exec(text)) {
    let depth = 1;
    let i = m.index + m[0].length;
    let inStr = false;
    for (; i < text.length && depth > 0; i++) {
      const c = text[i];
      if (c === '"' && text[i - 1] !== '\\') inStr = !inStr;
      else if (!inStr && c === '(') depth++;
      else if (!inStr && c === ')') depth--;
    }
    blocks.push({ index: m.index, body: text.slice(m.index + m[0].length, i - 1) });
  }
  return blocks;
}

const lineOf = (text, index) => text.slice(0, index).split('\n').length;

/** True when `line` (1-based) or the line before carries `// <tag>: <reason>`. */
function optedOut(lines, line, tag) {
  const re = new RegExp(`//\\s*${tag}:\\s*\\S`);
  return re.test(lines[line - 1] ?? '') || re.test(lines[line - 2] ?? '');
}

/**
 * Run every check.
 * @param {string} root
 * @param {{ trackedFiles?: string[] }} [opts]
 * @returns {{ errors: string[], warnings: string[] }}
 */
export function runChecks(root = DEFAULT_ROOT, opts = {}) {
  /** @type {string[]} */ const errors = [];
  /** @type {string[]} */ const warnings = [];

  // 1-2. Feature map
  if (!exists(root, 'docs/FEATURE-MAP.md')) errors.push('feature-map: docs/FEATURE-MAP.md is missing');
  else {
    const map = read(root, 'docs/FEATURE-MAP.md');
    const listed = backtickedPaths(map);
    const globs = listed.filter((p) => p.includes('*')).map(globToRegExp);
    const all = [...walk(root, PATCH_SRC), ...walk(root, EXTENSIONS), ...walk(root, 'docs'), ...walk(root, 'scripts')];
    for (const p of listed) {
      if (p.includes('*')) {
        if (!all.some((f) => globToRegExp(p).test(f))) errors.push(`feature-map: glob \`${p}\` matches no file`);
      } else if (!exists(root, p)) errors.push(`feature-map: \`${p}\` does not exist`);
    }
    for (const f of sourceFiles(root)) {
      if (!listed.includes(f) && !globs.some((g) => g.test(f))) {
        errors.push(`feature-map-coverage: ${f} is not listed in docs/FEATURE-MAP.md`);
      }
    }
  }

  // 3. Plan progress
  const indexText = exists(root, 'docs/plans/README.md') ? read(root, 'docs/plans/README.md') : '';
  const planFiles = [...walk(root, 'docs/plans/master'), ...walk(root, 'docs/plans/active')].filter((p) => p.endsWith('.md'));
  for (const f of planFiles) {
    const text = read(root, f);
    const { done, total } = checkboxes(text);
    const p = progressOf(text);
    if (!p) errors.push(`plan-progress: ${f} has no "Progress: X / Y" line`);
    else if (p.done !== done || p.total !== total) {
      errors.push(`plan-progress: ${f} says ${p.done} / ${p.total} but has ${done} / ${total} checked`);
    }
    if (!indexText.includes(path.basename(f))) errors.push(`plan-progress: ${f} is not listed in docs/plans/README.md`);
  }

  // 4. TODO ids
  if (exists(root, 'docs/TODO.md')) {
    const seen = new Set();
    for (const [, id] of read(root, 'docs/TODO.md').matchAll(/\*\*(T-\d{3,})\*\*/g)) {
      if (seen.has(id)) errors.push(`todo-ids: ${id} is used more than once in docs/TODO.md`);
      seen.add(id);
    }
  }

  // 5. Forbidden tracked files
  let tracked = opts.trackedFiles;
  if (!tracked) {
    try {
      tracked = execFileSync('git', ['ls-files'], { cwd: root, encoding: 'utf8' }).split('\n').filter(Boolean);
    } catch {
      tracked = [];
    }
  }
  for (const f of tracked) {
    if (FORBIDDEN_TRACKED.some((re) => re.test(f))) errors.push(`forbidden-files: ${f} must not be committed`);
  }

  // 6. Ignore files in sync
  if (exists(root, '.aiignore') || exists(root, '.claudeignore')) {
    const a = exists(root, '.aiignore') ? read(root, '.aiignore') : null;
    const c = exists(root, '.claudeignore') ? read(root, '.claudeignore') : null;
    if (a !== c) errors.push('ignore-sync: .aiignore and .claudeignore differ (keep them identical)');
  }

  // 7-9 and warnings: patch sources
  for (const f of walk(root, PATCH_SRC).filter((p) => p.endsWith('.kt'))) {
    const text = read(root, f);
    const lines = text.split('\n');

    for (const { index, body } of callBlocks(text, 'Compatibility')) {
      if (!/\bpackageName\s*=/.test(body)) continue; // not a Morphe Compatibility declaration
      const pinned = callBlocks(body, 'AppTarget').some((t) => /\bversion\s*=\s*"[^"]+"/.test(t.body));
      if (!pinned) errors.push(`compat-pins: ${f}:${lineOf(text, index)} has no AppTarget with an exact tested version`);
    }

    const failSilent = /\b(?:match|matchAll|singleMatch|matchMethod|matchAllInClass)OrNull\s*\(|\.(?:method|classDef|originalMethod|originalClassDef|instructionMatches|stringMatches)OrNull\b/g;
    for (const m of text.matchAll(failSilent)) {
      const line = lineOf(text, m.index ?? 0);
      if (!optedOut(lines, line, 'fail-silent')) {
        errors.push(`fail-silent: ${f}:${line} uses ${m[0].trim()} (assume fingerprints match; gate by version instead)`);
      }
    }

    for (const { index, body } of callBlocks(text, 'patch')) {
      const d = body.match(/\bdescription\s*=\s*"((?:[^"\\]|\\.)*)"/);
      if (d && !/[.!?]$/.test(d[1].trim())) {
        errors.push(`patch-description: ${f}:${lineOf(text, index)} description should end with a period: "${d[1]}"`);
      }
    }

    for (const m of text.matchAll(/\bcustom\s*=\s*\{/g)) {
      warnings.push(`custom-block: ${f}:${lineOf(text, m.index ?? 0)} uses a custom = { } block; prefer instruction filters`);
    }

    for (const m of text.matchAll(/"(L(?:[A-Za-z0-9$_]+\/)*[A-Za-z0-9$_]+;)"/g)) {
      const segments = m[1].slice(1, -1).split('/');
      const looksObfuscated = segments.length > 1 && segments.every((s) => s.length <= 2);
      const line = lineOf(text, m.index ?? 0);
      if (looksObfuscated && !optedOut(lines, line, 'not-obfuscated')) {
        warnings.push(`obfuscated-name: ${f}:${line} "${m[1]}" looks obfuscated; match it as "L" and anchor on strings or literals`);
      }
    }
  }

  checkKnowledgeBase(root, errors, warnings);
  return { errors, warnings };
}

const DATE = /^\d{4}-\d{2}-\d{2}$/;
const today = () => new Date().toISOString().slice(0, 10);

/** Vendor material that must never reach committed knowledge docs (docs/guides may show patch smali). */
const VENDOR_CODE = [
  { re: /^\s*```\s*(smali|java)\b/im, what: 'a smali or Java code block (record the role and anchors in prose)' },
  { re: /^\s*(invoke-(virtual|static|direct|interface|super)|iget-object|iput-object|move-result|\.method\s)/m, what: 'smali instructions' },
  { re: /\bdefpackage\b/, what: "jadx's default package (an obfuscated location)" },
  { re: /jadx\/sources\//, what: 'a path into decompiled sources' },
  { re: /\bL(?:[a-z0-9]{1,3}\/)+[A-Za-z0-9$]{1,3};/, what: 'an obfuscated type descriptor' },
];

/** Pinned AppTarget versions per Compatibility constant name, from every patch source. */
function compatibilityPins(root) {
  /** @type {Map<string, string[]>} */
  const pins = new Map();
  for (const f of walk(root, PATCH_SRC).filter((p) => p.endsWith('.kt'))) {
    const text = read(root, f);
    for (const { index, body } of callBlocks(text, 'Compatibility')) {
      const name = text.slice(0, index).match(/val\s+(\w+)\s*=\s*$/)?.[1];
      if (!name || !/\bpackageName\s*=/.test(body)) continue;
      const versions = callBlocks(body, 'AppTarget')
        .map((t) => t.body.match(/\bversion\s*=\s*"([^"]+)"/)?.[1])
        .filter((v) => typeof v === 'string');
      pins.set(name, /** @type {string[]} */ (versions));
    }
  }
  return pins;
}

/** Latest commit (ISO time and day) touching `paths`, or null outside git or for uncommitted paths. */
function lastCommit(root, paths) {
  try {
    const out = execFileSync('git', ['log', '-1', '--format=%cI %cs', '--', ...paths], {
      cwd: root,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
    if (!out) return null;
    const [time, day] = out.split(' ');
    return { time: Date.parse(time), day };
  } catch {
    return null;
  }
}

/**
 * Checks 10-16: the docs knowledge base (docs/README.md).
 * @param {string} root @param {string[]} errors @param {string[]} warnings
 */
function checkKnowledgeBase(root, errors, warnings) {
  const docs = collectDocs(root);

  // 10. Header metadata
  const adrNumbers = new Set(docs.filter((d) => d.kind === 'decision').map((d) => d.name.slice(0, 4)));
  for (const d of docs) {
    const def = KINDS[d.kind];
    if (!d.title) errors.push(`doc-meta: ${d.rel} has no "# Title" line`);
    for (const key of def.required) {
      if (!plain(d.meta[key])) errors.push(`doc-meta: ${d.rel} is missing "- **${key}:**"`);
    }
    for (const [key, allowed] of Object.entries(/** @type {Record<string, string[]>} */ (def.enums))) {
      const v = firstWord(d.meta[key]);
      if (v && !allowed.includes(v)) errors.push(`doc-meta: ${d.rel} ${key} "${v}" is not one of ${allowed.join(', ')}`);
    }
    for (const key of ['Date', 'Updated']) {
      const v = plain(d.meta[key]);
      if (!v) continue;
      if (!DATE.test(v)) errors.push(`doc-meta: ${d.rel} ${key} "${v}" is not YYYY-MM-DD`);
      else if (v > today()) errors.push(`doc-meta: ${d.rel} ${key} ${v} is in the future`);
    }
    if ((d.meta.Summary ?? '').length > 220) errors.push(`doc-meta: ${d.rel} Summary is over 220 characters (it is copied into the index)`);
    if (d.kind === 'journal' && plain(d.meta.Date) !== d.name.slice(0, 10)) {
      errors.push(`doc-meta: ${d.rel} Date does not match its file name`);
    }
    if (d.kind === 'decision') {
      if (!d.title.startsWith(`${d.name.slice(0, 4)}. `)) errors.push(`doc-meta: ${d.rel} title must start with "${d.name.slice(0, 4)}. "`);
      if (firstWord(d.meta.Status) === 'superseded') {
        const by = plain(d.meta['Superseded by']).match(/\d{4}/)?.[0];
        if (!by || !adrNumbers.has(by)) errors.push(`doc-meta: ${d.rel} is superseded but "Superseded by" names no existing ADR`);
      }
    }
    if (d.text.length > def.budget) {
      warnings.push(`doc-budget: ${d.rel} is ${d.text.length} bytes (budget ${def.budget}); split it or move history to the journal`);
    }
  }
  if (exists(root, 'docs/TODO.md') && read(root, 'docs/TODO.md').split('\n').length > 120) {
    warnings.push('doc-budget: docs/TODO.md is over 120 lines; prune done items or promote clusters to a plan');
  }

  // 11. Generated indexes
  for (const [rel, body] of Object.entries(renderIndexes(docs))) {
    if (!exists(root, rel)) {
      // A folder that does not exist yet needs no index; an existing one does.
      if (exists(root, path.dirname(rel))) errors.push(`doc-index: ${rel} is missing`);
      continue;
    }
    const current = read(root, rel);
    const next = applyIndex(current, body);
    if (next === null) errors.push(`doc-index: ${rel} has no index markers`);
    else if (next !== current) errors.push(`doc-index: ${rel} is out of date (run npm run docs:index)`);
  }

  // 12. Relative links
  const linked = [...walk(root, 'docs').filter((f) => f.endsWith('.md') && !f.startsWith('docs/templates/')), 'AGENTS.md'];
  for (const f of linked.filter((p) => exists(root, p))) {
    const text = read(root, f).replace(/```[\s\S]*?```/g, '').replace(/`[^`\n]*`/g, '');
    for (const [, target] of text.matchAll(/\]\(([^)\s]+)\)/g)) {
      if (/^(https?:|mailto:|#)/.test(target)) continue;
      const rel = path.posix.normalize(path.posix.join(path.posix.dirname(f), target.split('#')[0]));
      if (!exists(root, rel)) errors.push(`doc-links: ${f} links to ${target}, which does not exist`);
    }
  }

  // 13. Vendor code in knowledge docs
  for (const f of KNOWLEDGE_DIRS.flatMap((dir) => walk(root, dir)).filter((p) => p.endsWith('.md'))) {
    const text = read(root, f);
    for (const { re, what } of VENDOR_CODE) {
      const m = text.match(re);
      if (m) errors.push(`vendor-code: ${f}:${lineOf(text, m.index ?? 0)} contains ${what}; keep it in analysis/`);
    }
  }

  // 14. Spec coverage
  const map = exists(root, 'docs/FEATURE-MAP.md') ? read(root, 'docs/FEATURE-MAP.md') : '';
  for (const row of map.split('\n').filter((l) => l.startsWith('| **'))) {
    const cells = row.split('|').map((c) => c.trim());
    const [, app, , sources, , specs] = cells;
    if (/`patches\//.test(sources ?? '') && !/`docs\/specs\//.test(specs ?? '') && !/template/i.test(app ?? '')) {
      errors.push(`spec-coverage: ${app} has patch sources but no spec in docs/FEATURE-MAP.md`);
    }
  }
  const pins = compatibilityPins(root);
  for (const d of docs.filter((x) => x.kind === 'spec')) {
    const status = firstWord(d.meta.Status);
    if (status !== 'in-progress' && status !== 'shipped') continue;
    if (!map.includes(d.rel)) errors.push(`spec-coverage: ${d.rel} is ${status} but not listed in docs/FEATURE-MAP.md`);
    const sourcePaths = [d.meta['Patch(es)'], d.meta.Patch, d.meta.Extension]
      .flatMap((v) => [...(v ?? '').matchAll(/`((?:patches|extensions)\/[^`]+)`/g)].map((m) => m[1].replace(/\/$/, '')));
    if (!sourcePaths.length) errors.push(`spec-coverage: ${d.rel} is ${status} but its Patch(es) field names no source path`);
    for (const p of sourcePaths) if (!exists(root, p)) errors.push(`spec-coverage: ${d.rel} names \`${p}\`, which does not exist`);

    // 15. Pinned versions named in the spec
    const constant = plain(d.meta.Compatibility).match(/\b[A-Z][A-Z0-9_]+\b/)?.[0];
    if (!constant) errors.push(`spec-targets: ${d.rel} is ${status} but has no "- **Compatibility:**" constant`);
    else if (!pins.has(constant)) errors.push(`spec-targets: ${d.rel} names ${constant}, which is not a Compatibility constant`);
    else {
      for (const v of pins.get(constant) ?? []) {
        if (d.text.includes(v)) continue;
        const msg = `spec-targets: ${d.rel} does not mention ${v}, pinned in ${constant} (record its verification)`;
        (status === 'shipped' ? errors : warnings).push(msg);
      }
    }

    // Freshness: sources committed after the spec's Updated day and after the spec's own last commit.
    const src = sourcePaths.filter((p) => exists(root, p));
    const srcCommit = src.length ? lastCommit(root, src) : null;
    const specCommit = lastCommit(root, [d.rel]);
    const updated = plain(d.meta.Updated);
    if (srcCommit && specCommit && srcCommit.time > specCommit.time && srcCommit.day > updated) {
      warnings.push(`spec-freshness: ${d.rel} (Updated ${updated}) is older than its sources (committed ${srcCommit.day}); review and bump Updated`);
    }
  }

  // 16. Plan tiers
  for (const d of docs.filter((x) => x.kind === 'plan')) {
    const tier = firstWord(d.meta.Tier);
    const inMaster = d.rel.startsWith('docs/plans/master/');
    if (tier && (tier === 'master') !== inMaster) errors.push(`plan-tiers: ${d.rel} has Tier ${tier} but lives in ${path.dirname(d.rel)}`);
    const parent = d.meta.Parent?.match(/\]\(([^)]+)\)|`([^`]+)`/);
    const parentPath = parent && (parent[1] ? path.posix.join(path.posix.dirname(d.rel), parent[1]) : parent[2]);
    if (parentPath && !exists(root, path.posix.normalize(parentPath))) errors.push(`plan-tiers: ${d.rel} Parent ${parentPath} does not exist`);
    if (tier !== 'master') continue;
    for (const line of d.text.split('\n')) {
      const m = line.match(/^\s*- \[( |x)\].*?\]\((\.\.\/(active|archive)\/[^)#]+)\)/i);
      if (!m) continue;
      const target = path.posix.normalize(path.posix.join(path.posix.dirname(d.rel), m[2]));
      const checked = m[1].toLowerCase() === 'x';
      if (m[3] === 'archive' && !checked) errors.push(`plan-tiers: ${d.rel} links archived ${target} but its item is unchecked`);
      if (m[3] === 'active' && checked) errors.push(`plan-tiers: ${d.rel} checks off ${target}, which is still active`);
      if (m[3] === 'active' && !exists(root, target) && exists(root, target.replace('/active/', '/archive/'))) {
        errors.push(`plan-tiers: ${d.rel} links ${target}, which moved to the archive; update the link and check the item`);
      }
    }
  }
}

function main() {
  const args = process.argv.slice(2);
  const strict = args.includes('--strict');
  const rootIdx = args.indexOf('--root');
  const root = rootIdx >= 0 ? path.resolve(args[rootIdx + 1]) : DEFAULT_ROOT;
  const { errors, warnings } = runChecks(root);
  for (const w of warnings) console.warn(`warn  ${w}`);
  for (const e of errors) console.error(`error ${e}`);
  const failed = errors.length > 0 || (strict && warnings.length > 0);
  console.log(
    failed
      ? `repo health: ${errors.length} error(s), ${warnings.length} warning(s)`
      : `repo health: ok${warnings.length ? ` (${warnings.length} warning(s))` : ''}`,
  );
  process.exit(failed ? 1 : 0);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main();
