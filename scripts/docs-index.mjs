#!/usr/bin/env node
// @ts-check
/**
 * Regenerate the index tables in docs/{decisions,journal,specs,plans,apps}/README.md from each
 * document's header bullets (`npm run docs:index`). `npm run check` fails when they are stale.
 *
 * CLI: node scripts/docs-index.mjs [--root <dir>]
 */

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { applyIndex, collectDocs, renderIndexes } from './docs-lib.mjs';

const args = process.argv.slice(2);
const rootIdx = args.indexOf('--root');
const root = rootIdx >= 0 ? path.resolve(args[rootIdx + 1]) : path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

let failed = false;
for (const [rel, body] of Object.entries(renderIndexes(collectDocs(root)))) {
  const abs = path.join(root, rel);
  if (!fs.existsSync(abs)) {
    console.error(`missing ${rel}`);
    failed = true;
    continue;
  }
  const before = fs.readFileSync(abs, 'utf8');
  const after = applyIndex(before, body);
  if (after === null) {
    console.error(`${rel} has no index markers`);
    failed = true;
  } else if (after !== before) {
    fs.writeFileSync(abs, after);
    console.log(`updated ${rel}`);
  }
}
process.exit(failed ? 1 : 0);
