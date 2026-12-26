// Fonts whose text can be found and copied in a PDF macOS makes. In Korean
// text a font may show a letter by a glyph of its own for Korean (the `locl`
// feature: Noto Sans KR its space, full stop and comma), which no character
// has in the font. macOS knows a glyph's character by the font's `cmap` alone
// and writes a wrong one for those, so a copy of the font is used whose `cmap`
// gives the characters those glyphs at once, without the feature: it looks
// the same.
import { invoke } from '@tauri-apps/api/core';

type Tables = Map<string, { offset: number; record: number }>;

const tagAt = (view: DataView, at: number) => String.fromCharCode(...new Uint8Array(view.buffer, at, 4));
const numbersAt = (view: DataView, at: number, count: number) => Array.from({ length: count }, (_, i) => view.getUint16(at + i * 2));
/** The offsets of a list of `count` tags at `at`, from `base`. */
const tagged = (view: DataView, at: number, count: number, base: number): [tag: string, offset: number][] =>
  Array.from({ length: count }, (_, i) => [tagAt(view, at + i * 6), base + view.getUint16(at + i * 6 + 4)]);

function tablesOf(view: DataView): Tables {
  const tables: Tables = new Map();
  for (let i = 0, record = 12; i < view.getUint16(4); i++, record += 16) tables.set(tagAt(view, record), { offset: view.getUint32(record + 8), record });
  return tables;
}

function coverageOf(view: DataView, at: number): number[] {
  const count = view.getUint16(at + 2);
  if (view.getUint16(at) === 1) return numbersAt(view, at + 4, count);
  return Array.from({ length: count }, (_, i) => numbersAt(view, at + 4 + i * 6, 2)).flatMap(([first, last]) => Array.from({ length: last - first + 1 }, (_, i) => first + i));
}

/** The glyphs `locl` puts in place of others in Korean text, one for one, and where the font names that feature. */
function koreanOf(view: DataView, gsub: number): { korean: Map<number, number>; named: number[] } {
  const [scripts, features, lookups] = numbersAt(view, gsub + 4, 3).map((offset) => gsub + offset);
  const used = new Set<number>();
  for (const [, script] of tagged(view, scripts + 2, view.getUint16(scripts), scripts)) {
    const languages = new Map(tagged(view, script + 4, view.getUint16(script + 2), script));
    const language = languages.get('KOR ') ?? (view.getUint16(script) && script + view.getUint16(script));
    if (language) for (const feature of numbersAt(view, language + 6, view.getUint16(language + 4))) used.add(feature);
  }
  const korean = new Map<number, number>();
  const named: number[] = [];
  tagged(view, features + 2, view.getUint16(features), features).forEach(([tag, feature], n) => {
    if (tag !== 'locl' || !used.has(n)) return;
    named.push(features + 2 + n * 6);
    for (const lookup of numbersAt(view, feature + 4, view.getUint16(feature + 2))) {
      const at = lookups + view.getUint16(lookups + 2 + lookup * 2);
      for (const offset of numbersAt(view, at + 6, view.getUint16(at + 4))) {
        let table = at + offset;
        let type = view.getUint16(at);
        // one put farther than the numbers of its list reach
        if (type === 7) [type, table] = [view.getUint16(table + 2), table + view.getUint32(table + 4)];
        if (type !== 1) continue;
        const from = coverageOf(view, table + view.getUint16(table + 2));
        const to = view.getUint16(table) === 1 ? from.map((glyph) => (glyph + view.getUint16(table + 4)) & 0xffff) : numbersAt(view, table + 6, from.length);
        from.forEach((glyph, i) => korean.has(glyph) || korean.set(glyph, to[i]));
      }
    }
  });
  return { korean, named };
}

/** `font` with its Korean glyphs in its `cmap`; null for one that has none, or no `cmap` of all characters (format 12). */
export function spelled(font: ArrayBuffer): ArrayBuffer | null {
  const view = new DataView(font);
  const tables = tablesOf(view);
  const [cmap, gsub] = [tables.get('cmap'), tables.get('GSUB')];
  if (!cmap || !gsub) return null;
  const { korean, named } = koreanOf(view, gsub.offset);
  const subtable = Array.from({ length: view.getUint16(cmap.offset + 2) }, (_, i) => cmap.offset + view.getUint32(cmap.offset + 8 + i * 8)).find((at) => view.getUint16(at) === 12);
  if (!korean.size || !subtable) return null;

  const groups: [first: number, last: number, glyph: number][] = [];
  for (let i = 0, at = subtable + 16; i < view.getUint32(subtable + 12); i++, at += 12) {
    const [first, last, start] = [view.getUint32(at), view.getUint32(at + 4), view.getUint32(at + 8)];
    for (let code = first; code <= last; code++) {
      const plain = start + code - first;
      // a space is as wide in the web view as the font's own, whichever glyph it is drawn by
      const glyph = (code !== 0x20 && code !== 0xa0 && korean.get(plain)) || plain;
      // the letter ʻ (U+02BB) has the glyph of ‘, which macOS would write as it
      if (glyph !== plain && code >= 0x2b0 && code < 0x300) continue;
      const before = groups.at(-1);
      if (before && before[1] === code - 1 && before[2] + code - before[0] === glyph) before[1] = code;
      else groups.push([code, code, glyph]);
    }
  }

  // the cmap put after the rest of the file, its place in the list of tables told anew
  const end = Math.ceil(font.byteLength / 4) * 4;
  const length = 12 + 16 + groups.length * 12;
  const out = new Uint8Array(end + length);
  out.set(new Uint8Array(font));
  const made = new DataView(out.buffer);
  made.setUint32(cmap.record + 8, end);
  made.setUint32(cmap.record + 12, length);
  // `locl` by a name nothing asks for, or it would still change the space
  for (const at of named) made.setUint32(at, 0x5f5f5f5f);
  // one subtable, of all of Unicode for Windows (3, 10)
  [0, 1, 3, 10].forEach((n, i) => made.setUint16(end + i * 2, n));
  made.setUint32(end + 8, 12);
  made.setUint16(end + 12, 12);
  [16 + groups.length * 12, 0, groups.length, ...groups.flat()].forEach((n, i) => made.setUint32(end + 16 + i * 4, n));
  return out.buffer;
}

/** The weights and the slant of `font`, as CSS says them. */
function kindOf(font: ArrayBuffer): FontFaceDescriptors {
  const view = new DataView(font);
  const tables = tablesOf(view);
  const os2 = tables.get('OS/2')!.offset;
  const style = view.getUint16(os2 + 62) & 1 ? 'italic' : 'normal';
  const fvar = tables.get('fvar')?.offset;
  if (fvar) {
    const [axes, , count, size] = numbersAt(view, fvar + 4, 4);
    for (let i = 0, at = fvar + axes; i < count; i++, at += size) {
      if (tagAt(view, at) === 'wght') return { style, weight: `${view.getInt32(at + 4) / 65536} ${view.getInt32(at + 12) / 65536}` };
    }
  }
  return { style, weight: String(view.getUint16(os2 + 4)) };
}

/** Has the text of `root` drawn with such copies of this computer's fonts, where its fonts need them. */
export async function spellFonts(root: HTMLElement): Promise<void> {
  const wanted = new Set([root, ...root.querySelectorAll('*')].flatMap((el) => getComputedStyle(el).fontFamily.split(',').map((name) => name.trim().replace(/^["']|["']$/g, ''))));
  const fonts = await invoke<{ family: string; postscriptName: string }[]>('list_fonts');
  await Promise.all(
    fonts
      .filter(({ family }) => wanted.has(family))
      .map(async ({ family, postscriptName }) => {
        try {
          const font = await invoke<ArrayBuffer>('read_font', { name: postscriptName });
          const copy = spelled(font);
          if (copy) document.fonts.add(await new FontFace(family, copy, kindOf(font)).load());
        } catch (error) {
          // the font as it is: the PDF looks the same, and only its text is not all right
          console.warn(family, error);
        }
      }),
  );
}
