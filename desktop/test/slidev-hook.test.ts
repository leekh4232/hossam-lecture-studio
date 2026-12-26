// The changes slidev-hook.cjs makes to Slidev's own code as the server loads it.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';

test('Slidev on another drive than the deck is not taken for one in its folder', () => {
  const top = mkdtempSync(join(tmpdir(), 'hv-hook-'));
  try {
    const dist = join(top, 'node_modules/@slidev/cli/dist');
    mkdirSync(dist, { recursive: true });
    // the test of @slidev/cli 53.5.1 the hook finds, on paths of Windows
    writeFileSync(join(dist, 'cli.mjs'), `
import { win32 } from 'node:path'
const { relative } = win32
const slash = (path) => path.replaceAll('\\\\', '/')
const userRoot = 'E:/강의/deck'
const outside = (canonicalInvocationNodeModules) => slash(relative(userRoot, canonicalInvocationNodeModules)).startsWith("..")
console.log(JSON.stringify(['C:/data/node_modules', 'E:/data/node_modules', 'E:/강의/deck/node_modules'].map(outside)))`);
    const hook = join(top, 'hook.cjs');
    writeFileSync(hook, `const HV_BRIDGE = '';\n${readFileSync(new URL('../src-tauri/src/slidev-hook.cjs', import.meta.url), 'utf8')}`);
    const said = execFileSync(process.execPath, ['--require', hook, join(dist, 'cli.mjs')], { encoding: 'utf8' });
    assert.deepEqual(JSON.parse(said), [true, true, false]);
  } finally {
    rmSync(top, { recursive: true });
  }
});
