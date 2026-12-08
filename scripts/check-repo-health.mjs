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
 *
 * Warnings (exit 0 unless --strict):
 *  - custom-block          `custom = {` fingerprint blocks (allowed only when unavoidable)
 *  - obfuscated-name       type descriptors that look obfuscated, e.g. "Lb3/k;" (opt out: `// not-obfuscated: <reason>`)
 *
 * CLI: node scripts/check-repo-health.mjs [--strict] [--root <dir>]
 */

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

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

/** Recursively list files under `rel` (repo-relative, forward slashes). */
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
  for (const f of walk(root, 'docs/plans/active').filter((p) => p.endsWith('.md'))) {
    const text = read(root, f);
    const done = (text.match(/^\s*- \[x\]/gim) ?? []).length;
    const total = done + (text.match(/^\s*- \[ \]/gm) ?? []).length;
    const m = text.match(/Progress:\**\s*`?(\d+)\s*\/\s*(\d+)/);
    if (!m) errors.push(`plan-progress: ${f} has no "Progress: X / Y" line`);
    else if (Number(m[1]) !== done || Number(m[2]) !== total) {
      errors.push(`plan-progress: ${f} says ${m[1]} / ${m[2]} but has ${done} / ${total} checked`);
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

  return { errors, warnings };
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
