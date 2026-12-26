// The mupdf side of the viewer: one open document, its page pictures, outline,
// links, text search, text selection, annotations, form fields, the pages
// themselves and the undo history of changes. It knows nothing about worker
// messages, so Node tests can call it. Places it gives and takes are relative
// to the top left corner of each page (mupdf's page box may start elsewhere).
import * as mupdf from 'mupdf';
import { addStrokes, forgetPictures, halfOf, linesOf, moved, paintPen, setLines, tintPictures } from './pens.ts';
import { erase, GRAIN_BITS, GRAIN_SIZE, grainSpecks, rubs, within } from '../shared/ink.ts';
import {
  allows,
  type Access,
  type Annot,
  type Change,
  type Color,
  type Committed,
  type Destination,
  type Edited,
  type Field,
  type FileLock,
  type FindHit,
  type FindOptions,
  type Font,
  type FontCheck,
  type FontNotice,
  type Grant,
  GRANTS,
  type History,
  type Inserted,
  type LeftOut,
  type Listed,
  type Locks,
  NOTE_SIZE,
  type OpenResult,
  type OutlineNode,
  type Overlay,
  type PageEdit,
  type PageLink,
  type PageSize,
  type Permission,
  type Point,
  type Rect,
  type Security,
  type SelectMode,
  type Selection,
  type TextPlace,
  type Lecture,
  type Unsaved,
  type Appended,
} from '../shared/protocol.ts';

let doc: mupdf.PDFDocument | null = null;
/**
 * The password the document was opened with, '' for none, kept while it is
 * open: a wrong owner password leaves mupdf's decryption key wrong until the
 * document is unlocked with it again.
 */
let opening = '';
/** The file the document was opened from or last saved to, which saves and extract() copy it into. */
let original: ArrayBuffer | Uint8Array | null = null;
/** Whether the owner password was given, which lifts every permission. */
let owner = false;
/** The journal position the file was saved at: 0 as opened, -1 once no undo or redo leads back to it. */
let savedAt = 0;
/** The passwords the next save puts on, set with secure(); null keeps the file's own. */
let pending: Exclude<Security, 'keep'> | null = null;
/**
 * The last save that was not flattened, until commit(): the journal position
 * it saved, the passwords it put on, those that waited for it, and whether it
 * was only what changed, written after the file, and what was taken out left
 * in it (PC판).
 */
let saving: { position: number; security: Security; waited: Exclude<Security, 'keep'> | null; incremental: boolean; left: boolean } | null = null;
/**
 * How many bytes at the start of the bytes the document was opened from are
 * its file on disk, which a save of only what changed is written after (PC판,
 * DESIGN 「큰 파일」); -1 once they are not, as after a save of the whole file.
 */
let onDisk = -1;
/**
 * Whether the step being made takes something out, and the journal positions
 * after the steps that did (PC판); 0 for steps dropped since, and OPENED for
 * those before the document opened again for a save not written yet. What only
 * changed, written after the file, has it too, even when the file never did:
 * mupdf writes every object made since.
 */
let cutting = false;
let cuts: number[] = [];
const OPENED = -1;
/** Whether the file has a digital signature, which a save of the whole file anew breaks (PC판). */
let signed = false;
/** What a file without passwords is: open to everything. */
const UNLOCKED: FileLock = { encrypted: false, open: false, allow: GRANTS };
/** The file's passwords, without the passwords themselves. */
let lock = UNLOCKED;
export const PERMISSIONS: Permission[] = ['print', 'print-hq', 'copy', 'annotate', 'form', 'assemble'];
/** Each page's box in mupdf's page space. */
let boxes: mupdf.Rect[] = [];
/** The numbers of the images put into the document, by hashOf() their files. */
const images = new Map<string, number>();
/** The text of the pages used last, kept for selection and find; the oldest is first. */
const texts = new Map<number, mupdf.StructuredText>();
const KEEP_TEXTS = 4;
/** Each page's plain text once find or hasText has read it, kept while the document is open. */
let plain: (string | undefined)[] = [];
/** Characters of the line shown before and after a match in the find results. */
const BEFORE = 12;
const AFTER = 40;

/** How mupdf names the scripts it asks a CJK font for. */
const CJK = new Set(['KR', 'JP', 'SC', 'TC']);
/** How wide the Korean font draws U+0020 to U+007E, in thousandths of an em (see addKoreanWidths). */
let koreanWidths: number[] = [];

/**
 * How a text box in a font of this computer (글꼴) names the font in its DS:
 * its PostScript name after this, as one of mupdf's own names, Helvetica say,
 * would never reach the font hook.
 */
const FONT_PREFIX = 'hpv-';
/** The key of such a text box that keeps the font's name as shown, which only this viewer reads. */
const FONT_LABEL = 'HPVFont';
/** The fonts of this computer the viewer gave, by PostScript name; one goes into a PDF cut to the letters its text boxes use, unless `whole`. */
const fonts = new Map<string, { font: mupdf.Font; whole: boolean }>();
/** Whether the font hook gives mupdf the fonts of this computer: only while it draws text boxes in a scratch document (drawApart). */
let lending = false;
/** What the text box of the change being made had to do without, which change() tells. */
let notice: FontNotice | undefined;

/**
 * Gives mupdf the Korean font, as mupdf.js carries no CJK font: without one a
 * text box or a form field holding Hangul gets no new appearance, and a PDF
 * that leaves its Korean font out of the file shows no Korean. It goes for
 * every CJK script, since mupdf asks for Japanese or Chinese when Hanja or CJK
 * punctuation such as 「」 comes without a language, and one letter without a
 * font fails the whole appearance. The PDF only names the font (Batang for
 * Korean), so saved files do not grow.
 *
 * Letters a text box's font of this computer lacks, which mupdf asks for
 * without a name, get a copy of the font of their own: once mupdf stands the
 * first in for a font a PDF only names, it keeps it out of every file
 * (pdf-device.c), and these go in, cut to the letters used (drawApart).
 */
export function useKoreanFont(data: ArrayBuffer | Uint8Array): void {
  const font = new mupdf.Font('NanumGothic', data);
  const filler = new mupdf.Font('NanumGothic', data);
  mupdf.installLoadFontFunction((name, script) => {
    if (name.startsWith(FONT_PREFIX)) return lending ? (fonts.get(name.slice(FONT_PREFIX.length))?.font ?? null) : null;
    if (!CJK.has(script)) return null;
    return name === 'undefined' ? filler : font; // mupdf.js names no font so (wasm-mupdf.c)
  });
  koreanWidths = Array.from({ length: 95 }, (_, i) => Math.round(font.advanceGlyph(font.encodeCharacter(0x20 + i)) * 1000));
}

/** fsType bits (OpenType OS/2) of a font whose maker keeps it out of documents, or lets in only its bitmaps: mupdf then cannot draw a text box in it (font.c). */
const KEPT_OUT = 0x0002 | 0x0200;
/** The fsType bit of a font whose maker lets it into a document only whole. */
const WHOLE_ONLY = 0x0100;

/**
 * Takes font `name` (PostScript) of this computer from its file `data`, or
 * from a collection holding it with others, for text boxes to be written in.
 * A font its maker keeps out of documents is refused.
 */
export function useFont(name: string, data: ArrayBuffer | Uint8Array): FontCheck {
  const bytes = data instanceof Uint8Array ? data : new Uint8Array(data);
  try {
    const face = faceOf(bytes, name);
    if (!face) return { ok: false, reason: 'broken' };
    if (face.fsType & KEPT_OUT) return { ok: false, reason: 'restricted' };
    const whole = (face.fsType & WHOLE_ONLY) !== 0;
    fonts.set(name, { font: new mupdf.Font(name, bytes, face.index), whole });
    return { ok: true, whole };
  } catch {
    return { ok: false, reason: 'broken' }; // a file cut short, or one mupdf cannot read
  }
}

/** Lets go of the fonts of this computer given so far, as a worker started anew has none. */
export function forgetFonts(): void {
  for (const { font } of fonts.values()) font.destroy();
  fonts.clear();
}

/**
 * Where font `name` lies in font file `bytes`, a collection (.ttc) or a font
 * alone, and its fsType, the embedding its maker allows; null when a
 * collection holds no font of that name.
 */
function faceOf(bytes: Uint8Array, name: string): { index: number; fsType: number } | null {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const tag = (at: number) => String.fromCharCode(...bytes.subarray(at, at + 4));
  const starts = tag(0) === 'ttcf' ? Array.from({ length: view.getUint32(8) }, (_, i) => view.getUint32(12 + 4 * i)) : [0];
  for (const [index, start] of starts.entries()) {
    const tables = new Map<string, number>();
    for (let i = 0; i < view.getUint16(start + 4); i++) tables.set(tag(start + 12 + 16 * i), view.getUint32(start + 20 + 16 * i));
    if (starts.length > 1 && postscriptName(bytes, tables.get('name')) !== name) continue;
    const os2 = tables.get('OS/2');
    return { index, fsType: os2 === undefined ? 0 : view.getUint16(os2 + 8) };
  }
  return null;
}

/** The PostScript name (name ID 6) in the name table at `at` of a font file. */
function postscriptName(bytes: Uint8Array, at: number | undefined): string | null {
  if (at === undefined) return null;
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const strings = at + view.getUint16(at + 4);
  for (let i = 0; i < view.getUint16(at + 2); i++) {
    const record = at + 6 + 12 * i;
    if (view.getUint16(record + 6) !== 6) continue;
    const text = bytes.subarray(strings + view.getUint16(record + 10), strings + view.getUint16(record + 10) + view.getUint16(record + 8));
    // a Macintosh name has a byte a letter, the others two (UTF-16)
    return view.getUint16(record) === 1 ? String.fromCharCode(...text) : String.fromCharCode(...Array.from({ length: text.length / 2 }, (_, j) => (text[2 * j] << 8) | text[2 * j + 1]));
  }
  return null;
}

/**
 * Opens a PDF in place of the current one. A locked PDF stays open, waiting
 * for password(); a file mupdf reads as something other than a PDF is broken.
 * `base` is the file a document kept in this browser was saved from: later
 * saves start from it, and the document differs from it from the start.
 */
export function open(data: ArrayBuffer | Uint8Array, base?: ArrayBuffer | Uint8Array): OpenResult {
  close();
  try {
    const file = mupdf.Document.openDocument(data, 'application/pdf');
    doc = file.asPDF();
    original = base ?? data;
    savedAt = base ? -1 : 0;
    // changes kept in this browser are a whole file of their own
    onDisk = base ? -1 : data.byteLength;
    if (!doc) file.destroy();
    else if (doc.needsPassword()) return { ok: false, reason: 'password' };
    else return password(''); // a document without an open password lets '' in
  } catch {
    // a file that mupdf cannot read counts as broken
  }
  return broken();
}

/** Tries a password on the document open() left locked; one that does not fit leaves it locked. */
export function password(text: string): OpenResult {
  const level = opened().authenticatePassword(text);
  return level ? unlocked(text, level) : { ok: false, reason: 'password' };
}

/**
 * Reads the pages of the document `password` opened. `level` is what
 * authenticatePassword answered: 1 no password, 2 the user password, 4 or 6
 * the owner password.
 */
function unlocked(password: string, level: number): OpenResult {
  opening = password;
  owner = (level & 4) !== 0;
  try {
    repairNow(opened());
    recount(opened());
    drawLists(opened());
    partAnnots(opened());
    // every change from now on is a step of the undo history; a change made
    // outside an operation then throws, so each one runs in change()
    opened().enableJournal();
    boxes = readBoxes();
    lock = readLock();
    signed = isSigned();
    if (boxes.length) return { ok: true, pages: sizes(), access: access(), savable: original!.byteLength <= COPIED || opened().canBeSavedIncrementally() };
  } catch {
    // a page tree that mupdf cannot read counts as broken
  }
  return broken();
}

/**
 * Has mupdf repair a damaged `pdf` now, before anything changes. It reads an
 * object only when something needs it, and at the first one that is not where
 * the file says, it builds the document anew from the file, dropping every
 * change made until then. It does so once at most.
 */
function repairNow(pdf: mupdf.PDFDocument): void {
  const count = pdf.countObjects();
  for (let n = 1; n < count && !pdf.wasRepaired(); n++) {
    const obj = pdf.newIndirect(n);
    obj.isDictionary(); // reads the object
    obj.destroy();
  }
}

/**
 * Tells anew how many pages each part of the page tree of `pdf` has (Count),
 * without what is no page, when mupdf cannot find every page it tells of.
 */
function recount(pdf: mupdf.PDFDocument): void {
  try {
    for (let i = 0, count = pdf.countPages(); i < count; i++) pdf.findPage(i).destroy();
    return;
  } catch {
    // a page that is not there
  }
  const root = pdf.getTrailer().get('Root', 'Pages');
  const seen = new Set([root.asIndirect()]); // a damaged file may loop
  const count = (part: mupdf.PDFObject): number => {
    let pages = 0;
    const kids: mupdf.PDFObject[] = [];
    part.get('Kids').forEach((kid) => {
      const leaf = kid.isDictionary() && isPage(kid);
      if (!kid.isDictionary() || (!leaf && seen.has(kid.asIndirect()))) return;
      if (!leaf && kid.isIndirect()) seen.add(kid.asIndirect());
      kids.push(kid);
      pages += leaf ? 1 : count(kid);
    });
    part.put('Kids', kids);
    part.put('Count', pages);
    return pages;
  };
  count(root);
  dropPageMap(pdf);
}

/** Whether mupdf takes `node` of a page tree for a page, not for a part of the tree (pdf-page.c). */
function isPage(node: mupdf.PDFObject): boolean {
  const type = node.get('Type').asName();
  return type ? type !== 'Pages' : node.get('Kids').isNull() || !node.get('MediaBox').isNull();
}

/** Has mupdf read the page tree of `pdf` again, of which it keeps a map. */
function dropPageMap(pdf: mupdf.PDFDocument): void {
  pdf.setPageTreeCache(false);
  pdf.setPageTreeCache(true);
}

/**
 * Makes the annotations written straight into the pages of `pdf` objects of
 * their own: when mupdf draws such a one, it has it point to its drawing by a
 * number that the next object made in the document takes. Links are not drawn.
 */
function partAnnots(pdf: mupdf.PDFDocument): void {
  // all found before any is changed, after which mupdf reads the page tree again to find a page
  const lists = Array.from({ length: pdf.countPages() }, (_, index) => pdf.findPage(index).get('Annots'));
  for (const annots of lists) {
    annots.forEach((annot, at) => {
      if (!annot.isIndirect() && annot.isDictionary() && annot.get('Subtype').asName() !== 'Link') annots.put(at, pdf.addObject(annot));
    });
  }
}

/**
 * Draws the fields of a `pdf` that leaves it to its reader (NeedAppearances)
 * into it, when it has a list whose option stands for something else: mupdf
 * draws them anew each time it reads the page, and such a list then with what
 * the option stands for, not with the option.
 */
function drawLists(pdf: mupdf.PDFDocument): void {
  const root = pdf.getTrailer().get('Root');
  if (!root.get('AcroForm', 'NeedAppearances').asBoolean()) return;
  const pages: number[] = [];
  let lists = false;
  for (let i = 0; i < pdf.countPages(); i++) {
    let fields = false;
    pdf.findPage(i).get('Annots').forEach((annot) => {
      if (!annot.isDictionary() || annot.get('Subtype').asName() !== 'Widget') return;
      fields = true;
      annot.getInheritable('Opt').forEach((option) => (lists ||= option.isArray() && option.get(0).asString() !== option.get(1).asString()));
    });
    if (fields) pages.push(i);
  }
  if (!lists) return;
  for (const i of pages) {
    const page = pdf.loadPage(i);
    const widgets = page.getWidgets();
    const stand: [mupdf.PDFWidget, string][] = [];
    for (const widget of widgets) {
      if (!widget.isText() && !widget.isChoice()) continue;
      // changed through it, it is drawn into the document
      widget.setFlags(widget.getFlags());
      const value = widget.getValue();
      const shown = widget.isChoice() ? widget.getOptions()[widget.getOptions(true).indexOf(value)] : undefined;
      if (shown === undefined || shown === value) continue;
      widget.setChoiceValue(shown);
      stand.push([widget, value]);
    }
    page.update();
    for (const [widget, value] of stand) holderOf(widget).put('V', pdf.newString(value));
    for (const widget of widgets) widget.destroy();
    page.destroy();
  }
  root.get('AcroForm').delete('NeedAppearances');
}

/** The field that holds the value of its box `widget`: itself, or what it is in. */
function holderOf(widget: mupdf.PDFWidget): mupdf.PDFObject {
  let holder = widget.getObject();
  while (holder.get('V').isNull() && holder.get('Parent').isDictionary()) holder = holder.get('Parent');
  return holder;
}

function broken(): OpenResult {
  close();
  return { ok: false, reason: 'broken' };
}

/** Lifts every permission when `password` is the owner password; any other changes nothing. */
export function unlock(password: string): Access {
  const pdf = opened();
  if (pdf.authenticatePassword(password) & 4) owner = true;
  else pdf.authenticatePassword(opening); // puts the decryption key back
  return access();
}

/** What the open document allows; nothing is denied to the owner. */
function access(): Access {
  const pdf = opened();
  const method = pdf.getMetaData('encryption');
  return {
    encrypted: method !== undefined && method !== 'None',
    owner,
    denied: owner ? [] : PERMISSIONS.filter((p) => !pdf.hasPermission(p)),
  };
}

/** Frees the open document and forgets its password. Garbage collection alone would leave its WASM memory in use. */
export function close(): void {
  for (const text of texts.values()) text.destroy();
  texts.clear();
  plain = [];
  doc?.destroy();
  doc = null;
  boxes = [];
  images.clear();
  opening = '';
  original = null;
  owner = false;
  savedAt = 0;
  pending = null;
  saving = null;
  onDisk = -1;
  cuts = [];
  lock = UNLOCKED;
}

/**
 * What changed, to be written after the document's file: mupdf's incremental
 * save, which makes no second copy of the document as saveCopy() does and so
 * stays within the 2GB of mupdf's memory for a large file (PC판, DESIGN 「큰
 * 파일」). Null when the document cannot be saved so: its bytes are not its
 * file on disk, mupdf repaired it, or new passwords wait for the save.
 */
function appended(): Appended | null {
  if (onDisk < 0) return null;
  const keep = onDisk;
  const bytes = grown();
  if (!bytes) onDisk = -1;
  return bytes && { keep, tail: bytes.slice(keep) };
}

/** Whether a save of only what changed would leave something taken out in the file, unseen. */
function leaves(): boolean {
  const { position, steps } = opened().getJournal();
  // what an undo took back is still among the objects
  return steps.length > position || cuts.some((cut) => cut <= position);
}

/**
 * The bytes the document was opened from with what changed after them, null
 * when it cannot be saved so.
 *
 * mupdf's incremental save changes the document it saves from (its trailer
 * and where its last cross-reference table starts), which a second one would
 * trip over, so the document opens again from the bytes saved and each
 * document makes one only. Its history starts again from the save. When they
 * do not open or lack changes, the document stays, to be saved whole.
 */
function grown(): Uint8Array<ArrayBuffer> | null {
  const pdf = opened();
  if (pending || !pdf.canBeSavedIncrementally()) return null;
  try {
    const held = holdings(pdf, true);
    const bytes = written(pdf, 'incremental');
    reopen(bytes, held);
    return bytes;
  } catch {
    return null;
  }
}

/**
 * Opens `bytes`, the document with what changed saved after it, in its place,
 * with its password and owner as they were; throws, and leaves the document,
 * unless they hold what `held` tells. Until the save is written its file is
 * still the bytes before, so it differs from its file.
 */
function reopen(bytes: Uint8Array<ArrayBuffer>, held: string[]): void {
  const before = doc;
  const leaving = leaves();
  const pdf = reopened(bytes, opening);
  try {
    mustHold(pdf, held, true);
    drawLists(pdf);
    pdf.enableJournal();
    doc = pdf;
    boxes = readBoxes();
    cuts = leaving ? [OPENED] : [];
    // the number of one an undo took out may go to another object now
    for (const [key, n] of images) if (!isImage(pdf.newIndirect(n))) images.delete(key);
  } catch (error) {
    doc = before;
    pdf.destroy();
    throw error;
  }
  before?.destroy();
  for (const text of texts.values()) text.destroy();
  texts.clear();
  plain = [];
  original = bytes;
  savedAt = -1;
}

function opened(): mupdf.PDFDocument {
  if (!doc) throw new Error('no open document');
  return doc;
}

/** Runs `use` on page `index` and frees the page, and the annotations read from it, after. */
function withPage<T>(index: number, use: (page: mupdf.PDFPage) => T): T {
  const page = opened().loadPage(index);
  try {
    return use(page);
  } finally {
    for (const annot of [...(page._annots ?? []), ...(page._widgets ?? [])]) annot.destroy();
    page.destroy();
  }
}

/**
 * Draws page `index`, or only `clip` of it, at `scale` device pixels per
 * point, with its annotations unless `annots` is false, as opaque RGBA.
 */
export function render(index: number, scale: number, annots = true, clip?: Rect): { width: number; height: number; pixels: Uint8ClampedArray<ArrayBuffer> } {
  return withPage(index, (page) => {
    const matrix = mupdf.Matrix.scale(scale, scale);
    let pixmap: mupdf.Pixmap | undefined;
    let device: mupdf.DrawDevice | undefined;
    try {
      // toPixmap() draws on white too, but without an alpha channel; with one,
      // the pixels are already the RGBA that ImageData takes.
      // the pixmap covers the part drawn; the page drawn over it leaves the rest out
      const bounds = clip ? absoluteRect(index, clip) : page.getBounds();
      pixmap = new mupdf.Pixmap(mupdf.ColorSpace.DeviceRGB, mupdf.Rect.transform(bounds, matrix), true);
      pixmap.clear(255);
      device = new mupdf.DrawDevice(mupdf.Matrix.identity, pixmap);
      if (annots) {
        page.run(device, matrix);
      } else {
        page.runPageContents(device, matrix);
        page.runPageWidgets(device, matrix);
      }
      device.close();
      // getPixels() is a view into WASM memory, so it is copied before the pixmap goes
      return { width: pixmap.getWidth(), height: pixmap.getHeight(), pixels: pixmap.getPixels().slice() };
    } finally {
      device?.destroy();
      pixmap?.destroy();
    }
  });
}

/** The document's outline, or an empty list when it has none. */
export function outline(): OutlineNode[] {
  const nodes = (items: NonNullable<ReturnType<mupdf.Document['loadOutline']>>): OutlineNode[] =>
    items.map((item) => ({ title: item.title ?? '', open: item.open, children: nodes(item.down ?? []), ...destination(item.uri) }));
  return nodes(opened().loadOutline() ?? []);
}

/** The links on page `index` that lead somewhere this viewer can go. */
export function links(index: number): PageLink[] {
  return withPage(index, (page) =>
    page.getLinks().flatMap((link) => {
      try {
        const place = destination(link.getURI());
        return place.target || place.uri ? [{ rect: relative(index, link.getBounds()), ...place }] : [];
      } finally {
        link.destroy();
      }
    }),
  );
}

const NOWHERE: Destination = { target: null, uri: null };

/**
 * Where a link address leads. Addresses inside the document ("#page=3",
 * named places) become a page and height; of the others only web and mail
 * addresses are kept, so a PDF cannot hand the viewer a javascript: link.
 */
function destination(uri: string | undefined): Destination {
  if (!uri) return NOWHERE;
  if (URL.canParse(uri)) return { target: null, uri: isWeb(uri) ? uri : null };
  try {
    const { page, y } = opened().resolveLinkDestination(uri);
    if (page >= 0 && page < boxes.length) return { target: { page, y: Number.isFinite(y) ? y - boxes[page][1] : null }, uri: null };
  } catch {
    // a damaged destination leads nowhere
  }
  return NOWHERE;
}

/** Whether `uri` is a web or mail address. */
function isWeb(uri: string): boolean {
  return URL.canParse(uri) && ['http:', 'https:', 'mailto:'].includes(new URL(uri).protocol);
}

/** The structured text of page `index`, from the cache when it was used lately. */
function text(index: number): mupdf.StructuredText {
  let found = texts.get(index);
  if (found) texts.delete(index); // put back below as the newest
  else found = withPage(index, (page) => page.toStructuredText(''));
  texts.set(index, found);
  for (const [old, oldText] of texts) {
    if (texts.size <= KEEP_TEXTS) break;
    oldText.destroy();
    texts.delete(old);
  }
  return found;
}

/** Drops what is kept of the text of page `index`, which a text box or a field may have changed. */
function forget(index: number): void {
  texts.get(index)?.destroy();
  texts.delete(index);
  plain[index] = undefined;
}

type Glyph = { c: string; quad: mupdf.Quad };

/** A letter written over or joined to the one before it: an accent, or a vowel or a final consonant of Hangul apart from its syllable. */
const JOINED = /[\p{M}\u1160-\u11ff]/u;

/**
 * The page's text as lines of characters with their places. Hangul a PDF
 * keeps apart in its letters, as those made on a Mac may, is put together to
 * syllables (NFC), as everyone types them.
 */
function lines(page: mupdf.StructuredText): Glyph[][] {
  const all: Glyph[][] = [];
  page.walk({
    beginLine: () => all.push([]),
    onChar: (c, _origin, font, _size, at) => {
      font.destroy(); // walk() makes a font object for every character
      const line = all.at(-1);
      const last = line?.at(-1);
      const joined = last && JOINED.test(c) ? (last.c + c).normalize('NFC') : '';
      if (last && [...joined].length === 1) [last.c, last.quad] = [joined, quad(bounds([last.quad, at]))];
      else line?.push({ c: c.normalize('NFC'), quad: at });
    },
  });
  return all;
}

const isWordChar = (c: string | undefined) => c !== undefined && /[\p{L}\p{N}_]/u.test(c);

/**
 * Every match of `needle` on page `index`. A match does not run from one line
 * into the next; mupdf's own search does, but it gives no words around a match.
 */
export function find(index: number, needle: string, { matchCase, wholeWord }: FindOptions): FindHit[] {
  const fold = (s: string) => (matchCase ? s : s.toLowerCase());
  const wanted = fold(needle.normalize('NFC'));
  if (!wanted) return [];
  // The plain text, folded character by character as the lines are below, tells
  // cheaply whether the page can match at all; walking its characters costs far more.
  const all = pageText(index);
  if (!Array.from(all, fold).join('').includes(wanted)) return [];
  const hits: FindHit[] = [];
  for (const line of lines(text(index))) {
    // the folded line, and for each of its code units the character it came from
    let folded = '';
    const charAt: number[] = [];
    line.forEach((glyph, i) => {
      const f = fold(glyph.c);
      folded += f;
      for (let k = 0; k < f.length; k++) charAt.push(i);
    });
    for (let at = folded.indexOf(wanted); at >= 0; at = folded.indexOf(wanted, at + wanted.length)) {
      const first = charAt[at];
      const last = charAt[at + wanted.length - 1];
      if (wholeWord && (isWordChar(line[first - 1]?.c) || isWordChar(line[last + 1]?.c))) continue;
      const join = (from: number, to: number) => line.slice(Math.max(0, from), to).map((g) => g.c).join('');
      hits.push({
        rect: relative(index, bounds(line.slice(first, last + 1).map((g) => g.quad))),
        before: (first > BEFORE ? '…' : '') + join(first - BEFORE, first).trimStart(),
        match: join(first, last + 1),
        after: join(last + 1, last + 1 + AFTER) + (line.length > last + 1 + AFTER ? '…' : ''),
      });
    }
  }
  return hits;
}

/** PC판: page `index`'s plain text, which the app's MCP reads. */
export function pageText(index: number): string {
  return (plain[index] ??= text(index).asText().normalize('NFC'));
}

/** PC판: the words of page `index` in the order they are read, a line's end ending one, which a lecture's editor puts its marks on. */
export function words(index: number): { text: string; rects: Rect[] }[] {
  return lines(text(index)).flatMap((line) => {
    const found: Glyph[][] = [[]];
    for (const glyph of line) {
      if (/\s/.test(glyph.c)) found.push([]);
      else found.at(-1)!.push(glyph);
    }
    return found.filter((word) => word.length).map((word) => ({ text: word.map(({ c }) => c).join(''), rects: [relative(index, bounds(word.map(({ quad }) => quad)))] }));
  });
}

/** PC판: where the pictures of page `index` are, whose text the app's MCP reads. */
export function pageImages(index: number): Rect[] {
  const found: Rect[] = [];
  const page = withPage(index, (p) => p.toStructuredText('preserve-images'));
  try {
    page.walk({ onImageBlock: (bbox) => void found.push(relative(index, bbox)) });
  } finally {
    page.destroy();
  }
  return found;
}

/**
 * PC판: every place of `needle` on page `index`, in order, which the AI draws
 * on. Unlike find() it goes on over the end of a line, minds the case and
 * takes any run of spaces as one; where that finds none, the spaces do not
 * count at all, as a line can end in the middle of a word.
 */
export function textPlaces(index: number, needle: string): TextPlace[] {
  const all = lines(text(index));
  const places = (spaces: boolean): TextPlace[] => {
    const letters: { c: string; quad: mupdf.Quad | null; line: number }[] = [];
    const add = (c: string, quad: mupdf.Quad | null, line: number) => {
      if (/\s/.test(c)) {
        if (!spaces || !letters.length || letters.at(-1)!.c === ' ') return;
        [c, quad] = [' ', null];
      }
      letters.push({ c, quad, line });
    };
    all.forEach((line, i) => {
      // a joined letter (ﬁ) counts as the letters it stands for
      for (const glyph of line) for (const c of glyph.c.normalize('NFKC').split('')) add(c, glyph.quad, i);
      add(' ', null, i);
    });
    const joined = letters.map(({ c }) => c).join('');
    const wanted = needle.normalize('NFKC').replace(/\s+/g, spaces ? ' ' : '').trim();
    const found: TextPlace[] = [];
    if (!wanted) return found;
    for (let at = joined.indexOf(wanted); at >= 0; at = joined.indexOf(wanted, at + wanted.length)) {
      const end = at + wanted.length;
      const byLine = new Map<number, mupdf.Quad[]>();
      for (const { quad, line } of letters.slice(at, end)) if (quad) byLine.set(line, [...(byLine.get(line) ?? []), quad]);
      found.push({
        rects: [...byLine.values()].map((quads) => relative(index, bounds(quads))),
        around: `${joined.slice(Math.max(0, at - BEFORE), at)}[${wanted}]${joined.slice(end, end + AFTER)}`,
      });
    }
    return found;
  };
  const found = places(true);
  return found.length ? found : places(false);
}

/** Whether page `index` has text to select and mark, unlike a page scanned as a picture. */
export function hasText(index: number): boolean {
  return pageText(index).trim() !== '';
}

/**
 * The text between two points on page `index`: its rectangles and the text
 * itself. With `words` or `lines` the selection grows to whole words or lines.
 */
export function select(index: number, from: Point, to: Point, mode: SelectMode): Selection {
  const page = text(index);
  const [ox, oy] = boxes[index];
  let a: mupdf.Point = [from[0] + ox, from[1] + oy];
  let b: mupdf.Point = [to[0] + ox, to[1] + oy];
  if (mode !== 'chars') {
    // snap() answers with the selection's handles: its start edge in the
    // upper and lower left corners, its end edge in the right ones
    const q = page.snap(a, b, mode);
    a = [(q[0] + q[4]) / 2, (q[1] + q[5]) / 2];
    b = [(q[2] + q[6]) / 2, (q[3] + q[7]) / 2];
  } else {
    [a, b] = onRows(page, a, b);
  }
  return { rects: page.highlight(a, b, 500).map((q) => relative(index, bounds([q]))), text: page.copy(a, b) };
}

/**
 * A line of text as mupdf takes a point to be on it: within `half` its largest
 * letter of its `middle`, that of its first letter, which begins at `first`,
 * however tall the boxes of its letters are. A line that leans a little, as
 * those of a scanned page, goes down by `lean` for each point to the right.
 */
type Row = { middle: number; half: number; left: number; right: number; first: number; lean: number };
/** The box around a line that is not level, the size of its largest letter, and which way it goes. */
type Turned = { box: mupdf.Rect; size: number; dir: mupdf.Point };
type Rows = { level: Row[]; turned: Turned[] };
/** The lines of each page's text, read when text is first selected there. */
const rows = new WeakMap<mupdf.StructuredText, Rows>();

function rowsOf(page: mupdf.StructuredText): Rows {
  const known = rows.get(page);
  if (known) return known;
  const found: Rows = { level: [], turned: [] };
  rows.set(page, found);
  let dir: mupdf.Point = [1, 0];
  let quads: mupdf.Quad[] = [];
  let largest = 0;
  page.walk({
    beginLine: (_bbox, _wmode, way) => {
      dir = way;
      quads = [];
      largest = 0;
    },
    onChar: (_c, _origin, font, size, at) => {
      font.destroy(); // walk() makes a font object for every character
      quads.push(at);
      largest = Math.max(largest, size);
    },
    endLine: () => {
      if (!quads.length) return;
      const box = bounds(quads);
      const [first] = quads;
      if (Math.abs(dir[1]) < 0.1) found.level.push({ middle: (first[1] + first[5]) / 2, half: largest / 2, left: box[0], right: box[2], first: first[0], lean: dir[1] / dir[0] });
      else found.turned.push({ box, size: largest, dir });
    },
  });
  return found;
}

/**
 * PC판: `a` and `b`, the ends of a drag, one in the space between two lines at
 * the middle of the line it is nearest to: mupdf selects nothing, or text the
 * drag did not go over, from there. An end on a line stays where it is, and
 * both do in a drag on text that is not level, or along it from just beside
 * it. Only the lines the drag reaches sideways count, so those of the next
 * column do not. A drag that goes up or down by less than half a line, and
 * not from one line well onto another, stays on the line it began on.
 */
function onRows(page: mupdf.StructuredText, a: mupdf.Point, b: mupdf.Point): [mupdf.Point, mupdf.Point] {
  const { level, turned } = rowsOf(page);
  const [dx, dy] = [b[0] - a[0], b[1] - a[1]];
  const isTurned = ([x, y]: mupdf.Point) => turned.some(({ box: [x0, y0, x1, y1], size, dir }) => {
    const along = Math.abs(dx * dir[0] + dy * dir[1]) > Math.hypot(dx, dy) * 0.87;
    // the box of a slanting line reaches far beyond its letters
    if (!along && Math.abs(dir[0]) > 0.1) return false;
    const beside = along ? size : 0;
    return x > x0 - beside && x < x1 + beside && y > y0 - beside && y < y1 + beside;
  });
  if (isTurned(a) || isTurned(b)) return [a, b];
  const [x0, x1] = a[0] < b[0] ? [a[0], b[0]] : [b[0], a[0]];
  const reached = level.filter(({ left, right }) => left <= x1 && right >= x0);
  /** How far below the middle of `row` a place is. */
  const below = (row: Row, [x, y]: mupdf.Point) => y - row.middle - (x - row.first) * row.lean;
  /** The line nearest to `at`, none further off than `most` times half its height, or with `beside` one that ends before it. */
  const nearest = (at: mupdf.Point, most: number, beside: boolean): Row | null => {
    let row: Row | null = null;
    let best = Infinity;
    for (const each of reached) {
      if (beside && (at[0] < each.left - each.half || at[0] > each.right + each.half)) continue;
      const away = Math.abs(below(each, at));
      if (away >= best || away > each.half * most) continue;
      best = away;
      row = each;
    }
    return row;
  };
  const [aOn, bOn] = [nearest(a, 1, true), nearest(b, 1, true)];
  const start = aOn ?? nearest(a, 3, false);
  const other = bOn ?? nearest(b, 3, false);
  const slip = start ? Math.abs(below(start, b) - below(start, a)) : Infinity;
  const slips = start !== null && other !== start && slip < (aOn && bOn ? Math.abs(below(start, b) - below(bOn, b)) / 3 : start.half);
  const end = slips ? start : other;
  const placed = (at: mupdf.Point, on: Row | null, row: Row | null): mupdf.Point => (row && row !== on ? [at[0], at[1] - below(row, at)] : at);
  return [placed(a, aOn, start), placed(b, bOn, end)];
}

/** The smallest upright rectangle around some quads. */
function bounds(quads: mupdf.Quad[]): mupdf.Rect {
  const xs = quads.flatMap((q) => [q[0], q[2], q[4], q[6]]);
  const ys = quads.flatMap((q) => [q[1], q[3], q[5], q[7]]);
  return [Math.min(...xs), Math.min(...ys), Math.max(...xs), Math.max(...ys)];
}

function relative(index: number, [x0, y0, x1, y1]: mupdf.Rect): Rect {
  const [ox, oy] = boxes[index];
  return [x0 - ox, y0 - oy, x1 - ox, y1 - oy];
}

/** A place on page `index` in mupdf's page space. */
function absolute(index: number, [x, y]: Point): mupdf.Point {
  const [ox, oy] = boxes[index];
  return [x + ox, y + oy];
}

function absoluteRect(index: number, [x0, y0, x1, y1]: Rect): mupdf.Rect {
  return [...absolute(index, [x0, y0]), ...absolute(index, [x1, y1])];
}

// ---------- the pages themselves ----------

/** What the journal names a step of the pages, which an undo or a redo reads every page again after: "pages move". */
const PAGES = 'pages';
/** What a page takes from the page tree when it has none of its own. */
const INHERITED = ['Resources', 'MediaBox', 'CropBox', 'Rotate'];

/** Each page's box in mupdf's page space. */
function readBoxes(): mupdf.Rect[] {
  return Array.from({ length: opened().countPages() }, (_, i) => withPage(i, (page) => page.getBounds()));
}

function sizes(): PageSize[] {
  return boxes.map(([x0, y0, x1, y1]) => ({ width: x1 - x0, height: y1 - y0 }));
}

/**
 * Adds a blank page, deletes, turns or moves pages, as one step of the undo
 * history. Refused when the document's permissions do not allow assembling,
 * and deleting every page is refused.
 */
export function assemble(edit: PageEdit): Edited {
  mayAssemble(edit.op);
  switch (edit.op) {
    case 'blank': {
      const { at } = edit;
      return pageStep('blank', (pdf) => {
        // the size the page before it shows; first in the document, the size of the page after it
        const [x0, y0, x1, y1] = boxes[Math.max(at - 1, 0)];
        const page = pdf.addPage([0, 0, x1 - x0, y1 - y0], 0, {}, '');
        pdf.insertPage(at, page);
        page.destroy();
      });
    }
    case 'delete': {
      const pages = unique(edit.pages);
      // refused before the step begins, which would drop the steps an undo took back
      if (pages.length >= boxes.length) throw new Error('a document keeps at least one page');
      return pageStep('delete', (pdf) => {
        unlink(pdf, pages);
        cutting = true;
        for (const index of pages.reverse()) pdf.deletePage(index);
      });
    }
    case 'rotate': {
      const pages = unique(edit.pages);
      return pageStep('rotate', (pdf) => {
        for (const index of pages) {
          const page = pdf.findPage(index);
          const turns = Math.round(page.getInheritable('Rotate').asNumber() / 90) + 1;
          page.put('Rotate', (((turns % 4) + 4) % 4) * 90);
          page.destroy();
        }
      });
    }
    case 'move':
      return move(unique(edit.pages), edit.to);
  }
}

/** Puts `pages` at the place `to`, counted before they move. A move that leaves every page where it was makes no step. */
function move(pages: number[], to: number): Edited {
  // the place counted again without the pages that move
  const at = to - pages.filter((index) => index < to).length;
  if (pages.every((index, k) => index === at + k)) return edited([]);
  return pageStep('move', (pdf) => {
    const moving = pages.map((index) => pdf.findPage(index));
    // a page keeps what it takes from its parent in the page tree, which may be another one after the move
    for (const page of moving) {
      for (const key of INHERITED) {
        const value = page.getInheritable(key);
        if (page.get(key).isNull() && !value.isNull()) page.put(key, value);
      }
    }
    for (const index of [...pages].reverse()) pdf.deletePage(index);
    moving.forEach((page, k) => pdf.insertPage(at + k, page));
    moving.forEach((page) => page.destroy());
  });
}

/**
 * Makes the outline entries, and the links on the other pages, that lead to
 * `pages` lead nowhere. Done before the pages go: mupdf takes a destination
 * whose page is gone for the first page.
 */
function unlink(pdf: mupdf.PDFDocument, pages: number[]): void {
  const gone = new Set(pages.map((index) => pdf.findPage(index).asIndirect()));
  const leadsAway = (dest: mupdf.PDFObject): boolean => {
    if (dest.isArray()) return gone.has(dest.get(0).asIndirect());
    if (!dest.isString() && !dest.isName()) return false;
    const name = dest.isString() ? dest.asString() : dest.asName();
    return pages.includes(destination(`#nameddest=${encodeURIComponent(name)}`).target?.page ?? -1);
  };
  const strip = (item: mupdf.PDFObject): void => {
    // paths from the item itself, as get() on a missing object throws
    const goTo = item.get('A', 'S').asName() === 'GoTo';
    if (!leadsAway(goTo ? item.get('A', 'D') : item.get('Dest'))) return;
    item.delete('Dest');
    item.delete('A');
  };
  // the outline, an entry once each, as a damaged file may loop
  const seen = new Set<number>();
  const stack = [pdf.getTrailer().get('Root', 'Outlines', 'First')];
  while (stack.length) {
    const item = stack.pop()!;
    if (!item.isDictionary() || seen.has(item.asIndirect())) continue;
    seen.add(item.asIndirect());
    strip(item);
    stack.push(item.get('Next'), item.get('First'));
  }
  boxes.forEach((_, index) => {
    if (pages.includes(index)) return;
    pdf.findPage(index).get('Annots').forEach((annot) => {
      if (annot.isDictionary() && annot.get('Subtype').asName() === 'Link') strip(annot);
    });
  });
}

/** Page numbers once each, in order. */
function unique(pages: number[]): number[] {
  return [...new Set(pages)].sort((a, b) => a - b);
}

/**
 * Keys of an annotation that point to its page, to other annotations or
 * places, or into its document's structure, which would take pages of that
 * document along: graftAnnots leaves them out, and joins again those it can.
 */
const TIES = new Set(['P', 'Popup', 'Parent', 'IRT', 'A', 'AA', 'Dest', 'StructParent']);

/**
 * Copies the annotations of page `from` of another PDF onto page `to`, which
 * map.graftPage leaves out, and counts in `left` those it leaves out: form
 * fields, whose form stays in the other PDF, and links other than to web and
 * mail addresses.
 */
function graftAnnots(pdf: mupdf.PDFDocument, map: mupdf.PDFGraftMap, from: mupdf.PDFObject, to: mupdf.PDFObject, left: LeftOut): void {
  const pairs: { source: mupdf.PDFObject; copy: mupdf.PDFObject }[] = [];
  /** The copies, by the object number of their source. */
  const copies = new Map<number, mupdf.PDFObject>();
  from.get('Annots').forEach((source) => {
    if (!source.isDictionary()) return;
    const kind = source.get('Subtype').asName();
    const uri = source.get('A', 'URI');
    if (kind === 'Widget') {
      left.fields++;
      return;
    }
    if (kind === 'Link' && !isWeb(uri.asString())) {
      left.links++;
      return;
    }
    const dict = pdf.newDictionary();
    source.forEach((value, key) => {
      if (!TIES.has(String(key))) dict.put(key, map.graftObject(value));
    });
    dict.put('P', to);
    if (kind === 'Link') dict.put('A', { S: 'URI', URI: map.graftObject(uri) });
    const copy = pdf.addObject(dict);
    pairs.push({ source, copy });
    if (source.isIndirect()) copies.set(source.asIndirect(), copy);
  });
  // a note with its popup, and a reply with what it answers
  for (const { source, copy } of pairs) {
    for (const key of ['Popup', 'Parent', 'IRT']) {
      const other = copies.get(source.get(key).asIndirect());
      if (other) copy.put(key, other);
    }
  }
  if (pairs.length) to.put('Annots', pairs.map(({ copy }) => copy));
}

/**
 * Puts every page of another PDF in at the place `at`, with its annotations,
 * as one step of the undo history. `password` opens a locked one; one that
 * does not allow copying needs its owner password (DESIGN 「쪽 관리」).
 */
export function insert(at: number, data: ArrayBuffer | Uint8Array, password: string): Inserted {
  mayAssemble('insert');
  let source: mupdf.PDFDocument | null = null;
  try {
    const file = mupdf.Document.openDocument(data, 'application/pdf');
    source = file.asPDF();
    if (!source) file.destroy();
  } catch {
    // a file that mupdf cannot read counts as broken
  }
  if (!source) return { ok: false, reason: 'broken' };
  const from = source;
  try {
    let level = from.authenticatePassword(password);
    // a wrong owner password of a file anyone can open leaves its key wrong, which its empty password puts back
    if (!level && !from.needsPassword()) level = from.authenticatePassword('');
    if (!level) return { ok: false, reason: 'password' };
    if (!(level & 4) && !from.hasPermission('copy')) return { ok: false, reason: 'denied' };
    repairNow(from);
    let count = 0;
    try {
      recount(from);
      count = from.countPages();
    } catch {
      // a page tree that mupdf cannot read counts as broken
    }
    if (!count) return { ok: false, reason: 'broken' };
    if (access().encrypted) fillEmpty(from);
    const left: LeftOut = { fields: 0, links: 0 };
    const edited = pageStep('insert', (pdf) => {
      // the map copies what the pages share, as fonts, only once
      const map = pdf.newGraftMap();
      try {
        for (let k = 0; k < count; k++) map.graftPage(at + k, from, k);
        // all found before any changes, as mupdf reads the whole page tree again after a change
        const pages = Array.from({ length: count }, (_, k) => pdf.findPage(at + k));
        pages.forEach((page, k) => graftAnnots(pdf, map, from.findPage(k), page, left));
      } finally {
        map.destroy();
      }
    });
    return { ok: true, count, left, ...edited };
  } finally {
    from.destroy();
  }
}

/**
 * A new PDF of `pages`, in that order, with the passwords and permissions of
 * the document (DESIGN 「쪽 관리」): a copy of the document as it is now loses
 * its other pages, and saving it with garbage collection leaves their
 * content out of the file. The open document and its history stay as they are.
 */
export function extract(pages: number[]): Uint8Array<ArrayBuffer> {
  mayAssemble('extract');
  return saveCopy('keep', (copy) => copy.rearrangePages(pages));
}

/** Refuses a change of the pages when the document's permissions do not allow assembling. */
function mayAssemble(name: string): void {
  if (!allows(access().denied, 'assemble')) throw new Error(`${name} is not allowed`);
}

/** Runs `run` as one step of the undo history. */
function pageStep(name: string, run: (pdf: mupdf.PDFDocument) => void): Edited {
  journaled(`${PAGES} ${name}`, run);
  return repaged();
}

/** Runs `run` as one step of the undo history named `name`, which leaves no step when it changes nothing. */
function journaled<T>(name: string, run: (pdf: mupdf.PDFDocument) => T): T {
  const pdf = opened();
  // only a step after an undo drops steps, so the journal, which reads every step's name, is read only then
  const before = pdf.canRedo() ? pdf.getJournal().position : -1;
  cutting = false;
  pdf.beginOperation(name);
  let result: T;
  try {
    result = run(pdf);
  } catch (error) {
    pdf.abandonOperation();
    dropSaves(before);
    throw error;
  }
  pdf.endOperation();
  dropSaves(before);
  if (cutting) cuts.push(pdf.getJournal().position);
  return result;
}

/** Reads every page's box again after the pages changed, and forgets their text. */
function repaged(): Edited {
  const pdf = opened();
  dropPageMap(pdf); // which an undo is not known to do
  for (const text of texts.values()) text.destroy();
  texts.clear();
  plain = [];
  boxes = readBoxes();
  return { ...edited([]), sizes: sizes() };
}

// ---------- saving ----------

/** The bit of each grant in a file's permissions (/P). */
const BITS: Record<Grant, number> = { print: 4, edit: 8, copy: 16, annotate: 32, form: 256, assemble: 1024, 'print-hq': 2048 };
/** Reading the text out loud, which a new lock always grants. */
const ACCESSIBILITY = 512;

/** The passwords of the open file, read from its encryption dictionary. */
function readLock(): FileLock {
  if (!access().encrypted) return UNLOCKED;
  const bits = opened().getTrailer().get('Encrypt', 'P').asNumber();
  // a file that asks for no password to open is opened with ''
  return { encrypted: true, open: opening !== '', allow: GRANTS.filter((grant) => bits & BITS[grant]) };
}

/** The file's passwords after a save that does `security` to them. */
function lockAfter(security: Security): FileLock {
  if (security === 'keep') return lock;
  if (security === 'none') return UNLOCKED;
  return { encrypted: true, open: security.user !== '', allow: security.allow };
}

/** The save options that do `security` to the file's passwords. */
function encryption(security: Security): string {
  if (security === 'keep' || security === 'none') return `encrypt=${security}`;
  const { user, owner, allow } = security;
  // an empty owner password would let anyone lift the limits, and a comma ends an option
  if (!owner || `${user}${owner}`.includes(',')) throw new Error('the passwords cannot be put on');
  const bits = allow.reduce((sum, grant) => sum | BITS[grant], ACCESSIBILITY);
  return `encrypt=aes-256,user-password=${user},owner-password=${owner},permissions=${bits}`;
}

/** Refuses to change the passwords of a locked file to anyone but its owner. */
function mayLock(security: Security): void {
  if (security !== 'keep' && !locks().changeable) throw new Error('only the owner changes the passwords');
}

/**
 * The largest file saved whole, in bytes (PC판). mupdf's memory of 2GB does
 * not hold a copy of a larger one and what is written of it, whose buffer
 * grows from 368MB to 552MB at once; trying leaves too little room for a save
 * of only what changed too.
 */
const COPIED = 360_000_000;

/**
 * Saves the document as it is now into a copy of the file it came from, the
 * whole file anew with `security` done to its passwords, once `ready` readied
 * the copy. Saving the open document itself would change it in place and leave
 * its undo unable to take back the steps before the save (DESIGN 「저장」); the
 * open document and its history stay as they are. Throws when the bytes do not
 * hold what the copy did.
 */
function saveCopy(security: Security, ready: (copy: mupdf.PDFDocument) => void): Uint8Array<ArrayBuffer> {
  if (original!.byteLength > COPIED) throw new Error('the file is too large to be saved whole');
  const options = encryption(security);
  const copy = reopened(original!, opening);
  let bytes: Uint8Array<ArrayBuffer>;
  let held: string[];
  try {
    repairNow(copy);
    const root = transplant(opened().getTrailer().get('Root'), opened(), copy);
    // the trailer is asked for after the root is there: the copy's first change gives it a new one
    copy.getTrailer().put('Root', root);
    ready(copy);
    sweep(copy);
    // told before anything is taken out, which must not touch the pages
    held = holdings(copy, true);
    if (dropGone(copy)) sweep(copy);
    if (lockAfter(security).encrypted) fillEmpty(copy);
    bytes = written(copy, options);
  } finally {
    copy.destroy();
  }
  // read only now, as a large file and its copy take much memory together
  verify(bytes, security, held, true);
  return bytes;
}

/** A document of its own of `bytes`, which `password` opens. */
function reopened(bytes: ArrayBuffer | Uint8Array, password: string): mupdf.PDFDocument {
  const pdf = mupdf.Document.openDocument(bytes, 'application/pdf').asPDF()!;
  if (pdf.authenticatePassword(password)) return pdf;
  pdf.destroy();
  throw new Error('the password does not open the file');
}

/**
 * Puts a blank in the empty streams of `pdf`, as the drawing of a check box
 * that is off, before it goes into a file with passwords: mupdf writes what
 * its memory happens to hold for an empty one it encrypts with AES (PC판).
 */
function fillEmpty(pdf: mupdf.PDFDocument): void {
  for (let n = 1, count = pdf.countObjects(); n < count; n++) {
    const obj = pdf.newIndirect(n);
    // an empty one that is encrypted takes up to 32 bytes
    if (obj.isStream() && obj.get('Length').asNumber() <= 32 && !obj.readRawStream().getLength()) obj.writeStream(' ');
    obj.destroy();
  }
}

/** The bytes mupdf writes for `pdf` with save options `options`. */
function written(pdf: mupdf.PDFDocument, options: string): Uint8Array<ArrayBuffer> {
  const buffer = pdf.saveToBuffer(options);
  try {
    return buffer.asUint8Array().slice();
  } finally {
    buffer.destroy();
  }
}

/** Takes out of `pdf` every object its trailer does not lead to. mupdf's own garbage collection follows each object into the next, and has no room for a chain of thousands. */
function sweep(pdf: mupdf.PDFDocument): void {
  const count = pdf.countObjects();
  const used = new Set<number>();
  const look = (obj: mupdf.PDFObject) => {
    for (const [, n] of obj.toString().matchAll(/(\d+) \d+ R\b/g)) used.add(Number(n));
  };
  look(pdf.getTrailer());
  // the set grows as the objects lead to others, which the loop reaches too
  for (const n of used) if (n < count) look(pdf.newIndirect(n).resolve());
  for (let n = 1; n < count; n++) if (!used.has(n)) pdf.deleteObject(n);
}

/**
 * Takes out of `pdf` the pages it no longer has and the annotations no page
 * lists any more, which its tags, form, first view and replies to a note
 * still lead to, with what these say of them (PC판). `pdf` holds only what its
 * trailer leads to. Gives whether there was any.
 */
function dropGone(pdf: mupdf.PDFDocument): boolean {
  const kept = pagesIn(pdf);
  const pages = new Set(kept.map((page) => page.asIndirect()));
  const annots: mupdf.PDFObject[] = [];
  for (const page of kept) page.get('Annots').forEach((annot) => annot.isDictionary() && annots.push(annot));
  const listed = new Set(annots.filter((annot) => annot.isIndirect()).map((annot) => annot.asIndirect()));
  const gone = new Set<number>();
  for (let n = 1; n < pdf.countObjects(); n++) {
    const obj = pdf.newIndirect(n);
    if (!obj.isDictionary()) continue;
    if (obj.get('Type').asName() === 'Page' && !pages.has(n)) {
      gone.add(n);
      obj.get('Annots').forEach((annot) => {
        if (annot.isIndirect() && !listed.has(annot.asIndirect())) gone.add(annot.asIndirect());
      });
    } else if (obj.get('Rect').isArray() && !listed.has(n) && !['', 'Widget', 'Popup'].includes(obj.get('Subtype').asName())) {
      gone.add(n);
    }
  }
  // a field may not list a box that has its value
  const holders = holdersOf(annots);
  for (const n of holders) gone.delete(n);
  if (!gone.size) return false;

  const isGone = (obj: mupdf.PDFObject) => obj.isIndirect() && gone.has(obj.asIndirect());
  for (const n of listed) {
    const annot = pdf.newIndirect(n);
    if (!isGone(annot.get('IRT'))) continue;
    annot.delete('IRT');
    annot.delete('RT');
  }
  const root = pdf.getTrailer().get('Root');
  if (isGone(root.get('OpenAction', 0)) || isGone(root.get('OpenAction', 'D', 0))) root.delete('OpenAction');
  dropFields(root.get('AcroForm'), gone, holders);
  try {
    dropTags(root.get('StructTreeRoot'), gone);
  } catch {
    root.delete('StructTreeRoot'); // one that cannot be gone through might still tell of the pages
  }
  for (const n of gone) pdf.deleteObject(n); // what still points to one points to nothing
  return true;
}

/**
 * The values the tree at `root` leads to, which `valuesOf` tells of each of
 * its nodes; a node once, as a damaged file may loop. `leadsTo` tells whether
 * a kid of a node is of the tree.
 */
function walkTree(root: mupdf.PDFObject, valuesOf: (node: mupdf.PDFObject) => mupdf.PDFObject[], leadsTo: (node: mupdf.PDFObject, kid: mupdf.PDFObject) => boolean = () => true): mupdf.PDFObject[] {
  const seen = new Set<number>();
  const found: mupdf.PDFObject[] = [];
  const stack = [root];
  while (stack.length) {
    const node = stack.pop()!;
    if (!node.isDictionary() || seen.has(node.asIndirect())) continue;
    if (node.isIndirect()) seen.add(node.asIndirect());
    found.push(...valuesOf(node));
    const kids: mupdf.PDFObject[] = [];
    node.get('Kids').forEach((kid) => leadsTo(node, kid) && kids.push(kid));
    stack.push(...kids.reverse());
  }
  return found;
}

/** Every page `pdf` has, those kept out of sight last. */
const pagesIn = (pdf: mupdf.PDFDocument) => [...leavesOf(pdf), ...templatesOf(pdf)];

/** The pages the page tree of `pdf` leads to, in order: also those past the number of them it tells (Count), which mupdf does not see, those written straight into it and those under a page. */
function leavesOf(pdf: mupdf.PDFDocument): mupdf.PDFObject[] {
  const root = pdf.getTrailer().get('Root', 'Pages');
  const isLeaf = (node: mupdf.PDFObject) => (node === root ? !node.get('Kids').isArray() : isPage(node));
  // what a page has as Kids may be its annotations
  return walkTree(root, (node) => (isLeaf(node) ? [node] : []), (node, kid) => !isLeaf(node) || (kid.isDictionary() && ['Page', 'Pages'].includes(kid.get('Type').asName())));
}

/** The pages kept out of sight in `pdf` for its scripts to put in (Templates). */
function templatesOf(pdf: mupdf.PDFDocument): mupdf.PDFObject[] {
  return walkTree(pdf.getTrailer().get('Root', 'Names', 'Templates'), (node) => {
    const names = node.get('Names');
    return Array.from({ length: names.length >> 1 }, (_, i) => names.get(i * 2 + 1)).filter((page) => page.isDictionary());
  });
}

/** The numbers of the form fields among `annots`, which may have boxes under them, and of the fields they are in. */
function holdersOf(annots: mupdf.PDFObject[]): Set<number> {
  const holders = new Set<number>();
  for (const annot of annots) {
    if (annot.get('Subtype').asName() !== 'Widget') continue;
    for (let at = annot; at.isDictionary() && !holders.has(at.asIndirect()); at = at.get('Parent')) if (at.isIndirect()) holders.add(at.asIndirect());
  }
  return holders;
}

/** Takes the boxes in `gone` out of the fields of `form`, and the fields left without any but those in `holders`, which `gone` then has too. */
function dropFields(form: mupdf.PDFObject, gone: Set<number>, holders: Set<number>): void {
  const seen = new Set<number>(); // a damaged file may loop
  const prune = (parent: mupdf.PDFObject, key: string): number => {
    const fields: mupdf.PDFObject[] = [];
    parent.get(key).forEach((field) => fields.push(field));
    const kept = fields.filter((field) => {
      const n = field.asIndirect();
      if (gone.has(n)) return false;
      if (!field.isDictionary() || !field.get('Kids').length || seen.has(n)) return true;
      if (n) seen.add(n);
      if (prune(field, 'Kids') || holders.has(n)) return true;
      if (n) gone.add(n);
      return false;
    });
    if (kept.length < fields.length) parent.put(key, kept);
    return kept.length;
  };
  if (form.isDictionary()) prune(form, 'Fields');
}

/** The deepest tags gone through, deeper than any document's. */
const TAGS_DEEP = 1000;

/**
 * Takes the tags of what is in `gone` out of the tree of tags `root`, which
 * `gone` then has too: an element whose content all went goes, and one that
 * lost some goes without the texts that stand for all of it.
 */
function dropTags(root: mupdf.PDFObject, gone: Set<number>): void {
  const seen = new Set<number>(); // a damaged file may loop
  /** What is left of `element`: all of it, some or nothing. */
  const prune = (element: mupdf.PDFObject, depth: number): 'all' | 'some' | 'none' => {
    if (depth > TAGS_DEEP) throw new Error('the tags are too deep');
    const n = element.asIndirect();
    if (n && seen.has(n)) return 'all';
    if (n) seen.add(n);
    const away = gone.has(element.get('Pg').asIndirect());
    const content = element.get('K');
    const kids: mupdf.PDFObject[] = [];
    if (content.isArray()) content.forEach((kid) => kids.push(kid));
    else if (!content.isNull()) kids.push(content);
    let whole = !away || kids.length > 0;
    const kept = kids.filter((kid) => {
      let left: 'all' | 'some' | 'none' = 'all';
      if (!kid.isDictionary()) left = away ? 'none' : 'all'; // content of the element's own page
      else if (['MCR', 'OBJR'].includes(kid.get('Type').asName())) {
        const page = kid.get('Pg');
        if (gone.has(kid.get('Obj').asIndirect()) || (page.isNull() ? away : gone.has(page.asIndirect()))) left = 'none';
      } else left = prune(kid, depth + 1);
      if (left !== 'all') whole = false;
      return left !== 'none';
    });
    if (whole) return 'all';
    if (!kept.length && depth) {
      if (n) gone.add(n);
      return 'none';
    }
    element.put('K', kept);
    for (const key of ['ActualText', 'Alt', 'E', 'T']) element.delete(key);
    if (away) element.delete('Pg');
    return 'some';
  };
  if (root.isDictionary()) prune(root, 0);
}

/**
 * Puts a copy of `root`, an object of `from`, and of all it leads to in `to`.
 * mupdf's graftObject follows each object into the next, and gives up some
 * 250 deep, as in a long outline or pages that link each to the next: it then
 * throws, or leaves objects out without a word. It also throws at a reference
 * past the last object, which is null in PDF.
 */
function transplant(root: mupdf.PDFObject, from: mupdf.PDFDocument, to: mupdf.PDFDocument): mupdf.PDFObject {
  const count = from.countObjects();
  const copies = new Map<number, mupdf.PDFObject>();
  const copyOf = (obj: mupdf.PDFObject): mupdf.PDFObject => {
    if (obj.isIndirect()) {
      const n = obj.asIndirect();
      if (n >= count) return to.newNull();
      if (!copies.has(n)) copies.set(n, to.createObject());
      return copies.get(n)!;
    }
    // a value that leads nowhere is copied whole; one that only looks so, as a text of 「1 0 R」, piece by piece
    if (!/\d R\b/.test(obj.toString(true))) return to.graftObject(obj);
    const copy = obj.isArray() ? to.newArray() : to.newDictionary();
    if (obj.isArray()) obj.forEach((value) => copy.push(copyOf(value)));
    else if (obj.isDictionary()) obj.forEach((value, key) => copy.put(key, copyOf(value)));
    else return to.graftObject(obj);
    return copy;
  };
  const moved = copyOf(root);
  // the map grows as the objects copied lead to others, which the loop reaches too
  for (const [n, copy] of copies) {
    const obj = from.newIndirect(n);
    copy.writeObject(copyOf(obj.resolve()));
    if (obj.isStream()) {
      const data = obj.readRawStream();
      copy.writeRawStream(data);
      data.destroy();
    }
    obj.destroy();
  }
  return moved;
}

/**
 * What a save must hold: how many pages, and a line for each, those out of
 * sight too: its turn and its annotations and form fields with their texts
 * and values. `numbered` tells pages and annotations by their object numbers
 * too, which sets apart pages that look alike.
 */
function holdings(pdf: mupdf.PDFDocument, numbered: boolean): string[] {
  const id = (obj: mupdf.PDFObject) => (numbered ? obj.asIndirect() : 0);
  const isBare = (contents: mupdf.PDFObject) => !contents.isStream() && !contents.isArray(); // or lost, which a save may leave out
  const count = pdf.countPages();
  // those mupdf finds too, should pagesIn() miss one
  const pages = [...Array.from({ length: count }, (_, index) => pdf.findPage(index)), ...pagesIn(pdf)];
  const told = pages.map((page) => {
    const line: (string | number | boolean)[] = [id(page), page.getInheritable('Rotate').asNumber(), isBare(page.get('Contents'))];
    page.get('Annots').forEach((annot) => {
      if (!annot.isDictionary()) return; // one that leads nowhere, which a save may leave out
      const value = annot.getInheritable('V');
      line.push(id(annot), annot.get('Subtype').asName(), annot.get('Contents').asString(), value.asString(), value.asName(), annot.get('AS').asName());
    });
    page.destroy();
    return JSON.stringify(line);
  });
  return [String(count), ...told];
}

/** Throws unless `bytes`, saved with `security` done to the passwords, open again and hold what `held` tells. */
function verify(bytes: Uint8Array, security: Security, held: string[], numbered: boolean): void {
  const file = reopened(bytes, security === 'keep' ? opening : security === 'none' ? '' : security.user);
  try {
    mustHold(file, held, numbered);
  } finally {
    file.destroy();
  }
}

/** Throws unless `pdf` holds what `held` tells. */
function mustHold(pdf: mupdf.PDFDocument, held: string[], numbered: boolean): void {
  const found = holdings(pdf, numbered);
  if (found.length !== held.length || found.some((line, index) => line !== held[index])) throw new Error('the saved file lacks changes');
}

/** Saves the document with `security` done to its passwords; `flatten` draws the annotations into the pages. */
function saveAs(security: Security, flatten: boolean): Uint8Array<ArrayBuffer> {
  return saveCopy(security, (copy) => {
    dropDeadDests(copy);
    if (flatten) copy.bake(true, false);
  });
}

/**
 * Takes out the named destinations that lead to a page the document no longer
 * has: while one leads there, the deleted page stays in the file (DESIGN
 * 「목차와 지운 쪽」).
 */
function dropDeadDests(copy: mupdf.PDFDocument): void {
  const pages = new Set(pagesIn(copy).map((page) => page.asIndirect()));
  const dead = (dest: mupdf.PDFObject): boolean => {
    const place = dest.isDictionary() ? dest.get('D') : dest;
    if (!place.isArray()) return false;
    const page = place.get(0);
    return page.isIndirect() && !pages.has(page.asIndirect());
  };
  // the dictionary of names of PDF 1.1
  const dests = copy.getTrailer().get('Root', 'Dests');
  const gone: (string | number)[] = [];
  dests.forEach((dest, name) => dead(dest) && gone.push(name));
  for (const name of gone) dests.delete(name);
  // the name tree, a node once each, as a damaged file may loop
  const seen = new Set<number>();
  const stack = [copy.getTrailer().get('Root', 'Names', 'Dests')];
  while (stack.length) {
    const node = stack.pop()!;
    if (!node.isDictionary() || seen.has(node.asIndirect())) continue;
    if (node.isIndirect()) seen.add(node.asIndirect());
    node.get('Kids').forEach((kid) => stack.push(kid));
    const names = node.get('Names');
    const kept: mupdf.PDFObject[] = [];
    for (let i = 0; i + 1 < names.length; i += 2) if (!dead(names.get(i + 1))) kept.push(names.get(i), names.get(i + 1));
    if (kept.length < names.length) node.put('Names', kept);
  }
}

/**
 * The bytes of the document as it is now. `security` null puts on the
 * passwords set with secure(), else keeps the file's. `flatten` draws the
 * annotations into the pages, for a copy only: commit() then has nothing to take.
 * 'signed' in place of the bytes, with `asks`, when they would break the
 * digital signature of the file they go over (PC판).
 */
export function save(security: Security | null, flatten: boolean, inPlace?: boolean): Uint8Array<ArrayBuffer> | Appended;
export function save(security: Security | null, flatten: boolean, inPlace: boolean | undefined, asks: boolean | undefined): Uint8Array<ArrayBuffer> | Appended | 'signed';
export function save(security: Security | null, flatten: boolean, inPlace = false, asks = false): Uint8Array<ArrayBuffer> | Appended | 'signed' {
  const chosen = security ?? pending ?? 'keep';
  mayLock(chosen);
  if (flatten && !allows(access().denied, 'annotate')) throw new Error('flattening is not allowed');
  // over the document's own file, only what changed is written after it (PC판)
  let incremental: Uint8Array<ArrayBuffer> | Appended | null = null;
  let whole: Uint8Array<ArrayBuffer> | null = null;
  const leaving = leaves();
  const large = original!.byteLength > COPIED;
  const breaks = asks && signed;
  if (!flatten && chosen === 'keep') {
    if (inPlace && leaving && !large && onDisk >= 0) {
      if (breaks) return 'signed';
      // anew, without what was taken out; when that fails, as for want of memory, saving with it left goes before not saving
      try {
        whole = saveAs(chosen, false);
      } catch {
        incremental = appended();
      }
    } else if (inPlace) {
      incremental = appended();
    }
    // one too large to be written anew goes whole with what changed after it, as to another file; a copy, as the document stays open from it
    if (!incremental && large) incremental = grown()?.slice() ?? null;
  }
  if (breaks && !incremental) return 'signed';
  const bytes = incremental ?? whole ?? saveAs(chosen, flatten);
  saving = flatten ? null : { position: opened().getJournal().position, security: chosen, waited: pending, incremental: incremental !== null, left: incremental !== null && leaving };
  return bytes;
}

/**
 * The save options of 파일 크기 줄이기, lossless only: objects nothing uses
 * go, objects and streams of the same bytes become one, every stream kept
 * unfiltered is deflated as hard as it goes (a picture of one bit per pixel
 * with CCITT G4), and the other objects are packed into object streams.
 * Streams filtered already, as JPEG pictures, are copied as they are.
 */
const SMALLER = 'garbage=4,compress,compression-effort=100,objstms';

/**
 * A smaller copy of the document as it is now, with the passwords the next
 * save puts on (파일 크기 줄이기). Like a flattened copy, it is not taken as
 * the file: later saves start from the file, as the document goes by it.
 */
export function compress(): Uint8Array<ArrayBuffer> {
  const security = pending ?? 'keep';
  // packed from a file saved whole: mupdf loses streams when it packs a document changed since it was read
  const whole = reopened(
    saveCopy('keep', (copy) => {
      dropDeadDests(copy);
      if (lockAfter(security).encrypted) fillEmpty(copy);
    }),
    opening,
  );
  let bytes: Uint8Array<ArrayBuffer>;
  let held: string[];
  try {
    held = holdings(whole, false);
    bytes = written(whole, `${SMALLER},${encryption(security)}`);
  } finally {
    whole.destroy();
  }
  verify(bytes, security, held, false);
  return bytes;
}

/**
 * Takes the bytes of the last save, once written, as the file: later saves
 * start from them, the history counts from the step they saved, and the
 * passwords they put on are the file's.
 */
export function commit(data: ArrayBuffer | Uint8Array): Committed {
  if (!saving) throw new Error('nothing was saved');
  const { position, security, waited, incremental, left } = saving;
  saving = null;
  // after only what changed was written, the file is the bytes the document
  // opened again from (appended()); after a whole file, the document's own
  // bytes are no longer its file
  if (incremental) {
    onDisk = original!.byteLength;
    // told once: the file has it from now on
    cuts = cuts.filter((cut) => cut !== OPENED);
  } else {
    original = data;
    onDisk = -1;
    signed = false; // it is broken now
  }
  savedAt = position;
  if (pending === waited) pending = null; // others set while the save was written wait for the next
  lock = lockAfter(security);
  if (security === 'none') opening = '';
  if (typeof security === 'object') {
    opening = security.user;
    owner = true; // who put the passwords on knows the owner password
  }
  return { history: history(), lock, left };
}

/** Whether the document's form has a signature field that is signed. */
function isSigned(): boolean {
  const seen = new Set<number>(); // a damaged file may loop
  const look = (field: mupdf.PDFObject): boolean => {
    if (!field.isDictionary() || seen.has(field.asIndirect())) return false;
    if (field.isIndirect()) seen.add(field.asIndirect());
    if (field.getInheritable('FT').asName() === 'Sig' && field.get('V').isDictionary()) return true;
    let found = false;
    field.get('Kids').forEach((kid) => (found ||= look(kid)));
    return found;
  };
  let found = false;
  opened().getTrailer().get('Root', 'AcroForm', 'Fields').forEach((field) => (found ||= look(field)));
  return found;
}

/** Sets the passwords the next save puts on; 'keep' keeps the file's own. */
export function secure(security: Security): History {
  mayLock(security);
  encryption(security); // refuses passwords the save could not put on
  pending = security === 'keep' ? null : security;
  return history();
}

export function locks(): Locks {
  return { file: lock, next: pending && lockAfter(pending), changeable: !lock.encrypted || owner };
}

/** The document as it is now with the file's passwords, to keep in this browser until it is saved. */
export function snapshot(): Uint8Array<ArrayBuffer> {
  return saveAs('keep', false);
}

/** The kinds of annotations a class kept as a lecture has as strokes. */
const WRITTEN = new Set(['Ink', 'Highlight', 'Underline', 'Squiggly', 'StrikeOut']);

/** The annotations of `page` written by hand or marking text, each by its place among them all and by what it looks like in the file. */
function writtenOn(page: mupdf.PDFPage): { nth: number; ref: number; opacity: number; look: string }[] {
  return page.getAnnotations().flatMap((annot, nth) => {
    if (!WRITTEN.has(annot.getType()) || annot.getFlags() & UNSEEN || !annot.getColor().length) return [];
    const object = annot.getObject();
    const look = ['Subtype', 'InkList', 'QuadPoints', 'C', 'BS', 'CA'].map((key) => object.get(key).toString(true)).join();
    return [{ nth, ref: refOf(annot), opacity: annot.getOpacity(), look }];
  });
}

/**
 * The document as it is now for a class kept as a lecture (PC판), without
 * the lines and the marks on text its file does not have yet, and those of
 * each page. They are told by what they look like, as a save may number
 * them anew.
 */
export function lecture(): Lecture {
  const now = boxes.map((_, index) => withPage(index, writtenOn));
  if (history().dirty) {
    const looks = new Map<string, number>();
    const file = reopened(original!, opening);
    try {
      repairNow(file);
      recount(file);
      for (let i = 0; i < file.countPages(); i++) {
        const page = file.loadPage(i) as mupdf.PDFPage;
        for (const { look } of writtenOn(page)) looks.set(look, (looks.get(look) ?? 0) + 1);
        page.destroy();
      }
    } finally {
      file.destroy();
    }
    for (const [i, written] of now.entries()) {
      now[i] = written.filter(({ look }) => {
        const left = looks.get(look) ?? 0;
        looks.set(look, left - 1);
        return left <= 0;
      });
    }
  } else {
    now.fill([]);
  }
  const bytes = saveCopy('keep', (copy) => {
    dropDeadDests(copy);
    for (const [i, written] of now.entries()) {
      if (!written.length) continue;
      const page = copy.loadPage(i) as mupdf.PDFPage;
      // the page's own list, which grows shorter
      const annots = [...page.getAnnotations()];
      for (const { nth } of written) page.deleteAnnotation(annots[nth]);
    }
  });
  return { bytes, unsaved: now.map((written) => written.map(({ ref, opacity }) => ({ ref, opacity }))) };
}

/** The steps since the last save, when none of them was undone past it, and whether new passwords wait for the next save. */
export function unsaved(): Unsaved {
  const { position, steps } = opened().getJournal();
  return { steps: savedAt >= 0 && savedAt <= position ? steps.slice(savedAt, position) : null, passwords: pending !== null };
}

/**
 * After a change begun at journal position `before`, -1 when there was
 * nothing to redo: a change after an undo drops the steps the undo took back,
 * and a save among them can no longer be gone back to.
 */
function dropSaves(before: number): void {
  if (before < 0) return;
  const { position, steps } = opened().getJournal();
  if (position === before && steps.length > before) return; // the steps after are still there
  cuts = [0]; // the objects of the steps dropped are still there
  if (savedAt > before) savedAt = -1;
  if (saving && saving.position > before) saving.position = -1;
}

export function history(): History {
  const pdf = opened();
  return { undo: pdf.canUndo(), redo: pdf.canRedo(), dirty: pdf.getJournal().position !== savedAt || pending !== null };
}

// ---------- annotations and form fields ----------

/** Annotation kinds the viewer edits; the others, as stamps and attached files, it only shows. */
const EDITABLE = new Set(['Text', 'FreeText', 'Highlight', 'Underline', 'StrikeOut', 'Squiggly', 'Square', 'Circle', 'Line', 'Ink', 'Polygon', 'PolyLine']);
const { IS_HIDDEN, IS_NO_VIEW, IS_READ_ONLY, IS_LOCKED, IS_LOCKED_CONTENTS } = mupdf.PDFAnnotation;
const UNSEEN = IS_HIDDEN | IS_NO_VIEW;
/** An annotation with one of these flags is not changed (DESIGN 「이미 있는 주석 고치기」). */
const LOCKED = IS_READ_ONLY | IS_LOCKED | IS_LOCKED_CONTENTS;
/** Fields the viewer fills in; push buttons and signature fields it leaves alone. */
const FIELDS: ReadonlySet<string> = new Set<Field['kind']>(['text', 'checkbox', 'radiobutton', 'combobox', 'listbox']);
const isField = (kind: string): kind is Field['kind'] => FIELDS.has(kind);
/** Line width of a new shape, in points. */
const SHAPE_WIDTH = 2;
/** The key that marks a drawing of 연필, a pen of earlier versions that only this viewer reads, and the one of the catalog that keeps the document's grain of 연필. */
const PENCIL = 'HPVPencil';
const GRAIN = 'HPVPencilGrain';
/**
 * The key of a picture put in by the viewer (그림 넣기), a stamp, which only
 * this viewer reads: its image and the matrix that puts the image's unit
 * square on the page in PDF user space.
 */
const PICTURE = 'HPVImage';
/** A picture's stamp name: mupdf draws a stamp of one of its standard names anew upright when it changes, and keeps the appearance of any other. */
const PICTURE_NAME = 'Image';

/** The annotations and fillable form fields of page `index`. */
export function overlay(index: number): Overlay {
  return withPage(index, (page) => ({
    annots: page.getAnnotations().flatMap((annot) => annotOf(index, page, annot, true)),
    fields: page.getWidgets().flatMap((widget) => fieldOf(index, widget)),
  }));
}

/** The annotations of every page for the list of annotations, each with its note or the text it marks. */
export function list(): Listed[][] {
  return boxes.map((_, index) =>
    withPage(index, (page) =>
      page.getAnnotations().flatMap((annot) =>
        annotOf(index, page, annot).map((item) => ({ ...item, text: item.contents || (annot.hasQuadPoints() ? marked(index, annot.getQuadPoints()) : '') })),
      ),
    ),
  );
}

/** The text under a mark, its lines joined with spaces: each quad read from the middle of its left edge to the middle of its right. */
function marked(index: number, quads: mupdf.Quad[]): string {
  const page = text(index);
  return quads
    .map((q) => page.copy([(q[0] + q[4]) / 2, (q[1] + q[5]) / 2], [(q[2] + q[6]) / 2, (q[3] + q[7]) / 2]).trim())
    .filter(Boolean)
    .join(' ');
}

/** The object number of each page, which stays with the page when pages move, for the bookmarks. */
export function pageRefs(): number[] {
  return pageRefsOf(opened());
}

/** How far each page is turned as it shows, in quarters clockwise. */
export function pageTurns(): number[] {
  const pdf = opened();
  return Array.from({ length: pdf.countPages() }, (_, index) => {
    const page = pdf.findPage(index);
    try {
      return (((Math.round(page.getInheritable('Rotate').asNumber() / 90) % 4) + 4) % 4);
    } finally {
      page.destroy();
    }
  });
}

function pageRefsOf(pdf: mupdf.PDFDocument): number[] {
  return Array.from({ length: pdf.countPages() }, (_, index) => {
    const page = pdf.findPage(index);
    try {
      return page.asIndirect();
    } finally {
      page.destroy();
    }
  });
}

/** What the viewer knows of `annot`, with the lines of a drawing it edits when `lines`, which only the boxes over a page need. */
function annotOf(index: number, page: mupdf.PDFPage, annot: mupdf.PDFAnnotation, lines = false): Annot[] {
  const kind = annot.getType();
  // a note's popup is the viewer's own, and links have their layer
  if (kind === 'Popup' || kind === 'Link' || annot.getFlags() & UNSEEN) return [];
  const ref = refOf(annot);
  const rect = relative(index, annot.getBounds());
  // a text box keeps its color with its font
  const text = kind === 'FreeText' ? annot.getDefaultAppearance() : null;
  const onText = annot.hasQuadPoints();
  const picture = pictureOf(page, annot);
  const item: Annot = {
    ref,
    kind,
    rect,
    areas: onText ? annot.getQuadPoints().map((quad) => relative(index, bounds([quad]))) : [rect],
    color: rgb(text?.color ?? annot.getColor()),
    contents: annot.getContents(),
    size: text?.size ?? 0,
    modified: annot.getModificationDate().getTime(),
    // an annotation written straight into the page's list has no number to name it by
    editable: ref > 0 && editable(annot),
    // a picture, a stamp, has the icon of its name but grows from its corners
    drag: onText ? 'none' : annot.hasIcon() && !picture ? 'move' : 'stretch',
    width: annot.hasBorder() ? annot.getBorderWidth() : 0,
    strokes: annot.hasInkList() ? lineCount(annot) : 0,
  };
  if (picture) {
    const { image, at } = picture;
    item.picture = { source: image.asIndirect(), width: at.width, height: at.height, angle: at.angle };
  }
  const font = kind === 'FreeText' ? fontOf(annot) : null;
  if (font) item.font = font;
  if (lines && item.editable && annot.hasInkList()) {
    const [ox, oy] = boxes[index];
    item.lines = annot.getInkList().map((stroke) => stroke.map(([x, y]): Point => [x - ox, y - oy]));
  }
  return [item];
}

/** How many lines a drawing has, read without its points, which getInkList would read one by one. */
function lineCount(annot: mupdf.PDFAnnotation): number {
  const obj = annot.getObject();
  try {
    return obj.get('InkList').length;
  } finally {
    obj.destroy();
  }
}

/** Whether the viewer changes `annot`: a kind it edits, or a picture it put in, that its maker did not lock. */
function editable(annot: mupdf.PDFAnnotation): boolean {
  return (EDITABLE.has(annot.getType()) || isPicture(annot)) && !(annot.getFlags() & LOCKED);
}

function isPicture(annot: mupdf.PDFAnnotation): boolean {
  if (annot.getType() !== 'Stamp') return false;
  const obj = annot.getObject();
  try {
    return obj.get(PICTURE).isDictionary();
  } finally {
    obj.destroy();
  }
}

/** Where a picture is on its page, in page space: its size before it turns, how far it turns clockwise in degrees, and its middle. */
type Placed = { width: number; height: number; angle: number; center: mupdf.Point };

/** A picture's image and where it is; null for an annotation that is not a picture. */
function pictureOf(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation): { image: mupdf.PDFObject; at: Placed } | null {
  if (annot.getType() !== 'Stamp') return null;
  const obj = annot.getObject();
  try {
    const image = obj.get(PICTURE, 'Image');
    const kept = obj.get(PICTURE, 'Matrix');
    if (!image.isStream() || kept.length !== 6) return null;
    // the unit square in page space: its sides are the picture's, the first turned as the picture
    const m = mupdf.Matrix.concat(Array.from({ length: 6 }, (_, i) => kept.get(i).asNumber()) as mupdf.Matrix, page.getTransform());
    return {
      image,
      at: {
        width: Math.hypot(m[0], m[1]),
        height: Math.hypot(m[2], m[3]),
        angle: (Math.atan2(m[1], m[0]) * 180) / Math.PI,
        center: [m[4] + (m[0] + m[2]) / 2, m[5] + (m[1] + m[3]) / 2],
      },
    };
  } finally {
    obj.destroy();
  }
}

/** The matrix that puts an image's unit square, its first row on top, where `at` places a picture in page space. */
function onPage({ width, height, angle, center }: Placed): mupdf.Matrix {
  const upright: mupdf.Matrix = [width, 0, 0, -height, -width / 2, height / 2];
  return mupdf.Matrix.concat(mupdf.Matrix.concat(upright, mupdf.Matrix.rotate(angle)), mupdf.Matrix.translate(...center));
}

/**
 * Draws `image`, placed as `at`, as the appearance of the picture `annot`,
 * and fits its rectangle around it. The appearance shows a form that shows
 * the image: mupdf takes an appearance that shows an image alone for one of
 * its own image stamps, and draws that anew upright when it changes.
 */
function paint(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation, image: mupdf.PDFObject, at: Placed): void {
  const pdf = opened();
  // rounded, as a content stream has no numbers like 1e-17
  const m = mupdf.Matrix.concat(onPage(at), mupdf.Matrix.invert(page.getTransform())).map((v) => Math.round(v * 1e4) / 1e4 || 0) as mupdf.Matrix;
  const box = mupdf.Rect.transform([0, 0, 1, 1], m);
  const form = (content: string, name: string, shown: mupdf.PDFObject) =>
    pdf.addStream(content, { Type: 'XObject', Subtype: 'Form', BBox: box, Resources: { XObject: { [name]: shown } } });
  const obj = annot.getObject();
  try {
    // in user space, as the appearance's box is
    obj.put('Rect', box);
    obj.put('AP', { N: form('/P Do', 'P', form(`q ${m.join(' ')} cm /I Do Q`, 'I', image)) });
    obj.put(PICTURE, { Image: image, Matrix: m });
  } finally {
    obj.destroy();
  }
}

/** The image object of a new picture: the one numbered `source`, which a picture cut before showed, or one made of the bytes of a JPEG or PNG file. */
function imageFor({ source, data }: { source?: number; data?: ArrayBuffer }): mupdf.PDFObject {
  const pdf = opened();
  let image: mupdf.PDFObject;
  if (source) {
    image = pdf.newIndirect(source);
  } else {
    const key = hashOf(new Uint8Array(data!));
    image = pdf.newIndirect(images.get(key) ?? 0);
    // the one put in before, unless an undo has taken it out
    if (isImage(image)) return image;
    const decoded = new mupdf.Image(data!);
    try {
      image = imageAnew(decoded);
      images.set(key, image.asIndirect());
    } finally {
      decoded.destroy();
    }
  }
  // an undo may have taken away the image of a picture cut before
  if (!isImage(image)) throw new Error('no image to put in');
  return image;
}

/** A number for `bytes` that no two files are likely to share (FNV-1a, two of them), with their length. */
function hashOf(bytes: Uint8Array): string {
  let [a, b] = [0x811c9dc5, 0x9e3779b9];
  for (const byte of bytes) {
    a = Math.imul(a ^ byte, 0x01000193);
    b = Math.imul(b ^ byte, 0x85ebca6b) ^ (b >>> 13);
  }
  return [bytes.length, a, b].join();
}

const isImage = (obj: mupdf.PDFObject) => obj.isStream() && obj.get('Subtype').asName() === 'Image';

/**
 * `image` as a new object of the open document: made in an empty document and
 * copied over, as mupdf gives back the images and the color spaces it put in
 * before, even those an undo has taken out since.
 */
function imageAnew(image: mupdf.Image): mupdf.PDFObject {
  const scratch = new mupdf.PDFDocument();
  try {
    return opened().graftObject(scratch.addImage(image));
  } finally {
    scratch.destroy();
  }
}

/** The PDF object number of an annotation or a widget; 0 for one written straight into the page's list. */
function refOf(annot: mupdf.PDFAnnotation): number {
  const obj = annot.getObject();
  try {
    return obj.asIndirect();
  } finally {
    obj.destroy(); // a hold of its own on the object, which garbage collection alone lets go of late
  }
}

function fieldOf(index: number, widget: mupdf.PDFWidget): Field[] {
  const kind = widget.getFieldType();
  const obj = widget.getObject();
  try {
    const ref = obj.asIndirect();
    const options = widget.isChoice() ? widget.getOptions() : [];
    const value = widget.getValue();
    if (!isField(kind) || !ref || widget.isReadOnly() || widget.getFlags() & UNSEEN) return [];
    const state = obj.get('AS');
    return [
      {
        ref,
        kind,
        rect: relative(index, widget.getBounds()),
        label: widget.getLabel(),
        // the file keeps what an option stands for, which may not be what it reads
        value: (widget.isChoice() && options[widget.getOptions(true).indexOf(value)]) || value,
        on: state.isName() && state.asName() !== 'Off',
        options,
        multiline: widget.isMultiline(),
        password: widget.isPassword(),
        maxLength: kind === 'text' ? widget.getMaxLen() : 0,
        size: kind === 'text' ? widget.getDefaultAppearance().size : 0,
      },
    ];
  } finally {
    obj.destroy();
  }
}

/** A PDF color as red, green and blue; null for none. */
function rgb(color: mupdf.AnnotColor): Color | null {
  if (color.length === 1) return [color[0], color[0], color[0]];
  if (color.length === 3) return color;
  if (color.length === 4) {
    const [c, m, y, k] = color;
    return [(1 - c) * (1 - k), (1 - m) * (1 - k), (1 - y) * (1 - k)];
  }
  return null;
}

/** Whether the last step made is that of mark `ref` on page `index`. A mark goes in as the last annotation of its page. */
function isLastMark(index: number, ref: number): boolean {
  const { position, steps } = opened().getJournal();
  if (position !== steps.length || steps[position - 1] !== `mark ${index}`) return false;
  const annots = opened().findPage(index).get('Annots');
  return annots.get(annots.length - 1).asIndirect() === ref;
}

/**
 * Makes `change` as one step of the undo history. A change the document's
 * permissions do not allow, or one to an annotation the viewer does not edit,
 * is refused and leaves the document as it was.
 */
export function change(change: Change): Edited {
  if (!allows(access().denied, change.op === 'field' || change.op === 'toggle' ? 'form' : 'annotate')) throw new Error(`${change.op} is not allowed`);
  notice = undefined;
  const filling = change.op === 'field' || change.op === 'toggle';
  const pages = filling ? pagesOfField(change.page, change.ref) : [change.page];
  // a mark taken back for the one in its place is nothing taken out, though its step is dropped
  const kept = change.op === 'mark' && change.instead && isLastMark(change.page, change.instead) ? cuts : null;
  if (kept) opened().undo();
  // the step is named with its pages, which an undo or a redo draws again: "mark 3";
  // a change that changes nothing leaves no step, and one after an undo drops the steps it undid
  const ref = journaled(`${change.op} ${pages.join(' ')}`, () => {
    if (filling) return fillIn(change, pages);
    return withPage(change.page, (page) => {
      const result = apply(page, change);
      addKoreanWidths(page);
      return result;
    });
  });
  if (kept) cuts = kept;
  const result = edited(pages, ref);
  if (notice) result.notice = notice;
  return result;
}

/** Takes the last change back, or with `redo` makes the last change taken back again. */
export function undo(redo: boolean): Edited {
  const pdf = opened();
  const { position, steps } = pdf.getJournal();
  const step = steps[redo ? position : position - 1];
  if (redo) pdf.redo();
  else pdf.undo();
  if (step?.startsWith(`${PAGES} `)) return repaged();
  return edited(step ? step.split(' ').slice(1).map(Number) : []);
}

function edited(pages: number[], ref?: number): Edited {
  pages.forEach(forget);
  const result: Edited = { pages, history: history() };
  if (ref) result.ref = ref;
  return result;
}

/** The full name of the field a form field's box `obj` stands for: the names of what it is in, joined. */
function fieldName(obj: mupdf.PDFObject): string {
  const names: string[] = [];
  // a damaged file may loop
  for (let at = obj, deep = 0; at.isDictionary() && deep < 32; at = at.get('Parent'), deep++) {
    const name = at.get('T');
    if (name.isString()) names.unshift(name.asString());
  }
  return names.join('.');
}

/** The field a form field's box on a page stands for (fieldName). */
function nameOf(widget: mupdf.PDFWidget): string {
  const obj = widget.getObject();
  try {
    return fieldName(obj);
  } finally {
    obj.destroy();
  }
}

/** Page `index`, whose field `ref` is filled in, and the other pages with a box of the same field, which shows one value everywhere. */
function pagesOfField(index: number, ref: number): number[] {
  const pdf = opened();
  const name = fieldName(pdf.newIndirect(ref));
  const others = [...boxes.keys()].filter((i) => {
    if (i === index || !name) return false;
    let found = false;
    pdf.findPage(i).get('Annots').forEach((annot) => {
      found ||= annot.isDictionary() && annot.get('Subtype').asName() === 'Widget' && fieldName(annot) === name;
    });
    return found;
  });
  return [index, ...others];
}

/** Fills in or toggles a field, and draws its boxes on all its `pages` again. */
function fillIn(change: Extract<Change, { op: 'field' | 'toggle' }>, pages: number[]): undefined {
  let name = '';
  const fill = (widget: mupdf.PDFWidget, value: string) => {
    if (widget.getValue() && widget.getValue() !== value) cutting = true;
    if (widget.isChoice()) widget.setChoiceValue(value);
    else widget.setTextValue(value);
    // the value in rich text, which mupdf and others would draw in place of it; a damaged file may loop
    for (let at = widget.getObject(), deep = 0; at.isDictionary() && deep < 32; at = at.get('Parent'), deep++) {
      const rich = at.get('RV');
      if (rich.isNull()) continue;
      const words = rich.isStream() ? rich.readStream().asString() : rich.asString();
      if (words.replace(/<[^>]*>/g, '').trim()) cutting = true;
      at.delete('RV');
    }
  };
  for (const index of pages) {
    withPage(index, (page) => {
      const widgets = page.getWidgets();
      if (index === change.page) {
        const widget = byRef(widgets, change.ref);
        if (widget.isReadOnly()) throw new Error(`field ${change.ref} is read-only`);
        name = nameOf(widget);
        if (change.op === 'toggle') {
          // a radio button's field has the answer of the button that was on
          const field = widget.getObject();
          if (['V', 'AS'].some((key) => !['', 'Off'].includes(field.getInheritable(key).asName()))) cutting = true;
          widget.toggle();
        }
        else fill(widget, change.value);
      }
      if (change.op === 'field' && name) {
        // boxes of one name each with a value of its own, or a rich text
        for (const widget of widgets) if (nameOf(widget) === name && (widget.getValue() !== change.value || !widget.getObject().get('RV').isNull())) fill(widget, change.value);
      }
      page.update(); // the other radio buttons of the field turn off
      if (change.op === 'field') for (const widget of widgets) if (refOf(widget) === change.ref || nameOf(widget) === name) mendFonts(widget);
      addKoreanWidths(page);
    });
  }
  if (change.op === 'toggle') return;
  // what an option stands for goes into the file only once mupdf drew what it reads, as it draws the value
  for (const index of pages) {
    withPage(index, (page) => {
      for (const widget of page.getWidgets()) {
        if (!widget.isChoice() || (refOf(widget) !== change.ref && nameOf(widget) !== name)) continue;
        const stands = widget.getOptions(true)[widget.getOptions().indexOf(change.value)];
        if (stands === undefined || stands === widget.getValue()) continue;
        holderOf(widget).put('V', opened().newString(stands));
      }
    });
  }
}

/**
 * Gives `widget`, just drawn, the fonts it lacks: mupdf names those it put in
 * for a field before again, by their numbers, also once an undo has taken
 * them out. They come from the same text drawn in a document of its own.
 */
function mendFonts(widget: mupdf.PDFWidget): void {
  const fonts = widget.getObject().get('AP', 'N', 'Resources', 'Font');
  const lost: (string | number)[] = [];
  fonts.forEach((font, name) => {
    if (!font.isDictionary()) lost.push(name);
  });
  if (!lost.length) return;
  const scratch = newScratch();
  try {
    scratch.insertPage(-1, scratch.addPage(SCRATCH_PAGE, 0, {}, ''));
    const page = scratch.loadPage(0);
    const box = page.createAnnotation('FreeText');
    const { font, size, color } = widget.getDefaultAppearance();
    box.setDefaultAppearance(font, size || 12, color);
    const language = widget.getLanguage();
    if (language) box.setLanguage(language);
    box.setContents(widget.getFieldType() === 'listbox' ? widget.getOptions().join('\n') : widget.getValue());
    box.update();
    for (const name of lost) {
      const font = box.getObject().get('AP', 'N', 'Resources', 'Font', name);
      if (font.isDictionary()) fonts.put(name, opened().graftObject(font));
    }
    box.destroy();
    page.destroy();
  } finally {
    scratch.destroy();
  }
}

/** Makes one change on `page`, and gives the number of the annotation it made or added lines to. */
function apply(page: mupdf.PDFPage, change: Exclude<Change, { op: 'field' | 'toggle' }>): number | undefined {
  const index = change.page;
  switch (change.op) {
    case 'mark': {
      const annot = page.createAnnotation(change.kind);
      annot.setColor(change.color);
      annot.setQuadPoints(change.rects.map((rect) => quad(absoluteRect(index, rect))));
      return made(annot);
    }
    case 'note': {
      const [x, y] = absolute(index, change.at);
      const annot = page.createAnnotation('Text');
      annot.setRect([x, y, x + NOTE_SIZE, y + NOTE_SIZE]);
      // where other PDF programs open the note
      annot.setPopup([x + NOTE_SIZE, y, x + NOTE_SIZE + 200, y + 100]);
      annot.setColor(change.color);
      annot.setContents(change.contents);
      // an icon stays upright on a turned page, and mupdf turns it about a corner of its box, off the place asked for
      annot.update();
      const [dx, dy] = [x - annot.getBounds()[0], y - annot.getBounds()[1]];
      annot.setRect([x + dx, y + dy, x + dx + NOTE_SIZE, y + dy + NOTE_SIZE]);
      return made(annot);
    }
    case 'text': {
      const annot = page.createAnnotation('FreeText');
      annot.setContents(change.contents);
      restyle(annot, { font: 'Helv', size: change.size, color: change.color }, usable(change.font ?? null));
      const rect = absoluteRect(index, change.rect);
      const edge = boxes[index][2];
      const fitted = fitText(page, annot, rect, false, index);
      // a line too long for the page breaks at its edge
      annot.setRect(fitted[2] > edge ? fitText(page, annot, [rect[0], rect[1], Math.max(edge, rect[0]), rect[3]], true, index) : fitted);
      return made(annot);
    }
    case 'shape': {
      const annot = page.createAnnotation(change.kind);
      if (change.kind === 'Line') {
        annot.setLine(absolute(index, change.from), absolute(index, change.to));
        annot.setLineEndingStyles('None', 'OpenArrow');
      } else {
        annot.setRect(absoluteRect(index, around(change.from, change.to)));
      }
      annot.setColor(change.color);
      annot.setBorderWidth(SHAPE_WIDTH);
      return made(annot);
    }
    case 'ink': {
      const strokes = change.strokes.map((stroke) => stroke.map((p) => absolute(index, p)));
      if (change.ref) {
        const annot = byRef(page.getAnnotations(), change.ref);
        if (!annot.hasInkList() || !editable(annot)) throw new Error(`annotation ${change.ref} is not a drawing the viewer edits`);
        // added after the lines it has, which are not read and written again
        for (const stroke of strokes) {
          annot.addInkListStroke();
          for (const p of stroke) annot.addInkListStrokeVertex(p);
        }
        addStrokes(opened(), annot, strokes);
        redraw(page, annot);
        return change.ref;
      }
      const annot = page.createAnnotation('Ink');
      annot.setInkList(strokes);
      annot.setColor(change.color);
      annot.setBorderWidth(change.width);
      annot.setOpacity(change.opacity);
      return made(annot);
    }
    case 'erase': {
      const path = change.path.map((p) => absolute(index, p));
      /** Has `annot` keep what the eraser left of it, or go when that is nothing. */
      const left = (annot: mupdf.PDFAnnotation, count: number, keep: () => void) => {
        if (!count) return remove(page, annot);
        cutting = true;
        keep();
        redraw(page, annot);
      };
      // a copy, as deleting an annotation takes it out of the page's list
      for (const annot of [...page.getAnnotations()]) {
        if (!editable(annot) || annot.getFlags() & UNSEEN) continue;
        if (annot.getType() === 'Highlight' && !change.drawn) {
          const quads = eraseMark(index, annot.getQuadPoints(), path, change.radius, change.part);
          if (quads) left(annot, quads.length, () => annot.setQuadPoints(quads));
        } else if (annot.hasInkList()) {
          // a line is touched where the eraser meets its edge, not its middle
          const lines = linesOf(annot);
          const strokes = erase(lines, path, change.radius, change.part, halfOf(annot));
          if (strokes) left(annot, strokes.length, () => setLines(opened(), annot, strokes, lines));
        }
      }
      return;
    }
    case 'image': {
      const image = imageFor(change);
      const annot = page.createAnnotation('Stamp');
      annot.setIcon(PICTURE_NAME);
      annot.setColor([]); // a new stamp is red
      const [x0, y0, x1, y1] = absoluteRect(index, change.rect);
      paint(page, annot, image, { width: x1 - x0, height: y1 - y0, angle: change.angle, center: [(x0 + x1) / 2, (y0 + y1) / 2] });
      return made(annot);
    }
    case 'turn': {
      const annot = byRef(page.getAnnotations(), change.ref);
      const picture = editable(annot) && pictureOf(page, annot);
      if (picture) paint(page, annot, picture.image, { ...picture.at, angle: change.angle });
      else if (editable(annot) && annot.hasInkList()) turnLines(annot, change.angle);
      else throw new Error(`annotation ${change.ref} is not a picture or a drawing the viewer turns`);
      redraw(page, annot);
      return;
    }
    case 'move':
    case 'color':
    case 'width':
    case 'contents':
    case 'delete': {
      const annot = byRef(page.getAnnotations(), change.ref);
      if (!editable(annot)) throw new Error(`annotation ${change.ref} is not edited`);
      if (change.op === 'delete') {
        remove(page, annot);
        return;
      }
      const to = change.op === 'move' ? absoluteRect(index, change.rect) : null;
      if (annot.getType() === 'FreeText') {
        if (to && sameSize(annot.getRect(), to)) {
          // moved only, it keeps what it looks like, whether or not this computer has its font
          annot.setRect(to);
          annot.setModificationDate(new Date());
          return;
        }
        // its color is the color of its text; drawn again in a font this computer lacks, it goes to the default font
        const look = annot.getDefaultAppearance();
        const edit = change.op === 'contents' ? change : null;
        restyle(
          annot,
          { ...look, size: edit?.size || look.size, color: change.op === 'color' ? change.color : look.color },
          usable(edit?.font === undefined ? fontOf(annot) : edit.font),
        );
      } else if (change.op === 'color') {
        annot.setColor(change.color);
        tintPictures(annot, change.color);
      }
      if (to) {
        const picture = pictureOf(page, annot);
        if (picture) refit(page, annot, picture, to);
        else fit(page, annot, to, index);
      } else if (change.op === 'width') {
        annot.setBorderWidth(change.width);
        forgetPictures(annot, true);
      } else if (change.op === 'contents') {
        const turned = turnsOf(page, annot) !== 0;
        // the editor stands upright, so it says nothing of how tall a turned box is
        if (turned && change.contents === annot.getContents() && change.size === undefined && change.font === undefined) return;
        if (annot.getContents() && change.contents !== annot.getContents()) cutting = true;
        annot.setContents(change.contents);
        if (change.rect) annot.setRect(fitText(page, annot, turned ? annot.getRect() : absoluteRect(index, change.rect), true, index));
      }
      redraw(page, annot);
    }
  }
}

/**
 * The quads of a highlight after an eraser went along `path` (PC판): none once
 * it touched the highlight, or with `part` those of the characters it did not
 * touch. Null when it touched nothing.
 */
function eraseMark(index: number, quads: mupdf.Quad[], path: Point[], radius: number, part: boolean): mupdf.Quad[] | null {
  const touches = (q: mupdf.Quad) => rubs(corners(q), path, radius);
  if (!quads.some(touches)) return null;
  if (!part) return [];
  const glyphs = lines(text(index)).flat();
  const left = quads.map((q) => {
    if (!touches(q)) return [q];
    const [slice, cells] = cellsOf(q, glyphs);
    if (!cells.some(({ from, to }) => touches(slice(from, to)))) return [q];
    const kept: mupdf.Quad[] = [];
    let run: Cell[] = [];
    for (const cell of [...cells, null]) {
      if (cell && !touches(slice(cell.from, cell.to))) {
        run.push(cell);
        continue;
      }
      // spaces alone show nothing marked
      if (run.some(({ blank }) => !blank)) kept.push(slice(run[0].from, Math.max(...run.map(({ to }) => to))));
      run = [];
    }
    return kept;
  });
  return left.every((rest, i) => rest[0] === quads[i]) ? null : left.flat();
}

/** A character of a marked line, from where to where along it, 0 to 1. */
type Cell = { from: number; to: number; blank: boolean };
/** How long a piece the eraser takes of a mark over no text is, in points. */
const PIECE = 2;

/** What of quad `q` lies between two places along its line, and the characters on it in order; even pieces when it has none, as on a scanned page. */
function cellsOf(q: mupdf.Quad, glyphs: Glyph[]): [slice: (from: number, to: number) => mupdf.Quad, Cell[]] {
  const [ul, ur, ll, lr] = pointsOf(q);
  const on = glyphs.filter(({ quad }) => within(middle(quad), corners(q)));
  const spread = (axis: 0 | 1) => {
    const at = on.map(({ quad }) => middle(quad)[axis]);
    return Math.max(...at) - Math.min(...at);
  };
  const [x0, y0, x1, y1] = bounds([q]);
  // text written down the page has its characters one under another; a mark on one character or none goes along its longer side
  const upright = on.length > 1 ? spread(1) > spread(0) : y1 - y0 > x1 - x0;
  // the line runs from the first of each pair to the second
  const flat = Math.abs(ur[0] - ul[0]) >= Math.abs(ll[0] - ul[0]);
  const across = upright !== flat;
  const [a0, a1, b0, b1] = across ? [ul, ur, ll, lr] : [ul, ll, ur, lr];
  const slice = (from: number, to: number): mupdf.Quad => {
    const [a, aEnd, b, bEnd] = [mix(a0, a1, from), mix(a0, a1, to), mix(b0, b1, from), mix(b0, b1, to)];
    return (across ? [a, aEnd, b, bEnd] : [a, b, aEnd, bEnd]).flat() as mupdf.Quad;
  };
  const [dx, dy] = [a1[0] - a0[0], a1[1] - a0[1]];
  const length = Math.hypot(dx, dy) || 1;
  if (!on.length) {
    const count = Math.ceil(length / PIECE);
    return [slice, Array.from({ length: count }, (_, i) => ({ from: i / count, to: (i + 1) / count, blank: false }))];
  }
  const along = ([x, y]: Point) => Math.max(0, Math.min(1, ((x - a0[0]) * dx + (y - a0[1]) * dy) / length ** 2));
  const cells = on.map(({ c, quad }) => {
    const at = pointsOf(quad).map(along);
    return { from: Math.min(...at), to: Math.max(...at), blank: !c.trim() };
  });
  return [slice, cells.sort((a, b) => a.from - b.from)];
}

/** The corners of `q`: upper left, upper right, lower left, lower right. */
const pointsOf = (q: mupdf.Quad): Point[] => [[q[0], q[1]], [q[2], q[3]], [q[4], q[5]], [q[6], q[7]]];
/** The corners of `q` in order around it. */
const corners = (q: mupdf.Quad): Point[] => {
  const [ul, ur, ll, lr] = pointsOf(q);
  return [ul, ur, lr, ll];
};
const mix = ([ax, ay]: Point, [bx, by]: Point, t: number): Point => [ax + (bx - ax) * t, ay + (by - ay) * t];
const middle = (q: mupdf.Quad): Point => [(q[0] + q[2] + q[4] + q[6]) / 4, (q[1] + q[3] + q[5] + q[7]) / 4];

/** Dates and draws again an annotation that changed. */
function redraw(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation): void {
  annot.setModificationDate(new Date());
  forgetPictures(annot, false);
  draw(annot);
  if (annot.hasInkList()) paintPen(opened(), page, annot, rgb(annot.getColor()) ?? [0, 0, 0]);
}

/**
 * Has mupdf draw `annot`, then gives what it drew a resource dictionary and,
 * a drawing of 연필, its grain. mupdf leaves the dictionary out of an
 * appearance that needs no resources, and PDFKit (맥 미리보기, Quick Look)
 * draws the colors of such an appearance in gray: it takes only the last
 * number of RG and rg.
 */
function draw(annot: mupdf.PDFAnnotation): void {
  if (annot.getType() === 'FreeText') drawText(annot);
  else annot.update();
  const obj = annot.getObject();
  try {
    const ap = obj.get('AP', 'N');
    if (!ap.isStream()) return;
    if (!ap.get('Resources').isDictionary()) ap.put('Resources', {});
    if (obj.get(PENCIL).asBoolean()) shade(ap);
  } finally {
    obj.destroy();
  }
}

/**
 * Gives a drawing of 연필 its grain once mupdf drew its appearance `ap`: its
 * lines are stroked with the grain in their color, in place of the color
 * alone. Every change of the drawing has mupdf draw it again, plain, and the
 * grain goes on again, so one saved before 연필 was taken out of the tools
 * keeps its look.
 */
function shade(ap: mupdf.PDFObject): void {
  const content = ap.readStream().asString();
  // mupdf strokes the lines in the color it sets with RG (pdf-appearance.c)
  const grained = content.replace(/^(\S+ \S+ \S+) RG$/m, '/GrainCS CS $1 /Grain SCN');
  if (grained === content) return;
  const pdf = opened();
  const resources = ap.get('Resources');
  resources.put('ColorSpace', { GrainCS: ['Pattern', 'DeviceRGB'] });
  resources.put('Pattern', { Grain: grainOf(pdf) });
  ap.writeStream(grained);
}

/**
 * The grain of 연필 of `pdf`: a tiling pattern of specks without a color of
 * its own, made once and kept in the catalog, so that an undo that takes it
 * away takes away the drawings that use it too.
 */
function grainOf(pdf: mupdf.PDFDocument): mupdf.PDFObject {
  const root = pdf.getTrailer().get('Root');
  const kept = root.get(GRAIN);
  if (kept.isStream()) return kept;
  // a mask paints where its bit is 0
  const bits = new Uint8Array((GRAIN_BITS * GRAIN_BITS) / 8);
  grainSpecks().forEach((lead, i) => {
    if (!lead) bits[i >> 3] |= 0x80 >> (i & 7);
  });
  const specks = pdf.addStream(bits, { Type: 'XObject', Subtype: 'Image', Width: GRAIN_BITS, Height: GRAIN_BITS, ImageMask: true, BitsPerComponent: 1 });
  const grain = pdf.addStream(`q ${GRAIN_SIZE} 0 0 ${GRAIN_SIZE} 0 0 cm /S Do Q`, {
    Type: 'Pattern',
    PatternType: 1,
    PaintType: 2, // the color comes with the lines
    TilingType: 1,
    BBox: [0, 0, GRAIN_SIZE, GRAIN_SIZE],
    XStep: GRAIN_SIZE,
    YStep: GRAIN_SIZE,
    Resources: { XObject: { S: specks } },
  });
  root.put(GRAIN, grain);
  return grain;
}

/** Deletes `annot` from `page` and lets go of it, as the page no longer lists it for withPage to let go of. */
function remove(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation): void {
  cutting = true;
  page.deleteAnnotation(annot);
  annot.destroy();
}

/** Dates and draws a new annotation, and gives its number. mupdf leaves the dates out. */
function made(annot: mupdf.PDFAnnotation): number {
  try {
    const now = new Date();
    annot.setCreationDate(now);
    annot.setModificationDate(now);
    draw(annot);
    return refOf(annot);
  } finally {
    annot.destroy();
  }
}

function byRef<T extends mupdf.PDFAnnotation>(annots: T[], ref: number): T {
  const found = annots.find((annot) => refOf(annot) === ref);
  if (!found) throw new Error(`no annotation ${ref} on the page`);
  return found;
}

/** Moves and stretches an annotation's shape from where it is to `to`; a text box then grows down to the lines of its text, as an edited one does. */
function fit(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation, [x0, y0, x1, y1]: mupdf.Rect, index: number): void {
  const [a0, b0, a1, b1] = annot.getBounds();
  const sx = a1 > a0 ? (x1 - x0) / (a1 - a0) : 1;
  const sy = b1 > b0 ? (y1 - y0) / (b1 - b0) : 1;
  const map = ([x, y]: mupdf.Point): mupdf.Point => [x0 + (x - a0) * sx, y0 + (y - b0) * sy];
  if (annot.hasInkList()) {
    setLines(opened(), annot, moved(linesOf(annot), map));
  } else if (annot.hasLine()) {
    const [a, b] = annot.getLine();
    annot.setLine(map(a), map(b));
  } else if (annot.hasVertices()) {
    annot.setVertices(annot.getVertices().map(map));
  } else if (annot.hasRect()) {
    const [r0, r1, r2, r3] = annot.getRect();
    annot.setRect([...map([r0, r1]), ...map([r2, r3])]);
  }
  if (annot.getType() === 'FreeText') annot.setRect(fitText(page, annot, annot.getRect(), true, index));
}

/**
 * Moves a picture to the box `to` around it as it turns, which grows as the
 * picture does: it keeps its angle and the ratio of its sides.
 */
function refit(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation, { image, at }: { image: mupdf.PDFObject; at: Placed }, [x0, y0, x1, y1]: mupdf.Rect): void {
  const [a0, b0, a1, b1] = annot.getBounds();
  const scale = Math.sqrt(((x1 - x0) / (a1 - a0)) * ((y1 - y0) / (b1 - b0)));
  paint(page, annot, image, { width: at.width * scale, height: at.height * scale, angle: at.angle, center: [(x0 + x1) / 2, (y0 + y1) / 2] });
}

/** Turns the lines of the drawing `annot` `angle` degrees clockwise about the middle of its box; page space runs down the page, as the page shows. */
function turnLines(annot: mupdf.PDFAnnotation, angle: number): void {
  const [x0, y0, x1, y1] = annot.getBounds();
  const [cx, cy] = [(x0 + x1) / 2, (y0 + y1) / 2];
  const [cos, sin] = [Math.cos((angle * Math.PI) / 180), Math.sin((angle * Math.PI) / 180)];
  setLines(opened(), annot, moved(linesOf(annot), ([x, y]) => [cx + (x - cx) * cos - (y - cy) * sin, cy + (x - cx) * sin + (y - cy) * cos]));
}

/**
 * Writes how wide the Korean font draws U+0020 to U+007E into the Korean
 * font entries of the appearances on `page`. mupdf names the font (Batang)
 * without any widths, which leaves digits, spaces and signs among Korean text
 * one em wide and far apart; the font itself still stays out of the file.
 */
function addKoreanWidths(page: mupdf.PDFPage): void {
  for (const annot of [...page.getAnnotations(), ...page.getWidgets()]) {
    const obj = annot.getObject();
    try {
      obj.get('AP', 'N', 'Resources', 'Font').forEach((font) => {
        if (font.get('BaseFont').asName() !== 'Batang' || font.get('Encoding').asName() !== 'UniKS-UTF16-H') return;
        const cid = font.get('DescendantFonts', 0);
        // this encoding gives U+0020 to U+007E the characters 1 to 95
        if (cid.get('W').isNull()) cid.put('W', [1, koreanWidths]);
      });
    } finally {
      obj.destroy();
    }
  }
}

// ---------- text boxes and the fonts of this computer (글꼴) ----------

/** What a text box looks like: the font, size and color of its DA. */
type Look = { font: string; size: number; color: mupdf.AnnotColor };

/** The font of this computer the DS of text box `annot` names, with the name it is shown by; null for none. */
function fontOf(annot: mupdf.PDFAnnotation): Font | null {
  const obj = annot.getObject();
  try {
    const name = fontNameOf(obj);
    const label = obj.get(FONT_LABEL);
    return name ? { name, label: label.isString() ? label.asString() : name } : null;
  } finally {
    obj.destroy();
  }
}

/** How a DS names a font of this computer: its PostScript name, after FONT_PREFIX. */
const DS_FONT = new RegExp(`font-family:\\s*${FONT_PREFIX}([^;]+)`);

/** The font of this computer (its PostScript name) the DS of text box `obj` names; null for none. */
function fontNameOf(obj: mupdf.PDFObject): string | null {
  const ds = obj.get('DS');
  return ds.isString() ? (DS_FONT.exec(ds.asString())?.[1].trim() ?? null) : null;
}

/**
 * Gives text box `annot` the look of its DA and, for mupdf to lay it out in
 * `font` of this computer, a DS of the same size and color naming the font;
 * without a font, the DS of one goes, and the box takes the default font.
 */
function restyle(annot: mupdf.PDFAnnotation, look: Look, font: Font | null): void {
  annot.setDefaultAppearance(look.font, look.size, look.color);
  const obj = annot.getObject();
  try {
    if (font) {
      const color = rgb(look.color) ?? [0, 0, 0];
      const hex = color.map((v) => Math.round(v * 255).toString(16).padStart(2, '0')).join('');
      obj.put('DS', opened().newString(`font-family:${FONT_PREFIX}${font.name};font-size:${look.size}pt;color:#${hex}`));
      obj.put(FONT_LABEL, opened().newString(font.label));
    } else if (fontNameOf(obj)) {
      obj.delete('DS');
      obj.delete(FONT_LABEL);
    }
  } finally {
    obj.destroy();
  }
}

/** `font` when this computer has it; else null, for the default font, and the change tells it went. */
function usable(font: Font | null): Font | null {
  if (!font || fonts.has(font.name)) return font;
  notice = { lost: font.label };
  return null;
}

/** Whether two rectangles are the same size, within rounding. */
function sameSize([a0, b0, a1, b1]: mupdf.Rect, [x0, y0, x1, y1]: mupdf.Rect): boolean {
  return Math.abs(a1 - a0 - (x1 - x0)) < 0.01 && Math.abs(b1 - b0 - (y1 - y0)) < 0.01;
}

/**
 * Draws text box `annot` apart, in a scratch document, with the others in its
 * font of this computer: they share the font, cut to the letters of them all,
 * so the file grows by the letters a new text box adds. It tells how many
 * letters of `annot` the font lacks, which another font drew.
 */
function drawText(annot: mupdf.PDFAnnotation): void {
  const obj = annot.getObject();
  const name = fontNameOf(obj);
  const boxes = name ? writtenIn(name) : [obj];
  try {
    drawApart(boxes, name);
    if (!name) return;
    const { font } = fonts.get(name)!;
    const missing = [...annot.getContents()].filter((c) => c.trim() && !font.encodeCharacter(c.codePointAt(0)!)).length;
    if (missing) notice = { missing };
  } finally {
    obj.destroy();
    if (name) for (const box of boxes) box.destroy();
  }
}

/** The text boxes of the document whose DS names font `name` of this computer. */
function writtenIn(name: string): mupdf.PDFObject[] {
  const pdf = opened();
  const found: mupdf.PDFObject[] = [];
  for (let i = 0; i < pdf.countPages(); i++) {
    pdf.findPage(i).get('Annots').forEach((annot) => {
      if (annot.isDictionary() && annot.get('Subtype').asName() === 'FreeText' && fontNameOf(annot) === name) found.push(annot);
    });
  }
  return found;
}

/** Keys of an annotation not taken into a scratch document: the page and the annotations it points to, which would take their pages along, and its old appearance. */
const LEFT_OUT = new Set(['P', 'Popup', 'IRT', 'Parent', 'AP']);

/**
 * A document to draw text boxes of the PDF apart in, in the language of the
 * PDF, by which mupdf picks the fonts of Hanja and CJK signs in a text box
 * without a language of its own (pdf-annot.c, pdf_annot_language).
 */
function newScratch(): mupdf.PDFDocument {
  const scratch = new mupdf.PDFDocument();
  const lang = opened().getTrailer().get('Root', 'Lang');
  if (lang.isString()) scratch.getTrailer().get('Root').put('Lang', scratch.newString(lang.asString()));
  return scratch;
}

/**
 * The page of a scratch document a text box is drawn on: any size does, as
 * mupdf draws a text box by its own Rect and Rotate, not by its page's
 * (pdf-appearance.c), and a text box need not name its page.
 */
const SCRATCH_PAGE: mupdf.Rect = [0, 0, 612, 792];

/**
 * A copy of annotation `obj` on a new last page of `scratch`, with a box of
 * `media`, without an appearance, for mupdf to draw it there; the page is let
 * go of with it, as it holds the scratch document, its fonts too, until then.
 */
function copyInto(scratch: mupdf.PDFDocument, obj: mupdf.PDFObject, media: mupdf.Rect): { page: mupdf.PDFPage; annot: mupdf.PDFAnnotation } {
  const dict = scratch.addPage(media, 0, {}, '');
  const copy = scratch.newDictionary();
  obj.forEach((value, key) => {
    if (!LEFT_OUT.has(String(key))) copy.put(key, scratch.graftObject(value));
  });
  copy.put('P', dict);
  dict.put('Annots', [scratch.addObject(copy)]);
  scratch.insertPage(-1, dict);
  const page = scratch.loadPage(scratch.countPages() - 1);
  const annot = page.getAnnotations()[0];
  // mupdf draws an annotation it loaded without an appearance for the screen alone, outside the
  // document (pdf-annot.c, pdf_load_annots), and into the document one changed through it
  annot.setFlags(annot.getFlags());
  return { page, annot };
}

/** Lets go of the copies `copyInto` made, and of their scratch document. */
function letGo(scratch: mupdf.PDFDocument, copies: { page: mupdf.PDFPage; annot: mupdf.PDFAnnotation }[]): void {
  for (const { page, annot } of copies) {
    annot.destroy();
    page.destroy();
  }
  scratch.destroy();
}

/** Runs `run` with the fonts of this computer lent to mupdf. */
function lent<T>(run: () => T): T {
  lending = true;
  try {
    return run();
  } finally {
    lending = false;
  }
}

/**
 * Has mupdf draw the text boxes `objs` in a scratch document, cuts the fonts
 * it put in to the letters drawn, and puts what it drew on the boxes, their
 * fonts once for them all. A font of this computer its maker lets in only
 * whole, `name`'s, stays whole, and the fonts beside it too. Drawing in the
 * document itself would put the whole font into it: mupdf cuts fonts only
 * for a whole document, the fonts of the PDF too.
 */
function drawApart(objs: mupdf.PDFObject[], name: string | null): void {
  const pdf = opened();
  const scratch = newScratch();
  const copies: { page: mupdf.PDFPage; annot: mupdf.PDFAnnotation }[] = [];
  try {
    for (const obj of objs) {
      const copy = copyInto(scratch, obj, SCRATCH_PAGE);
      copies.push(copy);
      const [x0, y0, x1, y1] = copy.annot.getRect();
      const text = broke(copy.annot, obj.get('Rotate').asNumber() % 180 ? y1 - y0 : x1 - x0);
      // the text box itself keeps its text as it was typed
      if (text !== copy.annot.getContents()) copy.annot.setContents(text);
      lent(() => copy.annot.update());
    }
    if (!name || !fonts.get(name)!.whole) scratch.subsetFonts();
    const graft = pdf.newGraftMap();
    copies.forEach(({ annot }, i) => {
      const from = annot.getObject();
      objs[i].put('AP', { N: graft.graftObject(from.get('AP', 'N')) });
      // mupdf moves a box with a callout line to take the line in
      for (const key of ['Rect', 'RD']) if (!from.get(key).isNull()) objs[i].put(key, graft.graftObject(from.get(key)));
    });
  } finally {
    letGo(scratch, copies);
  }
}

/**
 * How mupdf lays out the text of text box `annot`, in a box `width` points
 * wide: the widest line, with the room left of it, and how many lines, the
 * empty ones too. Its DS names a font of this computer, which the HTML layout
 * of mupdf breaks lines in, unlike the default font's (wrapped). `text` is laid out
 * in place of its own.
 */
function laidOut(annot: mupdf.PDFAnnotation, width: number, text?: string): { widest: number; lines: number } {
  const size = sizeOf(annot);
  const tall = 100_000; // room for every line
  const scratch = newScratch();
  const obj = annot.getObject();
  const copy = copyInto(scratch, obj, [0, 0, width, tall]);
  try {
    copy.annot.getObject().put('Rect', [0, 0, width, tall]);
    copy.annot.getObject().delete('Rotate'); // on a turned page, laid out upright all the same
    if (text !== undefined) copy.annot.setContents(text);
    lent(() => copy.annot.update());
    const list = copy.annot.toDisplayList();
    const glyphs = list.toStructuredText('');
    list.destroy();
    let widest = 0;
    const baselines: number[] = [];
    glyphs.walk({
      onChar(_c, [, y], _font, _size, quad) {
        widest = Math.max(widest, quad[2], quad[6]);
        baselines.push(y);
      },
    });
    glyphs.destroy();
    const lines = baselines.length ? Math.round((Math.max(...baselines) - Math.min(...baselines)) / (LEADING * size)) + 1 : 0;
    return { widest, lines };
  } finally {
    obj.destroy();
    letGo(scratch, [copy]);
  }
}

/** Line height in a text box, in ems: mupdf's, and the viewer's editor's. */
const LEADING = 1.2;
/** Points added to a text box widened for its text, so that rounding does not wrap it after all. */
const SLACK = 1;
/** Letters mupdf writes in a Korean, Japanese or Chinese font and lays out one em wide. */
const CJK_LETTER = /[\p{sc=Hangul}\p{sc=Hiragana}\p{sc=Katakana}\p{sc=Bopomofo}\p{sc=Han}]/u;
/** CJK punctuation and full-width forms, which mupdf counts as Chinese letters. */
const CJK_SIGN = /[\u3000-\u303f\uff01-\uffee]/u;
/** Characters of no script, as digits, spaces and signs, which go with the letters before them. */
const NO_SCRIPT = /[\p{sc=Common}\p{sc=Inherited}]/u;
/** The font mupdf measures the other letters of a text box with. */
let helvetica: mupdf.Font | undefined;

/** How many quarter turns clockwise the text of text box `annot` shows turned on `page`: none unless the page was turned after it was made. */
function turnsOf(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation): number {
  const obj = annot.getObject();
  const sheet = page.getObject();
  try {
    const turns = Math.round((sheet.getInheritable('Rotate').asNumber() - obj.get('Rotate').asNumber()) / 90);
    return ((turns % 4) + 4) % 4;
  } finally {
    obj.destroy();
    sheet.destroy();
  }
}

/** Fits `rect` to the text of text box `annot` on `page`, page `index` (fitUpright), the way the text runs, from the corner it starts at. */
function fitText(page: mupdf.PDFPage, annot: mupdf.PDFAnnotation, rect: mupdf.Rect, wrap: boolean, index: number): mupdf.Rect {
  const turns = turnsOf(page, annot);
  const [x0, y0, x1, y1] = rect;
  const [left, top, right, bottom] = boxes[index];
  const room = [right - x0, bottom - y0, x1 - left, y1 - top][turns];
  const [across, down] = turns % 2 ? [y1 - y0, x1 - x0] : [x1 - x0, y1 - y0];
  const [width, height] = fitUpright(annot, across, down, wrap, room);
  if (turns === 1) return [x1 - height, y0, x1, y0 + width];
  if (turns === 2) return [x1 - width, y1 - height, x1, y1];
  if (turns === 3) return [x0, y1 - width, x0 + height, y1];
  return [x0, y0, x0 + width, y0 + height];
}

/**
 * How wide and tall a box of `width` by `height` for the text box `annot` is
 * once fitted to how mupdf lays out its text, which runs wider than the
 * viewer's editor showed it: one em for each Korean letter and each digit,
 * space or sign among them, and a new line only at a space. The box widens
 * until no word runs past its edge, or with `wrap` false until no line wraps,
 * and grows down until its last line shows. It widens for a word to the edge
 * of the page at most, `room` away, where the word breaks (broke).
 */
function fitUpright(annot: mupdf.PDFAnnotation, width: number, height: number, wrap: boolean, room: number): [width: number, height: number] {
  const text = annot.getContents();
  const size = sizeOf(annot);
  const pad = 2 * annot.getBorderWidth(); // mupdf keeps the text this far in from the edges
  const most = wrap ? Math.max(room, 2 * size + 2 * pad) : Infinity;
  /** `width`, or what a line `widest` wide needs more. */
  const widened = (widest: number) => (widest > width - 2 * pad ? Math.max(width, Math.min(widest + 2 * pad + SLACK, most)) : width);
  let lines: number;
  if (fontOf(annot)) {
    // in a font of this computer: as mupdf lays the text out, its room on the left counted in;
    // it keeps twice that room on the right (pdf-appearance.c, write_rich_content)
    const laid = laidOut(annot, wrap ? width : UNWRAPPED);
    width = widened(laid.widest);
    lines = laid.widest > width - 2 * pad || !wrap ? laidOut(annot, width, broke(annot, width)).lines : laid.lines;
  } else {
    width = widened(Math.max(0, ...wrapped(text, size, wrap ? width - 2 * pad : Infinity).map((line) => line.width)));
    lines = wrapped(text, size, width - 2 * pad, true).length;
  }
  return [width, Math.max(height, lines * LEADING * size + 2 * pad)];
}

/** The size of the letters of text box `annot`; mupdf's own for one without a size. */
const sizeOf = (annot: mupdf.PDFAnnotation) => annot.getDefaultAppearance().size || 12;

/** A box width no line of a text box wraps in, in points. */
const UNWRAPPED = 100_000;

/**
 * The text of text box `annot`, to be drawn in a box `width` points wide: a
 * word wider than the box, as an address without a space, breaks where the
 * box ends, as mupdf draws it past the edge.
 */
function broke(annot: mupdf.PDFAnnotation, width: number): string {
  const text = annot.getContents();
  const size = sizeOf(annot);
  const pad = 2 * annot.getBorderWidth();
  const font = fontOf(annot);
  if (!font) {
    return wrapped(text, size, width - 2 * pad, true)
      .map((line) => line.text + (line.cut ? '\n' : ''))
      .join('');
  }
  const drawn = fonts.get(font.name)?.font;
  if (!drawn || laidOut(annot, width).widest <= width - 2 * pad) return text;
  let x = 0;
  let out = '';
  for (const c of text) {
    const glyph = drawn.encodeCharacter(c.codePointAt(0)!);
    const w = (glyph ? drawn.advanceGlyph(glyph) : 1) * size;
    // mupdf breaks such a line at a space, and beside a letter of these scripts
    if (/\s/.test(c) || CJK_LETTER.test(c)) x = 0;
    if (x && x + w > width - 3 * pad - SLACK) {
      out += '\n';
      x = 0;
    }
    out += c;
    x += w;
  }
  return out;
}

/**
 * The lines mupdf breaks `text` into in `maxw` points (pdf-appearance.c,
 * break_string), and how wide each is. With `hard` a word wider than that
 * breaks too, `cut` where it did.
 */
function wrapped(text: string, size: number, maxw: number, hard = false): { text: string; width: number; cut: boolean }[] {
  const chars = [...text];
  const lines: { text: string; width: number; cut: boolean }[] = [];
  for (let at = 0; at < chars.length; ) {
    // a line starts in the script of its first character that has one, looking on to the end of the text
    let cjk = CJK_LETTER.test(chars.slice(at).find((c) => !NO_SCRIPT.test(c)) ?? '');
    let x = 0;
    let space = 0; // where the next line starts if this one breaks: after its last space
    let spaceX = 0;
    let end = chars.length;
    let cut = false;
    for (let i = at; i < chars.length; i++) {
      const c = chars[i];
      if (c === '\n' || c === '\r') {
        end = i + 1;
        break;
      }
      if (CJK_SIGN.test(c) || CJK_LETTER.test(c)) cjk = true;
      else if (!NO_SCRIPT.test(c)) cjk = false;
      if (c === ' ') [space, spaceX] = [i + 1, x];
      const before = x;
      x += (cjk ? 1 : advance(c)) * size;
      if (x <= maxw) continue;
      // the first word stays on its line however long it is
      if (space) [end, x] = [space, spaceX];
      else if (hard && i > at) [end, x, cut] = [i, before, true];
      else continue;
      break;
    }
    lines.push({ text: chars.slice(at, end).join(''), width: x, cut });
    at = end;
  }
  return lines;
}

/** How wide Helvetica draws `c`, in ems. */
function advance(c: string): number {
  helvetica ??= new mupdf.Font('Helvetica');
  return helvetica.advanceGlyph(helvetica.encodeCharacter(c.codePointAt(0)!));
}

/** The quad of an upright rectangle: upper left, upper right, lower left, lower right. */
function quad([x0, y0, x1, y1]: mupdf.Rect): mupdf.Quad {
  return [x0, y0, x1, y0, x0, y1, x1, y1];
}

/** The rectangle with corners `a` and `b`. */
function around([ax, ay]: Point, [bx, by]: Point): Rect {
  return [Math.min(ax, bx), Math.min(ay, by), Math.max(ax, bx), Math.max(ay, by)];
}
