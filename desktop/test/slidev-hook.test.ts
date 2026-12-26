// The changes slidev-hook.cjs makes to Slidev's own code as the server loads it.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { test } from 'node:test';

/** What `code`, at `path` in a folder of packages, prints when it runs with the hook. */
function said(path: string, code: string): unknown {
  const top = mkdtempSync(join(tmpdir(), 'hv-hook-'));
  try {
    const file = join(top, 'node_modules', path);
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, code);
    const hook = join(top, 'hook.cjs');
    writeFileSync(hook, `const HV_BRIDGE = '';\n${readFileSync(new URL('../src-tauri/src/slidev-hook.cjs', import.meta.url), 'utf8')}`);
    return JSON.parse(execFileSync(process.execPath, ['--require', hook, file], { encoding: 'utf8' }));
  } finally {
    rmSync(top, { recursive: true });
  }
}

test('Slidev on another drive than the deck is not taken for one in its folder', () => {
  // the test of @slidev/cli 53.5.1 and of 53.5.2 the hook finds, on paths of Windows
  for (const name of ['canonicalInvocationNodeModules', 'invocationNodeModules']) {
    const outside = said('@slidev/cli/dist/cli.mjs', `
import { win32 } from 'node:path'
const { relative } = win32
const slash = (path) => path.replaceAll('\\\\', '/')
const userRoot = 'E:/강의/deck'
const outside = (${name}) => slash(relative(userRoot, ${name})).startsWith("..")
console.log(JSON.stringify(['C:/data/node_modules', 'E:/data/node_modules', 'E:/강의/deck/node_modules'].map(outside)))`);
    assert.deepEqual(outside, [true, true, false]);
  }
});

/** The calls the hook makes of the search of unplugin-vue-components 32.1.0 for `folders` of components, and the files it gives, of each call in the order of their names as Slidev's search has them. */
function looked(root: string, folders: string[]): { calls: unknown[]; files: string[] } {
  return said('unplugin-vue-components/dist/src.mjs', `
const calls = []
const globSync = (globs, { cwd, absolute }) => {
  calls.push([globs, cwd, absolute])
  return globs.map((glob) => glob.replace('*', 'Arrow')).sort()
}
const ctx = { options: { globs: ${JSON.stringify(folders.map((folder) => `${folder}/*.vue`))} } }
const root = ${JSON.stringify(root)}
	const files = globSync(ctx.options.globs, {
		cwd: root,
		absolute: true,
	});
console.log(JSON.stringify({ calls, files }))`) as { calls: unknown[]; files: string[] };
}

test('the components of a drive are looked for at once from it', () => {
  const slidev = ['C:/data/client/builtin', 'C:/data/theme/components'];
  const globs = slidev.map((folder) => `${folder}/*.vue`);
  assert.deepEqual(looked('E:/강의/deck', [...slidev, 'e:/강의/deck/components']).calls, [
    [globs, 'C:/', true],
    [['e:/강의/deck/components/*.vue'], 'E:/강의/deck', true],
  ]);
  // all on one drive, or on a system without them: as Slidev has it
  assert.deepEqual(looked('c:/deck', [...slidev, 'c:/deck/components']).calls, [[[...globs, 'c:/deck/components/*.vue'], 'c:/deck', true]]);
  assert.deepEqual(looked('/deck', ['/data/builtin', '/deck/components']).calls, [[['/data/builtin/*.vue', '/deck/components/*.vue'], '/deck', true]]);
});

test('the signs of a glob in the names of folders are taken as they are written', () => {
  // the escaping of unplugin-vue-components 32.1.0 the hook finds, on the glob of the files Slidev looks for
  const escaped = (folder: string) => said('unplugin-vue-components/dist/utils.mjs', `
const ESCAPE_PARENTHESES_REGEX = /[()]/g;
function escapeSpecialChars(str) {
	return str.replace(ESCAPE_PARENTHESES_REGEX, "\\\\$&");
}
console.log(JSON.stringify(escapeSpecialChars(${JSON.stringify(`${folder}/*.{vue,ts}`)})))`);
  for (const top of ['/강의', 'E:/강의']) {
    assert.equal(escaped(`${top}/[01] 덱 (봄)`), String.raw`${top}/\[01\] 덱 \(봄\)/*.{vue,ts}`);
    assert.equal(escaped(`${top}/{가,나}/a}b{`), String.raw`${top}/\{가,나\}/a\}b\{/*.{vue,ts}`);
    assert.equal(escaped(`${top}/!(가)`), String.raw`${top}/\!\(가\)/*.{vue,ts}`);
    assert.equal(escaped(`${top}/C++(기초)`), String.raw`${top}/C+\+\(기초\)/*.{vue,ts}`);
    assert.equal(escaped(`${top}/강의+(보충)`), String.raw`${top}/강의\+\(보충\)/*.{vue,ts}`);
    assert.equal(escaped(`${top}/@(1)`), String.raw`${top}/\@\(1\)/*.{vue,ts}`);
    // one with no parenthesis after it is no sign, and escaped it is not found
    assert.equal(escaped(`${top}/중요!`), `${top}/중요!/*.{vue,ts}`);
  }
});

test('the deck\'s own components come first wherever it is, and the others stay as they were', () => {
  const slidev = ['/Library/Application Support/client/builtin', '/Library/Application Support/theme/components'];
  for (const root of ['/Documents/[01] 강의', '/Library/CloudStorage/deck', 'E:/deck', 'E:/']) {
    const top = root.replace(/\/$/, '');
    // a theme kept in the deck's folder is none of its own components
    const theme = `${top}/a-theme/components`;
    const { files } = looked(root, [...slidev, theme, `${top}/components`]);
    const others = files.filter((file) => file !== `${top}/components/Arrow.vue`);
    assert.equal(files[0], `${top}/components/Arrow.vue`, root);
    assert.equal(files.length, 4);
    if (root[0] === '/') assert.deepEqual(others, [...others].sort(), root);
  }
});
