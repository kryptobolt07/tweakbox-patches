// Tests for scripts/check-repo-health.mjs against synthetic fixture repos.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { DEFAULT_ROOT, globToRegExp, runChecks } from '../../scripts/check-repo-health.mjs';

const PATCH_DIR = 'patches/src/main/kotlin/app/demo/patches';

const GOOD_CONSTANTS = `
val COMPAT = Compatibility(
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

/** Build a minimal repo that passes every check, then apply `files` overrides (null deletes). */
function fixture(t, files = {}) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tweakbox-health-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));
  const base = {
    'docs/FEATURE-MAP.md': `| Demo | \`${PATCH_DIR}/**/*.kt\` |\n`,
    'docs/TODO.md': '- [ ] **T-001** one\n- [ ] **T-002** two\n',
    'docs/plans/README.md': '| [p.md](active/p.md) |\n',
    'docs/plans/active/p.md': '- **Progress:** `1 / 2`\n- [x] **A01** a\n- [ ] **A02** b\n',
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
    'docs/plans/active/p.md': '- **Progress:** `2 / 2`\n- [x] **A01** a\n- [ ] **A02** b\n',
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
