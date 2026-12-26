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

test('the components of a drive are looked for at once from it, the deck\'s first', () => {
  // the search of unplugin-vue-components 32.1.0 the hook finds
  const looked = (root: string, globs: string[]) => said('unplugin-vue-components/dist/src.mjs', `
const globSync = (globs, { cwd, absolute }) => [[globs, cwd, absolute]]
const ctx = { options: { globs: ${JSON.stringify(globs)} } }
const root = ${JSON.stringify(root)}
	const files = globSync(ctx.options.globs, {
		cwd: root,
		absolute: true,
	});
console.log(JSON.stringify(files))`);
  const slidev = ['C:/data/client/builtin/*.ts', 'C:/data/theme/components/*.ts'];
  const deck = 'e:/강의/deck/components/*.ts';
  assert.deepEqual(looked('E:/강의/deck', [...slidev, deck]), [
    [[deck], 'E:/강의/deck', true],
    [slidev, 'C:/', true],
  ]);
  // all on one drive, or on a system without them: as Slidev has it
  for (const root of ['c:/deck', '/강의/deck']) {
    const globs = [...slidev.map((glob) => (root[0] === '/' ? glob.slice(2) : glob)), `${root}/components/*.ts`];
    assert.deepEqual(looked(root, globs), [[globs, root, true]]);
  }
});
