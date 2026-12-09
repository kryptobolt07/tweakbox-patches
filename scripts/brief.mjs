#!/usr/bin/env node
// @ts-check
/**
 * Single-call startup brief (<30 lines) replacing 5+ startup reads.
 *
 * Usage:
 *   node scripts/brief.mjs [feature] [--json] [--root <dir>]
 *
 * Prints: pinned APK version, local decompile status, active TODO item(s), spec path/status,
 * matching Kotlin anchors/hooks, and matching local research notes (including DEAD_END warnings).
 */

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { collectRepoAnchors } from './anchors.mjs';
import { compatibilityPins } from './check-repo-health.mjs';
import { childrenOf, collectDocs, firstWord, plain, specSourcePaths } from './docs-lib.mjs';

const DEFAULT_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

/** Check what local decompile folders exist under `analysis/<pkg>/<ver>/`. */
function decompileStatus(root, pkg, version) {
  if (!pkg) return { exists: false, dir: null, jadx: false, apktool: false, notes: [] };
  const baseDir = version ? path.join(root, 'analysis', pkg, version) : null;
  let chosenVer = version;
  let verDir = baseDir && fs.existsSync(baseDir) ? baseDir : null;
  if (!verDir) {
    const pkgDir = path.join(root, 'analysis', pkg);
    if (fs.existsSync(pkgDir) && fs.statSync(pkgDir).isDirectory()) {
      const vers = fs.readdirSync(pkgDir).filter((v) => fs.statSync(path.join(pkgDir, v)).isDirectory()).sort();
      if (vers.length) {
        chosenVer = vers.at(-1) ?? null;
        verDir = chosenVer ? path.join(pkgDir, chosenVer) : null;
      }
    }
  }
  if (!verDir || !chosenVer) return { exists: false, dir: `analysis/${pkg}/${version ?? '<version>'}`, jadx: false, apktool: false, notes: [] };
  const notesDir = path.join(verDir, 'notes');
  const notes = fs.existsSync(notesDir)
    ? fs
        .readdirSync(notesDir)
        .filter((f) => f.endsWith('.md'))
        .sort()
        .map((f) => `analysis/${pkg}/${chosenVer}/notes/${f}`)
    : [];
  return {
    exists: true,
    dir: `analysis/${pkg}/${chosenVer}`,
    version: chosenVer,
    jadx: fs.existsSync(path.join(verDir, 'jadx')),
    apktool: fs.existsSync(path.join(verDir, 'apktool')),
    notes,
  };
}

/** Extract `DEAD_END:` warnings from local note files. */
function collectDeadEnds(root, noteRels) {
  /** @type {Array<{ file: string, text: string }>} */
  const out = [];
  for (const rel of noteRels) {
    const abs = path.join(root, rel);
    if (!fs.existsSync(abs)) continue;
    for (const line of fs.readFileSync(abs, 'utf8').split('\n')) {
      const m = line.match(/DEAD_END:\s*(.+)/);
      if (m) out.push({ file: rel, text: m[1].trim() });
    }
  }
  return out;
}

/** Parse open TODO items from docs/TODO.md. */
function openTodos(root) {
  const todoPath = path.join(root, 'docs/TODO.md');
  if (!fs.existsSync(todoPath)) return [];
  const items = [];
  for (const line of fs.readFileSync(todoPath, 'utf8').split('\n')) {
    const m = line.match(/^\s*- \[ \]\s+\*\*(T-\d{3,})\*\*\s+(.*)$/);
    if (m) items.push({ id: m[1], text: m[2].trim() });
  }
  return items;
}

/**
 * Build a structured startup brief for a feature query (or the whole repo when query is empty).
 * @param {string} root
 * @param {string | null} query
 */
export function buildBrief(root, query = null) {
  const docs = collectDocs(root);
  const dossiers = docs.filter((d) => d.kind === 'dossier');
  const specs = docs.filter((d) => d.kind === 'spec');
  const { byConstant, byPackage } = compatibilityPins(root);
  const todos = openTodos(root);
  const q = (query ?? '').trim().toLowerCase();

  if (!q) {
    const apps = dossiers.map((d) => {
      const pkg = plain(d.meta.App);
      const constant = plain(d.meta.Compatibility).match(/\b[A-Z][A-Z0-9_]+\b/)?.[0];
      const pins = (constant && byConstant.get(constant)) || (pkg && byPackage.get(pkg)) || [];
      const ver = pins[0] ?? plain(d.meta.Verified) ?? null;
      return {
        name: d.title,
        dossier: d.rel,
        pkg,
        pins,
        verified: plain(d.meta.Verified) || null,
        decompile: decompileStatus(root, pkg, ver),
      };
    });
    return {
      mode: 'repo',
      apps,
      specs: specs.map((s) => ({ rel: s.rel, status: firstWord(s.meta.Status), title: s.title })),
      todos: todos.slice(0, 6),
    };
  }

  // Match spec by filename, title, or summary
  const spec =
    specs.find((s) => s.rel.toLowerCase().includes(q)) ||
    specs.find((s) => `${s.title} ${s.meta.Summary ?? ''}`.toLowerCase().includes(q)) ||
    null;

  // Match dossier by spec's App, or by query directly
  const dossier =
    (spec && dossiers.find((d) => plain(d.meta.App) === plain(spec.meta.App))) ||
    dossiers.find((d) => `${d.rel} ${d.title} ${d.meta.App ?? ''}`.toLowerCase().includes(q)) ||
    dossiers.find((d) => !/template/i.test(d.title)) ||
    dossiers[0] ||
    null;

  const pkg = plain(spec?.meta.App || dossier?.meta.App) || null;
  const constant = plain(spec?.meta.Compatibility || dossier?.meta.Compatibility).match(/\b[A-Z][A-Z0-9_]+\b/)?.[0] ?? null;
  const pins = (constant && byConstant.get(constant)) || (pkg && byPackage.get(pkg)) || [];
  const verified = plain(spec?.meta.Verified || dossier?.meta.Verified) || null;
  const targetVer = pins[0] ?? verified;
  const decompile = decompileStatus(root, pkg, targetVer);

  const tokens = q.split(/[\s_-]+/).filter((t) => t.length >= 2);
  const specBase = spec ? path.posix.basename(spec.rel, '.md').toLowerCase() : null;
  const exactTodos = todos.filter((t) => {
    const hay = `${t.id} ${t.text}`.toLowerCase();
    return (specBase && hay.includes(specBase)) || (tokens.length > 0 && tokens.every((tok) => hay.includes(tok)));
  });
  const matchingTodos = exactTodos.length
    ? exactTodos
    : todos.filter((t) => {
        const hay = `${t.id} ${t.text}`.toLowerCase();
        return tokens.some((tok) => hay.includes(tok));
      });

  const appSlug = dossier ? path.posix.basename(path.posix.dirname(dossier.rel)) : null;
  const repoAnchors = collectRepoAnchors(root, appSlug);
  const specSources = spec ? specSourcePaths(spec) : [];
  const matchingFingerprints = repoAnchors.fingerprints.filter((fp) => {
    if (specSources.some((s) => fp.file.startsWith(s) || path.posix.dirname(fp.file) === path.posix.dirname(s))) return true;
    return tokens.some((tok) => `${fp.file} ${fp.name} ${fp.role}`.toLowerCase().includes(tok));
  });
  const matchingHooks = repoAnchors.hooks.filter((h) =>
    matchingFingerprints.some((fp) => fp.name === h.fingerprint) || tokens.some((tok) => `${h.file} ${h.fingerprint}`.toLowerCase().includes(tok)),
  );

  const matchingNotes = decompile.notes.filter((n) => tokens.some((tok) => n.toLowerCase().includes(tok)));
  const notesToShow = matchingNotes.length ? matchingNotes : decompile.notes;
  const deadEnds = collectDeadEnds(root, notesToShow);

  return {
    mode: 'feature',
    query,
    app: dossier?.title ?? null,
    package: pkg,
    dossier: dossier?.rel ?? null,
    pins,
    verified,
    decompile,
    spec: spec
      ? {
          rel: spec.rel,
          status: firstWord(spec.meta.Status),
          parts: childrenOf(docs, spec.rel).map((p) => p.rel),
          summary: spec.meta.Summary ?? '',
        }
      : null,
    todos: matchingTodos.slice(0, 3),
    fingerprints: matchingFingerprints.slice(0, 6),
    hooks: matchingHooks.slice(0, 6),
    notes: notesToShow.slice(0, 5),
    deadEnds: deadEnds.slice(0, 4),
  };
}

/** Render a compact <30-line plain-text brief. @param {ReturnType<typeof buildBrief>} b */
export function formatBrief(b) {
  const lines = [];
  if (b.mode === 'repo') {
    lines.push('TWEAKBOX BRIEF (repo)');
    for (const a of b.apps) {
      const pinStr = a.pins.length ? `pin ${a.pins.join(',')}` : a.verified ? `verified ${a.verified}` : 'unpinned';
      const dec = a.decompile.exists
        ? `decompiled (${a.decompile.dir}: ${[a.decompile.jadx && 'jadx', a.decompile.apktool && 'apktool'].filter(Boolean).join('+') || 'empty'}, ${a.decompile.notes.length} note(s))`
        : 'not decompiled';
      lines.push(`  app: ${a.name} (${a.pkg}) · ${pinStr} · ${dec} · ${a.dossier}`);
    }
    lines.push(`Specs (${b.specs.length}):`);
    for (const s of b.specs.slice(0, 8)) {
      lines.push(`  [${s.status}] ${s.rel}`);
    }
    lines.push(`Top TODOs (${b.todos.length}):`);
    for (const t of b.todos.slice(0, 5)) {
      const short = t.text.length > 100 ? `${t.text.slice(0, 97)}...` : t.text;
      lines.push(`  ${t.id} ${short}`);
    }
    lines.push('Next: npm run brief -- <feature> | scripts/patch-apk.sh <apk>');
    return lines.join('\n');
  }

  lines.push(`BRIEF: ${b.query}`);
  const verStr = b.pins.length ? `pinned ${b.pins.join(', ')}` : b.verified ? `verified ${b.verified} (not pinned on main)` : 'unpinned';
  lines.push(`App:       ${b.app ?? 'unknown'} (${b.package ?? '—'}) · ${verStr} · ${b.dossier ?? '—'}`);
  const dec = b.decompile.exists
    ? `YES (${b.decompile.dir}: ${[b.decompile.jadx && 'jadx', b.decompile.apktool && 'apktool'].filter(Boolean).join('+') || 'dir only'})`
    : `NO (run scripts/decompile.sh <apk> -> ${b.decompile.dir ?? 'analysis/<pkg>/<ver>'})`;
  lines.push(`Decompile: ${dec}`);
  lines.push(
    `Spec:      ${b.spec ? `${b.spec.rel} [${b.spec.status}]${b.spec.parts.length ? ` (+${b.spec.parts.length} parts)` : ''}` : 'none (create docs/specs/<app>-<feature>.md)'}`,
  );
  if (b.todos.length) {
    for (const t of b.todos) {
      const short = t.text.length > 110 ? `${t.text.slice(0, 107)}...` : t.text;
      lines.push(`TODO:      ${t.id} ${short}`);
    }
  } else {
    lines.push('TODO:      none matched in docs/TODO.md');
  }
  if (b.fingerprints.length) {
    lines.push(`Anchors:   ${b.fingerprints.map((f) => `${f.name} (${f.file}:${f.line})`).join(', ')}`);
  } else {
    lines.push('Anchors:   none in Kotlin yet');
  }
  if (b.hooks.length) {
    lines.push(`Hooks:     ${b.hooks.map((h) => `${h.fingerprint} -> ${h.extensionCalls.join('|') || 'inline'}`).join(', ')}`);
  }
  lines.push(`Notes:     ${b.notes.length ? b.notes.join(', ') : `none (scaffold: npm run analysis:note -- ${b.package ?? '<pkg>'} ${b.pins[0] ?? b.verified ?? '<ver>'} <topic>)`}`);
  for (const d of b.deadEnds) {
    lines.push(`DEAD_END:  [${path.posix.basename(d.file)}] ${d.text}`);
  }
  lines.push(
    `Loop:      npm run apk:slice -- ${b.package ?? '<pkg>'} ${b.pins[0] ?? b.verified ?? '<ver>'} <target> | scripts/patch-apk.sh <apk>`,
  );
  return lines.join('\n');
}

function main() {
  const args = process.argv.slice(2);
  const asJson = args.includes('--json');
  const rootIdx = args.indexOf('--root');
  const root = rootIdx >= 0 ? path.resolve(args[rootIdx + 1]) : DEFAULT_ROOT;
  const pos = [];
  for (let i = 0; i < args.length; i++) {
    if (args[i] === '--json') continue;
    if (args[i] === '--root') {
      i++;
      continue;
    }
    pos.push(args[i]);
  }
  const res = buildBrief(root, pos.join(' ') || null);
  console.log(asJson ? JSON.stringify(res, null, 2) : formatBrief(res));
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main();
