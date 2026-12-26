// The review of a draft in a tab (docs/DRAFT.md 「대본 확인 화면」): its scenes,
// what each shows with all its marks drawn, and its sentences (review.ts).
// The user approves it here and nowhere else: by a press of the button and
// the answer to what it asks. While it shows, the files are looked at every
// moment, as the AI writes them itself.
import { invoke } from '@tauri-apps/api/core';
import { message } from '@tauri-apps/plugin-dialog';
import { keepApp, readApp } from '../platform/app-settings.ts';
import { takeDrops } from '../platform/drop.ts';
import { followMcp } from '../platform/mcp-switch.ts';
import { shell } from '../platform/shell.ts';
import { plainPath } from '../md/paths.ts';
import { Board } from '../lesson/board.ts';
import { choose, copy, make, timeOf } from '../lesson/edits.ts';
import { runsText } from '../lesson/load.ts';
import { Picture } from '../lesson/picture.ts';
import { keepPresses } from '../lesson/presses.ts';
import { minutesOf, STAGES } from './draft.ts';
import { OpenedDraft } from './load.ts';
import { askWay } from './pick.ts';
import { Reader } from './reader.ts';
import { Review } from './review.ts';
import { Speaker } from './speaker.ts';
import type { Computer } from './voice.ts';
import type { Place, Voicing } from './voicing.ts';

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const canvas = $<HTMLCanvasElement>('picture');
const path = new URLSearchParams(location.search).get('path')!;
/** How often the files are looked at, in milliseconds. */
const LOOK = 2000;
/** How long all the marks of a sentence stay before those after it are drawn too, in milliseconds. */
const STAY = 600;

let opened: OpenedDraft | null = null;
let picture: Picture | null = null;
let review: Review | null = null;
/** The draft being given a voice, in place of the review. */
let voicing: Voicing | null = null;
const board = new Board($('view'), $('sheet'), canvas);
keepPresses(document);

// ---------- the slide ----------

/** Which drawing goes on: one asked for before is given up. */
let drawing = 0;

/** Draws scene `at` as it is at `t`, its end with all it marks when that is not said. */
async function draw(at: number, t?: number): Promise<void> {
  const run = ++drawing;
  const timed = opened?.times[at];
  const show = async () => {
    if (!picture || !timed) throw new Error('no scene');
    const when = t ?? timed.start + timed.length - 1;
    await picture.ready(when);
    if (run !== drawing) return;
    picture.draw(canvas.getContext('2d', { alpha: false })!, when);
    board.turn(timed.scene.id);
  };
  const drawn = await show().then(() => true, () => false);
  if (run !== drawing) return;
  $('sheet').hidden = !drawn;
  $('start').hidden = opened!.stage !== '기획';
  $('none').hidden = drawn || !$('start').hidden;
}

/** Draws again the marks that start as sentence `n` of scene `at` is said, and then the others. */
async function replay(at: number, n: number): Promise<void> {
  const marks = opened!.marksOf(at, n);
  if (!marks.length) return draw(at);
  const first = Math.min(...marks.map(({ begin }) => begin));
  const last = Math.max(...marks.map(({ begin, duration }) => begin + duration));
  const began = performance.now();
  for (let t = first; t < last + STAY; t = first + performance.now() - began) {
    const shown = draw(at, Math.min(t, last));
    const run = drawing;
    await shown;
    await new Promise(requestAnimationFrame);
    if (run !== drawing) return;
  }
  return draw(at);
}

// ---------- the draft as a whole ----------

const left = () => {
  const { scenes } = opened!.draft!;
  return { unsure: scenes.flatMap(({ sentences }) => sentences).filter(({ unsure }) => unsure).length, notes: scenes.filter(({ note }) => note).length };
};
/** Puts `lines` in the list, as text alone. */
const fill = (list: Element, lines: string[]) => list.replaceChildren(...lines.map((textContent) => Object.assign(document.createElement('li'), { textContent })));

/** Shows what there is to say of the whole draft, and whether it can be approved. */
function tell(): void {
  const voices = voicing !== null;
  $('read').hidden = $('back').hidden = $('make').hidden = !voices;
  $('voice').hidden = voices || !opened!.approved;
  $('approve').hidden = voices || opened!.approved;
  const stage = voices ? '음성과 영상' : opened!.stage;
  $('stages').replaceChildren(...STAGES.map((textContent) => make('li', { textContent, ariaCurrent: textContent === stage ? 'step' : null })));
  if (voicing) {
    const { said, whole } = voicing.summary;
    $('summary').textContent = said;
    $<HTMLButtonElement>('make').disabled = !whole;
    $<HTMLButtonElement>('back').disabled = !voicing.idle;
    $('copy').hidden = $('faults').hidden = $('standing').hidden = true;
    return;
  }
  const { draft, errors, warnings, hints, changes, approved, standing } = opened!;
  const { unsure, notes } = left();
  const cited = draft!.scenes.flatMap(({ sentences }) => sentences).filter(({ sources }) => sources.length).length;
  $('summary').textContent = [`장면 ${draft!.scenes.length}개`, `약 ${minutesOf(draft!.about_ms)}`, `확인할 문장 ${unsure}개`, `근거 있는 문장 ${cited}개`, notes && `부탁 ${notes}건`, errors.length && `오류 ${errors.length}건`, warnings.length && `경고 ${warnings.length}건`, hints.length && `살펴볼 것 ${hints.length}건`].filter(Boolean).join(' · ');
  $('copy').hidden = stage !== '대본 쓰는 중';
  const whole = opened!.faultsOf(null);
  $('faults').hidden = !whole.errors.length && !whole.warnings.length && !standing.wrong;
  const [wrong, warned] = $('faults').querySelectorAll('ul');
  fill(wrong, [...whole.errors, ...(standing.wrong && !whole.errors.length ? [standing.wrong] : [])]);
  fill(warned, whole.warnings);

  const { approval } = standing;
  const box = $('standing');
  box.hidden = !approval;
  if (approval) {
    box.querySelector('span')!.textContent = approved ? `${timeOf(approval.at)}에 승인했습니다.` : `${timeOf(approval.at)}에 승인한 뒤 ${errors.length ? '오류가 생겨 고친 뒤' : '바뀌어'} 다시 승인해야 합니다. 바뀐 장면 ${changes!.scenes.size}개`;
    fill(box.querySelector('ul')!, changes!.whole);
    box.querySelector('label')!.hidden = !changes!.scenes.size;
    if (!changes!.scenes.size && review?.onlyChanged) only(false);
  }
  const approve = $<HTMLButtonElement>('approve');
  approve.disabled = errors.length > 0 || !draft!.scenes.length || !standing.files;
  approve.title = errors.length ? '오류를 모두 고쳐야 승인할 수 있습니다' : '';
}

const changedOnly = $('standing').querySelector('input')!;
function only(on: boolean): void {
  changedOnly.checked = review!.onlyChanged = on;
}
changedOnly.addEventListener('change', () => {
  only(changedOnly.checked);
  review!.render();
});

/** Whether what is in the file is what shows, saved once the user says so: `why` that is needed. */
async function saved(why: string): Promise<boolean> {
  // what is typed is taken by the press itself, and then checked
  return !review!.dirty || (!(await choose('저장하지 않은 편집이 있습니다', `${why} 먼저 저장하세요.`, ['저장', '취소'])) && review!.save());
}

$('approve').addEventListener('click', async () => {
  if (!(await saved('승인은 저장된 초안에 합니다.'))) return;
  if ($<HTMLButtonElement>('approve').disabled) return;
  const { draft, standing, stamp } = opened!;
  const { unsure, notes } = left();
  const rest = [unsure && `확인이 필요한 문장이 ${unsure}개`, notes && `답하지 않은 부탁이 ${notes}건`].filter(Boolean).join(', ');
  const answer = await choose('이 초안을 승인할까요?', `장면 ${draft!.scenes.length}개, 약 ${minutesOf(draft!.about_ms)}입니다. ${rest ? `${rest} 남아 있습니다. ` : ''}승인한 뒤에 대본이나 문서가 바뀌면 다시 확인해야 합니다.`, ['승인', '취소']);
  if (answer) return;
  try {
    if ((await glance()) === seen && (await invoke<boolean>('draft_approve', { path, stamp, files: standing.files }))) {
      await opened!.stand();
      tell();
      review!.render();
    } else {
      await reread();
      await choose('승인하지 않았습니다', '그 사이에 초안이나 문서가 바뀌었습니다. 다시 읽은 내용을 확인한 뒤 승인하세요.', ['확인']);
    }
  } catch (error) {
    void message(String(error), { title: '승인하지 못했습니다', kind: 'error' });
  }
});

// ---------- the voice ----------

/** The voice of the computer the user picked for this draft. */
let computer: Computer | null = null;
const readPick = async () => (computer = (await readApp()).computerVoices[path] ?? null);
async function keepPick(voice: Computer | null): Promise<void> {
  const { [path]: _, ...others } = (await readApp()).computerVoices;
  await keepApp('computerVoices', voice ? { ...others, [path]: voice } : others);
  computer = voice;
}

const voicingHost = {
  get opened() {
    return opened!;
  },
  get computer() {
    return computer;
  },
  shown: (at: number) => void draw(at),
  changed: tell,
  close: (which: Voicing) => {
    if (voicing === which) closeVoicing();
  },
  unsaved: (lesson: string) => shell.tabs().some((tab) => tab.path === lesson && tab.dirty),
  made: (lesson: string) => shell.reopen(lesson),
  open: (lesson: string) => shell.openFile(lesson),
  read: (place: Place) => void read(place).catch(fail),
};

/** Shows `next` in place of what shows, at `place` or its first sentence without a voice. */
async function begin<T extends Voicing>(next: T, place?: Place): Promise<T> {
  voicing = next;
  await next.start(place);
  return next;
}
const parts = () => [$('read'), $('scenes'), $('panel')] as const;

/** Whether the window asks for a microphone, which nothing here shows. */
let picking = false;

/** Has the user read the draft aloud, from `place` on when that is said. */
async function read(place?: Place): Promise<void> {
  picking = true;
  try {
    await readWith(place);
  } finally {
    picking = false;
  }
}
async function readWith(place?: Place): Promise<void> {
  const microphone = await shell.askMicrophone({
    title: '대본 녹음',
    text: '<p>화면에 나오는 문장을 하나씩 읽어 녹음합니다. 모든 문장에 음성이 있으면 강의가 됩니다.</p><p>녹음은 강의 폴더에만 저장하고 앱이 밖으로 보내지 않습니다. 강의 폴더를 iCloud나 OneDrive로 동기화하면 그 서비스에는 올라갑니다.</p>',
    start: '녹음 화면 열기',
  });
  // it may have changed while they were asked
  if (!microphone || !opened!.approved) return;
  await invoke('voice_open', { path, microphone });
  voicing?.end();
  await begin(new Reader(voicingHost, ...parts()), place);
}

/** Has the computer say it in the voice picked. */
const speak = (place?: Place) => begin(new Speaker(voicingHost, ...parts()), place);
const fail = (error: unknown) => {
  if (voicing) closeVoicing();
  void message(String(error), { title: '음성을 만들지 못했습니다', kind: 'error' });
};

const READY = '음성은 승인한 초안으로 만듭니다.';
/** Whether what shows is the files as they are, read anew when they are not. */
const fresh = async () => (await glance()) === seen || reread();

/** Gives the draft a voice, once it is known to be as the user approved it and whose voice. */
$('voice').addEventListener('click', async () => {
  if (!(await saved(READY)) || !(await fresh())) return;
  if (!opened!.approved || voicing) return;
  try {
    const way = await askWay(path, opened!.draft!, await readPick());
    // it may have changed while they were asked
    if (!way || !opened!.approved) return;
    await keepPick(way === 'mic' ? null : way);
    if (way === 'mic') return await read();
    const speaker = await speak();
    await speaker.makeMissing();
  } catch (error) {
    fail(error);
  }
});
function closeVoicing(): void {
  const { scene } = voicing!;
  voicing!.end();
  voicing = null;
  review!.goTo(scene);
  // there are voices of it now, or a lecture
  void opened!.stand().then(tell);
}
/** Whether what is being read or made may be cut off, as the draft closes; `asking` before the user is asked. */
async function leavesVoice(asking = () => {}): Promise<boolean> {
  if (!voicing || voicing.idle) return true;
  asking();
  return !(await choose('녹음하거나 음성을 만드는 중입니다', '지금 닫으면 읽거나 만들고 있는 것은 남지 않습니다. 이미 남긴 문장의 음성은 그대로 있습니다.', ['닫기', '계속하기']));
}
$('back').addEventListener('click', closeVoicing);
$('make').addEventListener('click', () => void voicing?.make());

window.hvVoiceAgain = async (id) => {
  await window.hvDraft;
  if (opened!.asks) return void choose('문서의 코드를 먼저 허락하세요', '이 초안의 문서는 허락한 뒤에 열립니다. 「허락하고 열기」를 누른 뒤 강의 탭에서 다시 하세요.', ['확인']);
  const scene = opened?.draft?.scenes.findIndex((each) => each.id === id) ?? -1;
  if (scene < 0) return void choose('초안에 없는 장면입니다', `장면 「${id}」은(는) 강의에만 있어 음성을 새로 만들 수 없습니다. 강의의 장면 편집에서 고치세요.`, ['확인']);
  if (voicing && !voicing.idle) return void choose('음성을 만드는 중입니다', '멈추거나 끝난 뒤에 이 장면을 고치세요.', ['확인']);
  if (voicing) closeVoicing();
  review!.goTo(scene);
  if (!(await saved(READY)) || !(await fresh())) return;
  if (!opened!.approved) return void choose('대본을 먼저 승인하세요', '초안이 승인된 상태가 아니어서 음성 화면을 열지 않았습니다. 이 장면의 대본을 확인하고 승인한 뒤 「음성 만들기」를 누르세요.', ['확인']);
  const place = { scene, n: 0 };
  await ((await readPick()) ? speak(place) : read(place)).catch(fail);
};
window.hvSpeaking = {
  async start() {
    if (opened!.asks) throw new Error('이 초안의 문서는 코드가 실행되는 것이라 사용자의 허락을 기다립니다. 앱에 열어 두었으니 「허락하고 열기」를 눌러 달라고 한 뒤 다시 하세요');
    // it may have changed since it was found approved
    if (!opened!.approved) throw new Error('그 사이에 초안이나 문서가 바뀌어 음성을 만들지 않았습니다. 사용자가 대본 확인 화면에서 바뀐 곳을 보고 다시 승인해야 합니다');
    if (voicing) throw new Error('사용자가 앱에서 이 초안의 음성을 만들고 있습니다');
    if (!(await readPick())) throw new Error('고른 목소리가 없습니다');
    const speaker = await speak();
    // it goes on after the AI has its answer
    void speaker.makeMissing().then((right) => {
      if (right && voicing === speaker) void speaker.make(true);
    });
  },
  asks: () => picking || !!document.querySelector('dialog[open]'),
  now: () =>
    voicing && {
      by: voicing instanceof Speaker ? 'computer' : 'user',
      idle: voicing.idle,
      making: voicing instanceof Speaker ? voicing.progress : null,
      waits_for_user: window.hvSpeaking!.asks(),
      said: voicing.said,
    },
};

// ---------- the AI ----------

/** What the user sends their AI, to have the draft written or put right. */
const letter = (writes: boolean) => `Hossam Lecture Studio의 ${writes ? 'draft_guide 도구로 쓰는 방법을 읽고, 이 강의 초안에 슬라이드와 대본을 써 주세요' : 'draft_status와 draft_check 도구로 남은 부탁과 오류를 보고, 이 강의 초안을 고쳐 주세요'}.\n${plainPath(path)}`;
const start = $('start');
start.querySelector('pre')!.textContent = letter(true);
const first = start.querySelector<HTMLButtonElement>('[value=copy]')!;
first.addEventListener('click', () => void copy(first, letter(true)));
$('copy').addEventListener('click', async () => {
  if (await saved('AI는 저장된 초안을 읽습니다.')) await copy($<HTMLButtonElement>('copy'), letter(false));
});
start.querySelector('[value=settings]')!.addEventListener('click', () => shell.openSettings());
/** Shows whether an AI can reach the draft. */
let served = false;
const reach = async () => void (start.querySelector<HTMLElement>('.off')!.hidden = served && (await readApp()).mcpLesson);
followMcp(({ on }) => {
  served = on;
  void reach();
});
// told by the window's page once 환경 설정 closes
document.addEventListener('visibilitychange', () => void reach());

// ---------- the files ----------

/** The document's files as they were when it was read, by their sizes and times. */
let seen = '';
const glance = () => invoke<string>('draft_glance', { path });
/** Whether the draft is being read. */
let reading = false;

/**
 * Reads the draft and its document, `allowed` when the user just let its code
 * run. False when the user went on meanwhile, as a deck takes long: what is
 * read is let go of, and the next look (`look`) finds the files changed still.
 */
async function readFiles(allowed = false): Promise<boolean> {
  reading = true;
  const was = review?.value;
  try {
    // before they are read, so that one changed meanwhile is seen
    const now = await glance().catch(() => '');
    const next = await OpenedDraft.at(path, allowed);
    const changed = !!review?.changedSince(was);
    if (changed || voicing) {
      next.close();
      if (changed) $('outside').hidden = false;
      return false;
    }
    opened?.close();
    opened = next;
    seen = now;
    return true;
  } finally {
    reading = false;
  }
}

/** Shows the draft as it was read. */
function show(was?: string): void {
  const { draft, lesson, errors } = opened!;
  const name = lesson?.title || path.split(/[\\/]/).at(-2) || '강의 초안';
  document.title = name;
  $('wait').hidden = $('asks').hidden = $('outside').hidden = true;
  $('failed').hidden = draft !== null;
  $('stage').hidden = !draft;
  shell.report(window, { name, failed: false, dirty: false });
  if (!draft) {
    fill($('failed').querySelector('ul')!, errors.map(({ message }) => message));
    return board.bar.title(name, '강의 초안 · 읽지 못함');
  }
  picture = null;
  if (lesson) {
    const { width, height } = lesson.video;
    if (canvas.width !== width || canvas.height !== height) Object.assign(canvas, { width, height });
    picture = new Picture(opened!, false);
    // with its answer, as the user reads it
    picture.picked = null;
  }
  const host = {
    get opened() {
      return opened!;
    },
    shown: (at: number) => {
      tell();
      void draw(at);
    },
    replay: (at: number, n: number) => void replay(at, n),
    changed: (dirty: boolean) => shell.report(window, { name: document.title, failed: false, dirty }),
    goTo: () => void reread(),
  };
  review ??= new Review(host, $('panel'), $('scenes'));
  board.bar.title(name, `강의 초안 · 장면 ${draft.scenes.length}개 · 펜 판서는 저장되지 않음`);
  board.bar.turning();
  board.fit();
  review.reread(was);
}

/** Has the user let the code of its document run when it has any: only their own click does. */
async function allowed(): Promise<void> {
  if (!opened!.asks) return;
  const name = opened!.lesson?.title || '강의 초안';
  shell.report(window, { name, failed: false, dirty: false });
  board.bar.title(name, '강의 초안 · 실행 허락 전');
  $('wait').hidden = $('stage').hidden = $('failed').hidden = true;
  $('asks').querySelector('p')!.textContent = runsText(path);
  $('asks').hidden = false;
  await new Promise((resolve) => $('asks').querySelector('button')!.addEventListener('click', resolve, { once: true }));
  $('asks').hidden = true;
  $('wait').hidden = false;
  await readFiles(true);
}

/** False when it stays as it is (`readFiles`). */
async function reread(): Promise<boolean> {
  const was = review ? opened?.draft?.scenes[review.scene]?.id : undefined;
  if (!(await readFiles())) return false;
  await allowed();
  show(was);
  return true;
}

/** The files as they were at the last look, which one still being written differs from. */
let last = '';
/** Reads the files anew once another program changed them and is done, unless something here is not saved. */
async function look(): Promise<void> {
  if (reading || (voicing && !voicing.idle) || !opened || opened.asks || document.querySelector('dialog[open]')) return;
  const [stamp, files] = await Promise.all([invoke<string>('lesson_stamp', { path }), glance()]);
  const now = `${stamp} ${files}`;
  const same = now === last;
  last = now;
  if (reading) return;
  const changed = stamp !== opened.stamp || files !== seen;
  if (!changed || !same) return void (changed || ($('outside').hidden = true));
  if (review?.dirty || review?.typing) $('outside').hidden = false;
  else {
    // what is read is not what was approved any more
    const was = voicing !== null;
    if (voicing) closeVoicing();
    await reread();
    if (was) void choose('음성 화면을 닫았습니다', '그 사이에 초안이나 문서가 바뀌었습니다. 그때까지의 음성은 남아 있습니다. 바뀐 내용을 확인해 승인한 뒤 이어서 하세요.', ['확인']);
  }
}
const looking = () =>
  setTimeout(async () => {
    // one gone for a moment, as another takes its place
    await look().catch(() => {});
    looking();
  }, LOOK);
$('outside').querySelector('button')!.addEventListener('click', async () => {
  if (!(await choose('파일을 다시 읽을까요?', '여기서 저장하지 않은 편집이 없어집니다.', ['다시 읽기', '취소']))) await reread();
});

// ---------- the window's page ----------

takeDrops();
const step = (by: 1 | -1) => void (voicing ?? review?.goTo(review.scene + by));
board.serve(() => (voicing ? null : review), { prev: () => step(-1), next: () => step(1), page: (n) => void (voicing ?? review?.goTo(Number(n) - 1)) }, leavesVoice);
window.hvTakes = () => !!voicing;
document.addEventListener('keydown', (event) => {
  if (voicing) return voicing.key(event);
  if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || (event.target as Element).closest('input, textarea, dialog')) return;
  if (event.key === 'ArrowRight' || event.key === 'PageDown') step(1);
  else if (event.key === 'ArrowLeft' || event.key === 'PageUp') step(-1);
  else return;
  event.preventDefault();
});
const textOf = (at: number) => opened!.draft!.scenes[at].sentences.map(({ text }) => text).join('\n');
// a scene is to the AI what a page is (src/shell/mcp.ts)
window.hvRead = {
  where: () => ({ page: review && opened?.draft?.scenes.length ? review.scene + 1 : null, pages: opened ? (opened.draft?.scenes.length ?? 0) : null, kind: '강의 초안(쪽 번호는 장면 번호)' }),
  shown: async () => (review && opened?.draft?.scenes.length ? textOf(review.scene) : ''),
  selected: async () => '',
  all: async (from = 1, to = Infinity) => (opened?.draft?.scenes ?? []).slice(from - 1, to).map(({ id }, i) => `[${id}] ${textOf(from - 1 + i)}`).join('\n'),
};
let settled = (_: OpenedDraft) => {};
window.hvDraft = new Promise((resolve) => (settled = resolve));
addEventListener('pagehide', () => {
  // by the window's page, which stays
  if (voicing instanceof Reader) shell.closeMicrophone(path);
  if (voicing instanceof Speaker && !voicing.idle) shell.stopSpeaking();
  opened?.close();
});
shell.ready(window);

await readFiles();
// the AI that opened it is told now, and does not wait for the user
if (opened!.asks) settled(opened!);
await allowed();
show();
settled(opened!);
looking();
