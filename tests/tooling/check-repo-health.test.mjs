// Tests for scripts/check-repo-health.mjs against synthetic fixture repos.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { DEFAULT_ROOT, globToRegExp, runChecks } from '../../scripts/check-repo-health.mjs';
import { applyIndex, collectDocs, INDEX_END, INDEX_START, renderIndexes } from '../../scripts/docs-lib.mjs';

const PATCH_DIR = 'patches/src/main/kotlin/app/demo/patches';

const GOOD_CONSTANTS = `
val COMPATIBILITY_DEMO = Compatibility(
    name = "Demo",
    packageName = "com.demo",
    targets = listOf(AppTarget(version = "1.2.3"), AppTarget(version = null, isExperimental = true))
)
`;

const GOOD_PATCH = `
val demoPatch = patch(
    name = "Hide thing",
    description = "Hides the thing.",
) {
    execute { ThingFingerprint.method.addInstruction(0, "nop") }
}
`;

const INDEX = `${INDEX_START}\n${INDEX_END}\n`;
const PLAN = (progress, body, extra = '') =>
  `# P\n\n- **Status:** \`in-progress\`\n- **Tier:** \`feature\`\n- **Progress:** \`${progress}\`\n- **Updated:** \`2026-01-01\`\n- **Summary:** A plan.\n${extra}\n## Tasks\n\n${body}`;
const ADR = (n, status = 'accepted', extra = '') =>
  `# ${n}. Use a thing\n\n- **Status:** \`${status}\`\n- **Date:** \`2026-01-01\`\n- **Scope:** \`repo\`\n- **Summary:** We use a thing.\n${extra}\n## Context\n\nBecause.\n`;
const SPEC = (status, extra = '') =>
  `# Demo — Thing Spec\n\n- **Status:** \`${status}\`\n- **Updated:** \`2026-01-01\`\n- **App:** \`com.demo\`\n- **Summary:** Hides the thing.\n- **Patch(es):** Hide thing (\`${PATCH_DIR}/demo/DemoPatch.kt\`)\n- **Compatibility:** \`COMPATIBILITY_DEMO\`\n${extra}\n## Summary\n\nIt hides the thing.\n`;

/** Regenerate every index whose README exists and has markers, as `npm run docs:index` does. */
function reindex(root) {
  for (const [rel, body] of Object.entries(renderIndexes(collectDocs(root)))) {
    const abs = path.join(root, rel);
    if (!fs.existsSync(abs)) continue;
    const next = applyIndex(fs.readFileSync(abs, 'utf8'), body);
    if (next !== null) fs.writeFileSync(abs, next);
  }
}

/** Build a minimal repo that passes every check, then apply `files` overrides (null deletes). */
function fixture(t, files = {}, { index = true } = {}) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tweakbox-health-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));
  const base = {
    'docs/FEATURE-MAP.md': `| Demo | \`${PATCH_DIR}/**/*.kt\` |\n`,
    'docs/TODO.md': '- [ ] **T-001** one\n- [ ] **T-002** two\n',
    'docs/plans/README.md': `# Plans\n\n${INDEX}`,
    'docs/plans/active/p.md': PLAN('1 / 2', '- [x] **A01** a\n- [ ] **A02** b\n'),
    '.aiignore': 'analysis/\n',
    '.claudeignore': 'analysis/\n',
    [`${PATCH_DIR}/shared/Constants.kt`]: GOOD_CONSTANTS,
    [`${PATCH_DIR}/demo/DemoPatch.kt`]: GOOD_PATCH,
  };
  for (const [rel, content] of Object.entries({ ...base, ...files })) {
    if (content === null) continue;
    fs.mkdirSync(path.dirname(path.join(root, rel)), { recursive: true });
    fs.writeFileSync(path.join(root, rel), content);
  }
  if (index) reindex(root);
  return root;
}

const check = (root, trackedFiles = []) => runChecks(root, { trackedFiles });
const has = (list, prefix) => list.some((m) => m.startsWith(prefix));

test('a clean fixture passes with no errors or warnings', (t) => {
  assert.deepEqual(check(fixture(t)), { errors: [], warnings: [] });
});

test('this repository passes its own checks', () => {
  const { errors } = runChecks(DEFAULT_ROOT);
  assert.deepEqual(errors, []);
});

test('globToRegExp handles * within a segment and ** across segments', () => {
  assert.ok(globToRegExp('a/**/*.kt').test('a/b/c/D.kt'));
  assert.ok(globToRegExp('a/**/*.kt').test('a/D.kt'));
  assert.ok(!globToRegExp('a/*.kt').test('a/b/D.kt'));
});

test('feature map: missing paths and unlisted sources fail', (t) => {
  const root = fixture(t, { 'docs/FEATURE-MAP.md': '`patches/src/main/kotlin/app/demo/patches/gone/Gone.kt`\n' });
  const { errors } = check(root);
  assert.ok(has(errors, 'feature-map: `patches/src/main/kotlin/app/demo/patches/gone/Gone.kt` does not exist'));
  assert.ok(errors.filter((e) => e.startsWith('feature-map-coverage:')).length === 2);
});

test('plan progress must match checkboxes and be indexed', (t) => {
  const root = fixture(t, {
    'docs/plans/active/p.md': PLAN('2 / 2', '- [x] **A01** a\n- [ ] **A02** b\n'),
    'docs/plans/README.md': 'empty\n',
  });
  const { errors } = check(root);
  assert.ok(has(errors, 'plan-progress: docs/plans/active/p.md says 2 / 2 but has 1 / 2'));
  assert.ok(has(errors, 'plan-progress: docs/plans/active/p.md is not listed'));
});

test('duplicate TODO ids fail', (t) => {
  const { errors } = check(fixture(t, { 'docs/TODO.md': '**T-001** a\n**T-001** b\n' }));
  assert.ok(has(errors, 'todo-ids: T-001'));
});

test('APKs, bundles, signing keys and analysis files must not be tracked', (t) => {
  const tracked = ['app.apk', 'x/y.apkm', 'patches.mpp', 'morphe-signing.key', 'analysis/app/jadx/A.java', 'analysis/README.md'];
  const { errors } = check(fixture(t), tracked);
  assert.equal(errors.filter((e) => e.startsWith('forbidden-files:')).length, 5);
  assert.ok(!errors.some((e) => e.includes('analysis/README.md')));
});

test('ignore files must stay identical', (t) => {
  const { errors } = check(fixture(t, { '.claudeignore': 'other\n' }));
  assert.ok(has(errors, 'ignore-sync:'));
});

test('Compatibility needs a pinned AppTarget version', (t) => {
  const constants = 'val C = Compatibility(\n  packageName = "com.demo",\n  targets = listOf(AppTarget(version = null, isExperimental = true))\n)\n';
  const { errors } = check(fixture(t, { [`${PATCH_DIR}/shared/Constants.kt`]: constants }));
  assert.ok(has(errors, 'compat-pins:'));
});

test('fail-silent lookups fail unless opted out with a reason', (t) => {
  const bad = `${GOOD_PATCH}\nval a = ThingFingerprint.matchOrNull()\nval b = ThingFingerprint.methodOrNull\n// fail-silent: removed in 2.0, gated by versionCheck\nval c = OtherFingerprint.matchOrNull()\n`;
  const { errors } = check(fixture(t, { [`${PATCH_DIR}/demo/DemoPatch.kt`]: bad }));
  assert.equal(errors.filter((e) => e.startsWith('fail-silent:')).length, 2);
});

test('patch descriptions must end with a period', (t) => {
  const bad = GOOD_PATCH.replace('Hides the thing.', 'Hides the thing');
  const { errors } = check(fixture(t, { [`${PATCH_DIR}/demo/DemoPatch.kt`]: bad }));
  assert.ok(has(errors, 'patch-description:'));
});

test('custom blocks and obfuscated-looking descriptors are warnings, not errors', (t) => {
  const src = `${GOOD_PATCH}\nobject F : Fingerprint(definingClass = "Lb3/k;", custom = { m, c -> true })\n// not-obfuscated: real package\nval ok = "Lio/ab;"\nval fine = "Lcom/demo/Thing;"\n`;
  const { errors, warnings } = check(fixture(t, { [`${PATCH_DIR}/demo/DemoPatch.kt`]: src }));
  assert.deepEqual(errors, []);
  assert.equal(warnings.filter((w) => w.startsWith('custom-block:')).length, 1);
  assert.equal(warnings.filter((w) => w.startsWith('obfuscated-name:')).length, 1);
});

test('doc metadata: required bullets, enums, dates and summaries', (t) => {
  const root = fixture(t, {
    'docs/decisions/README.md': INDEX,
    'docs/decisions/0001-a.md': ADR('0001', 'maybe'),
    'docs/decisions/0002-b.md': ADR('0002', 'superseded'),
    'docs/decisions/0003-c.md': ADR('0003').replace('- **Summary:** We use a thing.\n', ''),
    'docs/journal/README.md': INDEX,
    'docs/journal/2026-01-02-x.md': '# X\n\n- **Date:** `2026-01-03`\n- **Scope:** `repo`\n- **Summary:** s\n',
    'docs/journal/2026-01-04-y.md': '# Y\n\n- **Date:** `2999-01-01`\n- **Scope:** `repo`\n- **Summary:** s\n',
  });
  const { errors } = check(root);
  assert.ok(has(errors, 'doc-meta: docs/decisions/0001-a.md Status "maybe"'));
  assert.ok(has(errors, 'doc-meta: docs/decisions/0002-b.md is superseded'));
  assert.ok(has(errors, 'doc-meta: docs/decisions/0003-c.md is missing "- **Summary:**"'));
  assert.ok(has(errors, 'doc-meta: docs/journal/2026-01-02-x.md Date does not match'));
  assert.ok(has(errors, 'doc-meta: docs/journal/2026-01-04-y.md Date 2999-01-01 is in the future'));
});

test('superseded ADRs must name an existing successor', (t) => {
  const root = fixture(t, {
    'docs/decisions/README.md': INDEX,
    'docs/decisions/0001-a.md': ADR('0001', 'superseded', '- **Superseded by:** [0002](0002-b.md)\n'),
    'docs/decisions/0002-b.md': ADR('0002'),
  });
  assert.deepEqual(check(root).errors, []);
});

test('doc indexes must be regenerated after a change', (t) => {
  const root = fixture(t, { 'docs/decisions/README.md': INDEX, 'docs/decisions/0001-a.md': ADR('0001') }, { index: false });
  assert.ok(has(check(root).errors, 'doc-index: docs/decisions/README.md is out of date'));
  reindex(root);
  assert.deepEqual(check(root).errors, []);
  assert.match(fs.readFileSync(path.join(root, 'docs/decisions/README.md'), 'utf8'), /\[0001\. Use a thing\]\(0001-a\.md\)/);
});

test('relative links in docs must resolve', (t) => {
  const root = fixture(t, { 'docs/guides/g.md': '[ok](../TODO.md) [bad](missing.md) [web](https://x.y) `[code](nope.md)`\n' });
  const { errors } = check(root);
  assert.equal(errors.filter((e) => e.startsWith('doc-links:')).length, 1);
  assert.ok(has(errors, 'doc-links: docs/guides/g.md links to missing.md'));
});

test('knowledge docs must not contain vendor code; guides may show smali', (t) => {
  const root = fixture(t, {
    'docs/journal/README.md': INDEX,
    'docs/journal/2026-01-01-x.md': '# X\n\n- **Date:** `2026-01-01`\n- **Scope:** `repo`\n- **Summary:** s\n\n## Findings\n\n```smali\ninvoke-virtual {p0}, La/b;->c()V\n```\n',
    'docs/apps/README.md': INDEX,
    'docs/apps/demo/README.md': '# Demo\n\n- **App:** `com.demo`\n- **Updated:** `2026-01-01`\n- **Summary:** s\n\n## Architecture\n\nThe ad check lives in `Lab/cd;` under defpackage.\n',
    'docs/guides/hooks.md': '```smali\ninvoke-static {}, Lapp/X;->y()V\n```\n',
  });
  const vendor = check(root).errors.filter((e) => e.startsWith('vendor-code:'));
  assert.ok(vendor.some((e) => e.includes('docs/journal/2026-01-01-x.md') && e.includes('code block')));
  assert.ok(vendor.some((e) => e.includes('docs/apps/demo/README.md') && e.includes('descriptor')));
  assert.ok(vendor.some((e) => e.includes('docs/apps/demo/README.md') && e.includes('default package')));
  assert.ok(!vendor.some((e) => e.includes('docs/guides/')));
});

test('spec coverage: patched apps need a spec, active specs need mapping and real paths', (t) => {
  const row = (specs) => `| **Demo** (\`com.demo\`) | Hide thing | \`${PATCH_DIR}/**/*.kt\` | — | ${specs} | x |\n`;
  const noSpec = fixture(t, { 'docs/FEATURE-MAP.md': row('—') });
  assert.ok(has(check(noSpec).errors, 'spec-coverage: **Demo**'));

  const unmapped = fixture(t, {
    'docs/FEATURE-MAP.md': row('—').replace('**Demo**', '**Demo (template)**'),
    'docs/specs/README.md': INDEX,
    'docs/specs/demo-thing-spec.md': SPEC('in-progress').replace('demo/DemoPatch.kt', 'demo/Gone.kt'),
  });
  const { errors } = check(unmapped);
  assert.ok(has(errors, 'spec-coverage: docs/specs/demo-thing-spec.md is in-progress but not listed'));
  assert.ok(has(errors, 'spec-coverage: docs/specs/demo-thing-spec.md names'));

  const proposed = fixture(t, { 'docs/specs/README.md': INDEX, 'docs/specs/demo-thing-spec.md': SPEC('proposed') });
  assert.deepEqual(check(proposed).errors, []);
});

test('spec targets: shipped specs must name every pinned version', (t) => {
  const files = (status, body = '') => ({
    'docs/FEATURE-MAP.md': `| **Demo** | x | \`${PATCH_DIR}/**/*.kt\` | — | \`docs/specs/demo-thing-spec.md\` | x |\n`,
    'docs/specs/README.md': INDEX,
    'docs/specs/demo-thing-spec.md': SPEC(status) + body,
  });
  assert.ok(has(check(fixture(t, files('shipped'))).errors, 'spec-targets: docs/specs/demo-thing-spec.md does not mention 1.2.3'));
  const inProgress = check(fixture(t, files('in-progress')));
  assert.deepEqual(inProgress.errors, []);
  assert.ok(has(inProgress.warnings, 'spec-targets:'));
  assert.deepEqual(check(fixture(t, files('shipped', '\nValidated on 1.2.3.\n'))).errors, []);
});

test('plan tiers: master items follow child plans; parents must exist', (t) => {
  const master = (lines) => PLAN(`0 / ${lines.length}`, lines.join('\n')).replace('`feature`', '`master`');
  const root = fixture(t, {
    'docs/plans/master/m.md': master(['- [ ] **W01** [done](../archive/old.md)', '- [x] **W02** [running](../active/p.md)']).replace('`0 / 2`', '`1 / 2`'),
    'docs/plans/archive/old.md': 'done\n',
    'docs/plans/active/p.md': PLAN('1 / 2', '- [x] **A01** a\n- [ ] **A02** b\n', '- **Parent:** [m](../master/nope.md)\n'),
    'docs/plans/active/q.md': PLAN('0 / 0', '', '').replace('`feature`', '`master`'),
  });
  const errors = check(root).errors.filter((e) => e.startsWith('plan-tiers:'));
  assert.ok(errors.some((e) => e.includes('links archived')));
  assert.ok(errors.some((e) => e.includes('checks off')));
  assert.ok(errors.some((e) => e.includes('Parent')));
  assert.ok(errors.some((e) => e.includes('q.md has Tier master')));
});
