import { test } from 'node:test';
import assert from 'node:assert/strict';

type Sent = { command: string; headers: Record<string, string> };
const sent: Sent[] = [];
const invoke = async (command: string, _body: unknown, options: { headers: Record<string, string> }) => {
  sent.push({ command, headers: options.headers });
  return { id: 'now', size: 1 };
};
Object.assign(globalThis, { top: {}, window: { __TAURI_INTERNALS__: { invoke } } });
const { handleOf, headers } = await import('../src/platform/files.ts');

type Out = { seek(at: number): Promise<void>; write(data: string): Promise<void>; close(): Promise<void> };
const open = (options?: object) => handleOf('/강의/a.pdf').createWritable(options) as unknown as Promise<Out>;
const path = encodeURIComponent('/강의/a.pdf');

test('an empty header is not sent, and 0 is', () => {
  assert.deepEqual(headers({ path: '/a b', was: '', keep: 0 }), { headers: { path: '%2Fa%20b', keep: '0' } });
});

test('a file is written with the fingerprint it must have only when one is known', async () => {
  for (const options of [undefined, { was: undefined }, { was: 'abc' }]) {
    const out = await open(options);
    await out.write('x');
    await out.close();
  }
  const tail = await open({ keepExistingData: true, was: 'abc' });
  await tail.seek(10);
  await tail.write('x');
  await tail.close();
  assert.deepEqual(sent, [
    { command: 'write_file', headers: { path } },
    { command: 'write_file', headers: { path } },
    { command: 'write_file', headers: { path, was: 'abc' } },
    { command: 'write_after', headers: { path, keep: '10', was: 'abc' } },
  ]);
});
