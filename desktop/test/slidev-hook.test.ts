// What the hook of a Slidev server changes in Slidev's own code.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { win32 } from 'node:path';
import { test } from 'node:test';

const hook = readFileSync(new URL('../src-tauri/src/slidev-hook.cjs', import.meta.url), 'utf8');
const { load } = await import('data:text/javascript,' + encodeURIComponent(/String\.raw`([^]*?)`;/.exec(hook)![1]));

test('a Slidev on another drive than the deck is known not to be the deck\'s own', async () => {
  // as Slidev 53.5.1 and 53.5.2 have it
  for (const name of ['canonicalInvocationNodeModules', 'invocationNodeModules']) {
    const source = `slash(relative(userRoot, ${name})).startsWith("..")`;
    const read = await load('file:///x/@slidev/cli/dist/resolver.mjs', {}, async () => ({ source }));
    const isApart = new Function('slash', 'relative', 'userRoot', name, `return ${read.source}`);
    const slash = (path: string) => path.replaceAll('\\', '/');
    const from = (modules: string) => isApart(slash, win32.relative, 'E:\\deck', modules);
    assert.equal(from('C:\\app\\slidev\\node_modules'), true);
    assert.equal(from('E:\\app\\node_modules'), true);
    assert.equal(from('E:\\deck\\node_modules'), false);
  }
});
