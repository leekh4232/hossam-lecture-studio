import assert from 'node:assert/strict';
import { test } from 'node:test';
import { spelled } from '../src/export/spelled.ts';

const u16 = (...all: number[]) => all.flatMap((n) => [n >> 8, n & 255]);
const u32 = (...all: number[]) => all.flatMap((n) => u16(n >>> 16, n & 0xffff));
const tag = (name: string) => [...name].map((c) => c.charCodeAt(0));

/** A font of a `cmap` and a `GSUB` alone: glyph 1 is a space, 2 a full stop, 3 ‘ and ʻ; Korean text has 11, 12 and 13 in their place. */
function font(feature: string): ArrayBuffer {
  const groups = [[0x20, 0x20, 1], [0x2e, 0x2e, 2], [0x2bb, 0x2bb, 3], [0x2018, 0x2018, 3], [0xac00, 0xac02, 20]];
  const cmap = [...u16(0, 1, 3, 10), ...u32(12), ...u16(12, 0), ...u32(16 + groups.length * 12, 0, groups.length, ...groups.flat())];
  const scripts = [...u16(1), ...tag('hang'), ...u16(8), ...u16(0, 1), ...tag('KOR '), ...u16(10), ...u16(0, 0xffff, 1, 0)];
  const features = [...u16(1), ...tag(feature), ...u16(8), ...u16(0, 1, 0)];
  const single = [...u16(1, 6, 10), ...u16(2, 1, 1, 3, 0)];
  const lookups = [...u16(1, 4), ...u16(1, 0, 1, 8), ...single];
  const gsub = [...u16(1, 0, 10, 10 + scripts.length, 10 + scripts.length + features.length), ...scripts, ...features, ...lookups];
  const start = 12 + 2 * 16;
  const head = [...u32(0x10000), ...u16(2, 0, 0, 0), ...tag('GSUB'), ...u32(0, start + cmap.length, gsub.length), ...tag('cmap'), ...u32(0, start, cmap.length)];
  return new Uint8Array([...head, ...cmap, ...gsub]).buffer;
}

function glyphs(made: ArrayBuffer): Record<string, number> {
  const view = new DataView(made);
  const at = view.getUint32(12 + 16 + 8) + 12;
  const found: Record<string, number> = {};
  for (let i = 0; i < view.getUint32(at + 12); i++) {
    const [first, last, glyph] = [0, 4, 8].map((n) => view.getUint32(at + 16 + i * 12 + n));
    for (let code = first; code <= last; code++) found[String.fromCodePoint(code)] = glyph + code - first;
  }
  return found;
}

test('a copy of a font gives its Korean glyphs their characters', () => {
  const made = spelled(font('locl'))!;
  // the space keeps its own, whose width the web view takes; ʻ gives way to ‘
  assert.deepEqual(glyphs(made), { ' ': 1, '.': 12, '‘': 13, 가: 20, 각: 21, 갂: 22 });
  assert.ok(!Buffer.from(made).includes('locl'));
});

test('a font without Korean glyphs of its own is used as it is', () => {
  assert.equal(spelled(font('liga')), null);
});
