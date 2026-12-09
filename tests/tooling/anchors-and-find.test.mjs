// Tests for Kotlin anchor extraction, decompile anchor checking, docs:find, and local note scaffolding.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { extractFingerprintsFromKotlin, extractHooksFromKotlin, renderCodeRefMarkdown } from '../../scripts/anchors-lib.mjs';
import { checkAnchorsInVersion, collectRepoAnchors, extractLocalNoteAnchors } from '../../scripts/anchors.mjs';
import { DEFAULT_ROOT } from '../../scripts/check-repo-health.mjs';
import { searchKnowledgeBase } from '../../scripts/docs-find.mjs';
import { createLocalNote } from '../../scripts/local-note.mjs';

test('extracts fingerprints, KDoc role, anchors, and extension hooks from Kotlin', () => {
  const fpSrc = `
/** Matches the timeline listener update callback. */
object TimelineListenerFingerprint : Fingerprint(
    definingClass = "Lcom/example/Timeline;",
    returnType = "V",
    filters = listOf(
        string("onTimelineUpdated: size : "),
        literal(0x1234),
        resourceLiteral("string", "search_hint"),
        methodCall(definingClass = "Ljava/util/List;", name = "size"),
    )
)
`;
  const patchSrc = `
private const val EXTENSION_CLASS = "Lapp/tweakbox/extension/demo/ChatSearchPatch;"
val searchPatch = patch(name = "Search chat", description = "Searches chat.") {
    execute {
        TimelineListenerFingerprint.method.addInstructions(0, """
            invoke-static {p1}, \$EXTENSION_CLASS->onTimeline(Ljava/util/List;)V
        """)
    }
}
`;
  const fps = extractFingerprintsFromKotlin('patches/demo/Fingerprints.kt', fpSrc);
  assert.equal(fps.length, 1);
  assert.equal(fps[0].name, 'TimelineListenerFingerprint');
  assert.equal(fps[0].role, 'Matches the timeline listener update callback.');
  assert.ok(fps[0].anchors.some((a) => a.kind === 'string' && a.value === 'onTimelineUpdated: size : '));
  assert.ok(fps[0].anchors.some((a) => a.kind === 'literal' && a.value === '0x1234'));
  assert.ok(fps[0].anchors.some((a) => a.kind === 'resource' && a.value === 'string/search_hint'));
  assert.ok(fps[0].anchors.some((a) => a.kind === 'methodCall' && a.value === 'Ljava/util/List;->size'));

  const hooks = extractHooksFromKotlin('patches/demo/SearchPatch.kt', patchSrc);
  assert.equal(hooks.length, 1);
  assert.equal(hooks[0].fingerprint, 'TimelineListenerFingerprint');
  assert.deepEqual(hooks[0].extensionCalls, ['ChatSearchPatch.onTimeline(Ljava/util/List;)V']);

  const md = renderCodeRefMarkdown({ fingerprints: fps, hooks });
  assert.match(md, /TimelineListenerFingerprint/);
  assert.match(md, /string\("onTimelineUpdated: size : "\)/);
  assert.match(md, /ChatSearchPatch\.onTimeline/);
});

test('extracts real example patch fingerprints and hooks from this repository', () => {
  const { fingerprints, hooks } = collectRepoAnchors(DEFAULT_ROOT);
  assert.ok(fingerprints.some((f) => f.name === 'AdLoaderFingerprint'));
  assert.ok(hooks.some((h) => h.fingerprint === 'AdLoaderFingerprint' && h.extensionCalls.includes('ExamplePatch.showAds()Z')));
});

test('anchors check counts unique, multiple, and missing anchors across apktool smali, public.xml, and local notes', (t) => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tweakbox-anchors-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));

  const v1 = path.join(root, 'analysis/com.demo/1.0.0');
  fs.mkdirSync(path.join(v1, 'apktool/smali/a'), { recursive: true });
  fs.mkdirSync(path.join(v1, 'apktool/res/values'), { recursive: true });
  fs.mkdirSync(path.join(v1, 'notes'), { recursive: true });

  fs.writeFileSync(
    path.join(v1, 'apktool/smali/a/B.smali'),
    'const-string v0, "unique_anchor"\nconst-string v1, "dup_anchor"\nconst-string v2, "dup_anchor"\nconst/16 v3, 0x539\n',
  );
  fs.writeFileSync(
    path.join(v1, 'apktool/res/values/public.xml'),
    '<resources><public type="string" name="chat_search_hint" id="0x7f130001" /></resources>\n',
  );
  fs.writeFileSync(
    path.join(v1, 'notes/chat.md'),
    '# Chat\n\n## Anchors\n\n| Role | Anchor | Kind | Count | Notes |\n|---|---|---|---|---|\n| Search hint | `string/chat_search_hint` | `resource` | — | |\n| Gone string | `missing_anchor` | `string` | — | |\n',
  );

  const noteAnchors = extractLocalNoteAnchors(v1);
  assert.equal(noteAnchors.length, 2);

  const res = checkAnchorsInVersion(v1, [
    { source: 'Fingerprints.kt:1', name: 'UniqueFp', kind: 'string', value: 'unique_anchor' },
    { source: 'Fingerprints.kt:2', name: 'DupFp', kind: 'string', value: 'dup_anchor' },
    { source: 'Fingerprints.kt:3', name: 'LitFp', kind: 'literal', value: '1337' },
    ...noteAnchors,
  ]);
  assert.equal(res.corpusKind, 'apktool-smali');
  const byName = new Map(res.results.map((r) => [r.name, r]));
  assert.equal(byName.get('UniqueFp')?.status, 'unique');
  assert.equal(byName.get('DupFp')?.status, 'multiple');
  assert.equal(byName.get('DupFp')?.count, 2);
  assert.equal(byName.get('LitFp')?.status, 'unique');
  assert.equal(byName.get('Search hint')?.status, 'unique');
  assert.equal(byName.get('Gone string')?.status, 'missing');
});

test('local-note scaffolding creates structured notes and refuses accidental overwrite', (t) => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tweakbox-note-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));

  const rel = createLocalNote(root, 'com.demo', '2026.49.0', 'chat-stack');
  assert.equal(rel, 'analysis/com.demo/2026.49.0/notes/chat-stack.md');
  const text = fs.readFileSync(path.join(root, rel), 'utf8');
  assert.match(text, /\[note:chat-stack\]/);
  assert.match(text, /## Anchors/);

  assert.throws(() => createLocalNote(root, 'com.demo', '2026.49.0', 'chat-stack'), /already exists/);
  assert.doesNotThrow(() => createLocalNote(root, 'com.demo', '2026.49.0', 'chat-stack', { force: true }));
});

test('docs:find searches committed docs, Kotlin anchors, stale @v tags, [note:] pointers, and --local notes', (t) => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tweakbox-find-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));

  const write = (rel, body) => {
    fs.mkdirSync(path.dirname(path.join(root, rel)), { recursive: true });
    fs.writeFileSync(path.join(root, rel), body);
  };
  write(
    'patches/src/main/kotlin/app/demo/patches/shared/Constants.kt',
    'val COMPATIBILITY_DEMO = Compatibility(name = "Demo", packageName = "com.demo", targets = listOf(AppTarget(version = "2.0.0")))\n',
  );
  write(
    'docs/apps/demo/README.md',
    '# Demo\n\n- **App:** `com.demo`\n- **Updated:** `2026-01-01`\n- **Verified:** `1.0.0`\n- **Summary:** Demo.\n\n## Chat\n\nTimeline listener uses Room DB @v1.0.0 [note:chat-stack].\n',
  );
  createLocalNote(root, 'com.demo', '2.0.0', 'chat-stack');
  fs.appendFileSync(path.join(root, 'analysis/com.demo/2.0.0/notes/chat-stack.md'), '\n- Secret local clue: room_cursor_v3\n');

  const q = searchKnowledgeBase(root, { query: 'timeline listener' });
  assert.equal(q.hits.length, 1);
  assert.equal(q.hits[0].heading, 'Chat');

  const stale = searchKnowledgeBase(root, { stale: true });
  assert.equal(stale.hits.length, 2); // Verified 1.0.0 + @v1.0.0

  const notes = searchKnowledgeBase(root, { notes: true });
  assert.equal(notes.hits.length, 1);
  assert.deepEqual(notes.hits[0].localFiles, ['analysis/com.demo/2.0.0/notes/chat-stack.md']);

  const localHits = searchKnowledgeBase(root, { query: 'room_cursor_v3', local: true });
  assert.equal(localHits.hits.length, 1);
  assert.equal(localHits.hits[0].source, 'local-note');
});
