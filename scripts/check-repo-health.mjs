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
 * 10. doc-meta             ADRs, journal entries, specs, plans, dossiers and child parts carry valid header bullets
 * 11. doc-budget           every document stays within its size budget (split via `Parent:` instead of compressing)
 * 12. doc-index            generated README index tables and hub `parts` tables are current (`npm run docs:index`)
 * 13. doc-hierarchy        child parts point to valid hubs, hubs list their children, no orphan split folders
 * 14. doc-links            relative markdown links AND `#heading-slug` anchors in docs/ and AGENTS.md resolve
 * 15. vendor-code          no decompiled code, smali or obfuscated descriptors in committed knowledge docs
 * 16. journal-corrections  `Corrects:` and `Corrected by:` journal headers are valid and bidirectional
 * 17. spec-coverage        every app with patch sources has a spec in docs/FEATURE-MAP.md; active specs are mapped
 * 18. spec-targets         a shipped spec (hub + parts) names every version its Compatibility pins
 * 19. spec-code-sync       active specs with Kotlin fingerprints carry up-to-date `<!-- code-ref:start -->` blocks
 * 20. plan-tiers           feature plan parents exist; master plan items match their child plans' state
 *
 * Warnings (exit 0 unless --strict):
 *  - custom-block          `custom = {` fingerprint blocks (allowed only when unavoidable)
 *  - obfuscated-name       type descriptors that look obfuscated, e.g. "Lb3/k;" (opt out: `// not-obfuscated: <reason>`)
 *  - spec-freshness        a spec's patch or extension sources were committed after its `Updated` date
 *  - fact-freshness        `@v<ver>` tags or `Verified:` headers lag behind the app's pinned Compatibility targets
 *
 * CLI: node scripts/check-repo-health.mjs [--strict] [--root <dir>]
 */

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { extractCodeRef, renderCodeRefMarkdown, resolveKotlinSources } from './anchors-lib.mjs';
import {
  applyCodeRef,
  applyIndex,
  applyParts,
  checkboxes,
  childrenOf,
  CODE_REF_START,
  collectDocs,
  firstWord,
  headingSlugs,
  KINDS,
  KNOWLEDGE_DIRS,
  PARTS_START,
  plain,
  progressOf,
  renderIndexes,
  renderPartIndexes,
  resolveHeaderLinks,
  resolveParentPath,
  specSourcePaths,
  versionTags,
  walk,
} from './docs-lib.mjs';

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
    const all = [
      ...walk(root, PATCH_SRC),
      ...walk(root, EXTENSIONS),
      ...walk(root, 'docs'),
      ...walk(root, 'scripts'),
      ...walk(root, 'tests'),
    ];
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
      tracked = execFileSync('git', ['ls-files'], { cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] })
        .split('\n')
        .filter(Boolean);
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
      if (!/\bpackageName\s*=/.test(body)) continue;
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
  { re: /\bL[A-Za-z0-9_$/]+;->[A-Za-z0-9_$<>]+/, what: 'a smali member reference' },
  { re: /\bdefpackage\b/, what: "jadx's default package (an obfuscated location)" },
  { re: /jadx\/sources\//, what: 'a path into decompiled sources' },
  { re: /apktool\/smali(?:_classes\d+)?\//, what: 'a path into apktool smali output' },
  { re: /\bL(?:[a-z0-9]{1,3}\/)+[A-Za-z0-9$]{1,3};/, what: 'an obfuscated type descriptor' },
  { re: /^\s*(?:public|private|protected)\s+(?:static\s+)?(?:final\s+)?(?:class|interface|enum)\s+[A-Z]/m, what: 'a Java class declaration' },
];

/**
 * Pinned AppTarget versions indexed both by Compatibility constant name and by packageName.
 * @param {string} root
 */
export function compatibilityPins(root) {
  /** @type {Map<string, string[]>} */
  const byConstant = new Map();
  /** @type {Map<string, Set<string>>} */
  const byPackageSet = new Map();
  for (const f of walk(root, PATCH_SRC).filter((p) => p.endsWith('.kt'))) {
    const text = read(root, f);
    for (const { index, body } of callBlocks(text, 'Compatibility')) {
      const name = text.slice(0, index).match(/val\s+(\w+)\s*=\s*$/)?.[1];
      const pkg = body.match(/\bpackageName\s*=\s*"([^"]+)"/)?.[1];
      if (!name || !pkg) continue;
      const versions = /** @type {string[]} */ (
        callBlocks(body, 'AppTarget')
          .map((t) => t.body.match(/\bversion\s*=\s*"([^"]+)"/)?.[1])
          .filter((v) => typeof v === 'string')
      );
      byConstant.set(name, versions);
      if (!byPackageSet.has(pkg)) byPackageSet.set(pkg, new Set());
      for (const v of versions) byPackageSet.get(pkg)?.add(v);
    }
  }
  /** @type {Map<string, string[]>} */
  const byPackage = new Map([...byPackageSet.entries()].map(([k, s]) => [k, [...s]]));
  return { byConstant, byPackage };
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
 * Checks 10-20: the docs knowledge base (docs/README.md).
 * @param {string} root @param {string[]} errors @param {string[]} warnings
 */
function checkKnowledgeBase(root, errors, warnings) {
  const docs = collectDocs(root);
  const byRel = new Map(docs.map((d) => [d.rel, d]));

  // 10-11. Header metadata and hard size budgets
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
      const advice =
        d.kind === 'dossier' || d.kind === 'dossierPart' || d.kind === 'spec' || d.kind === 'specPart'
          ? 'split a topic into a child doc with "- **Parent:** [README](README.md)" instead of compressing detail'
          : 'split into a follow-up or link instead of repeating';
      errors.push(`doc-budget: ${d.rel} is ${d.text.length} bytes (budget ${def.budget}); ${advice}`);
    }
  }
  if (exists(root, 'docs/TODO.md') && read(root, 'docs/TODO.md').split('\n').length > 120) {
    errors.push('doc-budget: docs/TODO.md is over 120 lines; prune done items or promote clusters to a plan');
  }

  // 12. Generated top-level README indexes and hub parts tables
  for (const [rel, body] of Object.entries(renderIndexes(docs))) {
    if (!exists(root, rel)) {
      if (exists(root, path.dirname(rel))) errors.push(`doc-index: ${rel} is missing`);
      continue;
    }
    const current = read(root, rel);
    const next = applyIndex(current, body);
    if (next === null) errors.push(`doc-index: ${rel} has no index markers`);
    else if (next !== current) errors.push(`doc-index: ${rel} is out of date (run npm run docs:index)`);
  }

  for (const [rel, body] of Object.entries(renderPartIndexes(docs))) {
    const current = read(root, rel);
    if (!current.includes(PARTS_START)) continue;
    const next = applyParts(current, body);
    if (next === null) errors.push(`doc-index: ${rel} has malformed parts markers`);
    else if (next !== current) errors.push(`doc-index: ${rel} parts table is out of date (run npm run docs:index)`);
  }

  // 13. Parent-child document hierarchy (split dossiers & split specs)
  for (const d of docs.filter((x) => x.kind === 'specPart' || x.kind === 'dossierPart')) {
    const parentRel = resolveParentPath(d);
    const expectedKind = d.kind === 'specPart' ? 'spec' : 'dossier';
    const expectedParent = `${path.posix.dirname(d.rel)}/README.md`;
    if (!parentRel) {
      errors.push(`doc-hierarchy: ${d.rel} must link its hub in "- **Parent:**" (expected ${expectedParent})`);
      continue;
    }
    const parentDoc = byRel.get(parentRel);
    if (!parentDoc || parentDoc.kind !== expectedKind) {
      errors.push(`doc-hierarchy: ${d.rel} Parent ${parentRel} is not an existing ${expectedKind} hub`);
      continue;
    }
    if (parentRel !== expectedParent) {
      errors.push(`doc-hierarchy: ${d.rel} Parent ${parentRel} should point to ${expectedParent}`);
    }
    if (!parentDoc.text.includes(PARTS_START) && !parentDoc.text.includes(d.name)) {
      errors.push(`doc-hierarchy: hub ${parentDoc.rel} does not list child part ${d.name} (link it or add <!-- parts:start --> markers)`);
    }
  }
  // Reject orphaned spec subfolders missing a README.md hub
  for (const f of walk(root, 'docs/specs').filter((p) => /^docs\/specs\/[a-z0-9-]+\/[^/]+\.md$/.test(p))) {
    const hub = `${path.posix.dirname(f)}/README.md`;
    if (!exists(root, hub)) errors.push(`doc-hierarchy: ${f} has no split-spec hub at ${hub}`);
  }

  // 14. Relative links AND #heading-slug anchors
  /** @type {Map<string, Set<string>>} */
  const slugCache = new Map();
  /** @param {string} rel */
  const slugsFor = (rel) => {
    let s = slugCache.get(rel);
    if (!s) {
      s = headingSlugs(read(root, rel));
      slugCache.set(rel, s);
    }
    return s;
  };
  const linked = [...walk(root, 'docs').filter((f) => f.endsWith('.md') && !f.startsWith('docs/templates/')), 'AGENTS.md'];
  for (const f of linked.filter((p) => exists(root, p))) {
    const text = read(root, f).replace(/```[\s\S]*?```/g, '').replace(/`[^`\n]*`/g, '');
    for (const [, target] of text.matchAll(/\]\(([^)\s]+)\)/g)) {
      if (/^(https?:|mailto:)/.test(target)) continue;
      const [filePart, hashPart] = target.split('#');
      const rel = filePart ? path.posix.normalize(path.posix.join(path.posix.dirname(f), filePart)) : f;
      if (!exists(root, rel)) {
        errors.push(`doc-links: ${f} links to ${target}, which does not exist`);
        continue;
      }
      if (hashPart && rel.endsWith('.md')) {
        const slugs = slugsFor(rel);
        if (!slugs.has(decodeURIComponent(hashPart).toLowerCase())) {
          errors.push(`doc-links: ${f} links to ${target}, whose heading #${hashPart} does not exist`);
        }
      }
    }
  }

  // 15. Vendor code in knowledge docs
  for (const f of KNOWLEDGE_DIRS.flatMap((dir) => walk(root, dir)).filter((p) => p.endsWith('.md'))) {
    const text = read(root, f);
    for (const { re, what } of VENDOR_CODE) {
      const m = text.match(re);
      if (m) errors.push(`vendor-code: ${f}:${lineOf(text, m.index ?? 0)} contains ${what}; keep it in analysis/`);
    }
  }

  // 16. Bidirectional journal corrections (`Corrects:` <-> `Corrected by:`)
  for (const j of docs.filter((x) => x.kind === 'journal')) {
    for (const targetRel of resolveHeaderLinks(j.rel, j.meta.Corrects)) {
      const target = byRel.get(targetRel);
      if (!target || target.kind !== 'journal') {
        errors.push(`journal-corrections: ${j.rel} Corrects ${targetRel}, which is not an existing journal entry`);
      } else if (!resolveHeaderLinks(target.rel, target.meta['Corrected by']).includes(j.rel)) {
        errors.push(`journal-corrections: ${j.rel} Corrects ${target.rel}, but ${target.rel} lacks "- **Corrected by:**" pointing back`);
      }
    }
    for (const targetRel of resolveHeaderLinks(j.rel, j.meta['Corrected by'])) {
      const target = byRel.get(targetRel);
      if (!target || target.kind !== 'journal') {
        errors.push(`journal-corrections: ${j.rel} Corrected by ${targetRel}, which is not an existing journal entry`);
      } else if (!resolveHeaderLinks(target.rel, target.meta.Corrects).includes(j.rel)) {
        errors.push(`journal-corrections: ${j.rel} is Corrected by ${target.rel}, but ${target.rel} lacks "- **Corrects:**" pointing back`);
      }
    }
  }

  // 17-19. Spec coverage, targets, code-ref sync, and freshness (aggregated across split-spec parts)
  const map = exists(root, 'docs/FEATURE-MAP.md') ? read(root, 'docs/FEATURE-MAP.md') : '';
  for (const row of map.split('\n').filter((l) => l.startsWith('| **'))) {
    const cells = row.split('|').map((c) => c.trim());
    const [, app, , sources, , specs] = cells;
    if (/`patches\//.test(sources ?? '') && !/`docs\/specs\//.test(specs ?? '') && !/template/i.test(app ?? '')) {
      errors.push(`spec-coverage: ${app} has patch sources but no spec in docs/FEATURE-MAP.md`);
    }
  }
  const { byConstant: pins, byPackage: pinsByPackage } = compatibilityPins(root);
  for (const d of docs.filter((x) => x.kind === 'spec')) {
    const status = firstWord(d.meta.Status);
    const members = [d, ...childrenOf(docs, d.rel)];
    const sourcePaths = specSourcePaths(d);

    // Check any code-ref blocks present on specs of any status
    const ktFiles = resolveKotlinSources(root, sourcePaths);
    const codeRefData = ktFiles.length ? extractCodeRef(root, ktFiles) : { fingerprints: [], hooks: [] };
    const expectedCodeRef = ktFiles.length ? renderCodeRefMarkdown(codeRefData) : '_No Kotlin patch sources linked yet._';
    const membersWithCodeRef = members.filter((m) => m.text.includes(CODE_REF_START));
    for (const m of membersWithCodeRef) {
      const next = applyCodeRef(m.text, expectedCodeRef);
      if (next === null) errors.push(`spec-code-sync: ${m.rel} has malformed code-ref markers`);
      else if (next !== m.text) errors.push(`spec-code-sync: ${m.rel} code-ref block is out of date with Kotlin sources (run npm run docs:index)`);
    }

    if (status !== 'in-progress' && status !== 'shipped') continue;

    const specFolder = d.rel.endsWith('/README.md') ? `${path.posix.dirname(d.rel)}/` : null;
    if (!map.includes(d.rel) && !(specFolder && map.includes(specFolder))) {
      errors.push(`spec-coverage: ${d.rel} is ${status} but not listed in docs/FEATURE-MAP.md`);
    }
    if (!sourcePaths.length) errors.push(`spec-coverage: ${d.rel} is ${status} but its Patch(es) field names no source path`);
    for (const p of sourcePaths) if (!exists(root, p)) errors.push(`spec-coverage: ${d.rel} names \`${p}\`, which does not exist`);

    if (codeRefData.fingerprints.length > 0 && membersWithCodeRef.length === 0) {
      errors.push(
        `spec-code-sync: ${d.rel} links Kotlin fingerprints (${codeRefData.fingerprints.map((f) => f.name).join(', ')}) but has no <!-- code-ref:start --> block (add markers and run npm run docs:index)`,
      );
    }

    // 18. Pinned versions named in the spec (hub or any child part)
    const combinedText = members.map((m) => m.text).join('\n');
    const constant = plain(d.meta.Compatibility).match(/\b[A-Z][A-Z0-9_]+\b/)?.[0];
    if (!constant) errors.push(`spec-targets: ${d.rel} is ${status} but has no "- **Compatibility:**" constant`);
    else if (!pins.has(constant)) errors.push(`spec-targets: ${d.rel} names ${constant}, which is not a Compatibility constant`);
    else {
      for (const v of pins.get(constant) ?? []) {
        if (combinedText.includes(v)) continue;
        const msg = `spec-targets: ${d.rel} does not mention ${v}, pinned in ${constant} (record its verification)`;
        (status === 'shipped' ? errors : warnings).push(msg);
      }
    }

    // Spec freshness against source commits (considering hub + child parts)
    const src = sourcePaths.filter((p) => exists(root, p));
    const srcCommit = src.length ? lastCommit(root, src) : null;
    const specCommit = lastCommit(root, members.map((m) => m.rel));
    const latestUpdated = members
      .map((m) => plain(m.meta.Updated))
      .filter(Boolean)
      .sort()
      .at(-1) ?? '';
    if (srcCommit && specCommit && srcCommit.time > specCommit.time && srcCommit.day > latestUpdated) {
      warnings.push(`spec-freshness: ${d.rel} (Updated ${latestUpdated}) is older than its sources (committed ${srcCommit.day}); review and bump Updated`);
    }
  }

  // Fact freshness: warn when @v<ver> tags or Verified: headers lag behind pinned Compatibility targets
  for (const d of docs.filter((x) => ['dossier', 'dossierPart', 'spec', 'specPart'].includes(x.kind))) {
    const parent = d.kind === 'dossierPart' || d.kind === 'specPart' ? byRel.get(resolveParentPath(d) ?? '') : null;
    const constant = plain(d.meta.Compatibility || parent?.meta.Compatibility).match(/\b[A-Z][A-Z0-9_]+\b/)?.[0];
    const pkg = plain(d.meta.App || parent?.meta.App);
    const pinned = (constant && pins.get(constant)) || (pkg && pinsByPackage.get(pkg)) || null;
    if (!pinned || !pinned.length) continue;

    const verified = plain(d.meta.Verified);
    if (verified && !pinned.includes(verified)) {
      warnings.push(`fact-freshness: ${d.rel} Verified ${verified} is not in current pinned targets (${pinned.join(', ')})`);
    }
    const seenStale = new Set();
    for (const tag of versionTags(d.text)) {
      if (pinned.includes(tag.version) || seenStale.has(tag.version)) continue;
      seenStale.add(tag.version);
      warnings.push(`fact-freshness: ${d.rel}:${tag.line} @v${tag.version} is not in current pinned targets (${pinned.join(', ')})`);
    }
  }

  // 20. Plan tiers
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
