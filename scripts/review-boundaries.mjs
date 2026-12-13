// @ts-check
/** Review prompts are intentionally separate from repo-health failures. */
import { CODE_REF_START, CODE_REF_END, PARTS_START, PARTS_END } from './docs-lib.mjs';

/** Count authored UTF-8 bytes. The sync checks still inspect the entire document.
 * @param {string} text
 */
export function authoredBytes(text) {
  for (const [start, end] of [[PARTS_START, PARTS_END], [CODE_REF_START, CODE_REF_END]]) {
    const a = text.indexOf(start);
    const b = text.indexOf(end, a + start.length);
    if (a >= 0 && b >= 0) text = text.slice(0, a) + text.slice(b + end.length);
  }
  return Buffer.byteLength(text);
}

// Look for concrete work, not imports, model types, injected collaborators or line counts.
const work = [
  { name: 'storage', pattern: /\b(?:SQLiteDatabase\s*\.|(?:rawQuery|openOrCreateDatabase|getWritableDatabase|getReadableDatabase|getSharedPreferences)\s*\(|new\s+(?:java\.io\.)?File(?:Input|Output)Stream\s*\()/ },
  { name: 'network', pattern: /\b(?:openConnection|newCall)\s*\(|\bnew\s+(?:[\w.]+\.)?(?:OkHttpClient|Socket)\s*\(/ },
  { name: 'worker lifecycle', pattern: /\bExecutors\s*\.\s*new\w+\s*\(|\bnew\s+(?:[\w.]+\.)?(?:Thread|HandlerThread|ThreadPoolExecutor)\s*\(/ },
];

/**
 * Conservative source-level hints for production Java. These identify review sites,
 * not semantic violations. Keep line numbers stable through comments and literals.
 * @param {string} file
 * @param {string} text
 * @returns {string[]}
 */
export function reviewJava(file, text) {
  const code = text.replace(
    /\/\/[^\n]*|\/\*[\s\S]*?\*\/|"""(?:\\[\s\S]|(?!""")[^\\])*"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|\b(?:package|import)\s+[^;]+;/g,
    part => part.replace(/[^\n]/g, ' '),
  );
  const ui = /\b(?:setContentView|findViewById|setOnClickListener|onDraw|onCreateView|setVisibility)\s*\(|\b(?:extends|new)\s+(?:android\.\w+\.)?(?:\w*View|ViewGroup|\w*Layout|Activity|Dialog|PopupMenu|\w*Button|EditText|BaseAdapter)\b/;
  const roles = [{ name: 'UI', pattern: ui }, ...work]
    .map(({ name, pattern }) => ({ name, index: code.search(pattern) }))
    .filter(role => role.index >= 0);
  const hints = [];
  /** @param {number} offset */
  const site = offset => file + ':' + code.slice(0, offset).split('\n').length;
  if (roles.length > 1) {
    hints.push('extension-focus: ' + site(roles[1].index) + ' combines ' + roles.map(r => r.name).join(' + ')
      + '. Can a collaborator own the independent work and its lifetime?');
  }
  const surfaces = [...code.matchAll(/\bclass\s+(\w+)\s+extends\s+(?:android\.\w+\.)?(?:\w*View|\w*Layout|\w*Button|Dialog|Activity|Fragment)\b/g)];
  if (surfaces.length > 1) {
    const names = surfaces.slice(0, 3).map(m => m[1]).join(', ');
    const more = surfaces.length > 3 ? ' and ' + (surfaces.length - 3) + ' more' : '';
    hints.push('extension-focus: ' + site(surfaces[1].index ?? 0) + ' defines ' + names + more
      + '. Separate independently changing screens or controls. Keep private parts of one widget together.');
  }
  return hints;
}
