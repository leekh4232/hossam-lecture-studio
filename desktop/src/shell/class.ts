// A class kept as a lecture file (docs/LESSON.md 「수업을 강의로 저장하기」), as
// the window's page drives it: 「도구」 menu's item asks for the microphone,
// has the viewer shown tell of its document (src/pdf/class.ts,
// src/html/class.ts) and the app write it down (src-tauri/src/class.rs), and
// at the end makes the lecture of what was written (src/class/score.ts), as
// it does at the start for a class cut off. A small panel over the tabs shows
// that it goes on, and pauses and ends it.
import { invoke } from '@tauri-apps/api/core';
import { getCurrentWebviewWindow } from '@tauri-apps/api/webviewWindow';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { AROUND, fitting } from '../platform/fitting.ts';
import { clockOf, dbfs, meterWidth } from '../platform/record-state.ts';
import { Clock, lessonOf, notesOf, type Head, type Note } from '../class/score.ts';
import type { ClassView, Telling } from './api.ts';
import { askMicrophone, copies, type Beside } from './record.ts';

export const APP = 'Hossam Lecture Studio';

/** The document shown, as main.ts has it: its viewer, its name and the file of a deck. */
export type Shown = { frame: Window; name: string; path: string | null };

let shown: () => Shown | null = () => null;
/** Opens the lecture at `path` in a tab. */
let open: (path: string) => void = () => {};

/** The class going on. */
let going: { folder: string; view: ClassView; frame: Window; clock: Clock; paused: boolean } | null = null;
/** Between two states: starting, or being made into its lecture. */
let busy = false;
let making = false;

/** What the app is doing with a class: getting ready for one, keeping it, or making its lecture; none without one. */
export const classState = (): 'preparing' | 'keeping' | 'making' | null => (going ? 'keeping' : making ? 'making' : busy ? 'preparing' : null);

/** Whether the viewer's page is still there with the document the class began with. */
const isHere = () => {
  try {
    return !going!.frame.closed && going!.frame.hvClass === going!.view && going!.view.here();
  } catch {
    return false;
  }
};

const fail = (what: string, error: unknown) => message(`${what}\n\n${error instanceof Error ? error.message : error}`, { title: APP, kind: 'error' });

/** Starts keeping the class of the document shown, or ends the one going on once asked. */
export async function toggleClass(): Promise<void> {
  if (busy) return;
  if (going) {
    const end = await ask('수업 저장을 끝내고 강의 파일로 만들까요?', { title: APP, kind: 'info', okLabel: '끝내고 저장', cancelLabel: '계속 수업' });
    if (end && going) await endClass();
    return;
  }
  const document = shown();
  if (!document?.frame.hvClass) {
    await message('PDF나 Slidev 슬라이드를 연 탭에서 시작할 수 있습니다. html, md, ipynb 문서의 수업은 아직 저장하지 못합니다. Slidev 덱인 md는 「Slidev로 보기」로 연 뒤 시작하세요.', { title: APP, kind: 'info' });
    return;
  }
  busy = true;
  try {
    await start(document, document.frame.hvClass);
  } finally {
    busy = false;
  }
}

async function start({ frame, name, path }: Shown, view: ClassView): Promise<void> {
  // a deck's folder goes into the lecture with it, which is shown first
  let beside: Beside | null = null;
  if (path && !/\.pdf$/i.test(path)) {
    try {
      beside = await invoke<Beside | null>('class_deck', { path, slides: true });
    } catch (error) {
      return void (await fail('수업 저장을 시작하지 못했습니다.', error));
    }
  }
  const microphone = await askMicrophone({
    title: '수업을 강의로 저장',
    text: `<p>수업하는 동안의 목소리, 쪽 넘김, 펜과 형광펜 판서를 강의 파일로 만듭니다. 도형, 메모, 글 상자는 담지 않습니다.</p>
    <p><b>마이크에 들어온 학생의 목소리도 함께 녹음됩니다.</b> 녹음은 이 컴퓨터의 문서 폴더에만 저장하고 앱이 밖으로 보내지 않습니다. 문서 폴더를 iCloud나 OneDrive로 동기화하면 그 서비스에는 올라갑니다.</p>`,
    more: beside ? copies(beside) : undefined,
    start: '수업 시작',
  });
  if (!microphone) return;

  const clock = new Clock();
  /** What is told before the app takes notes. */
  let waiting: Note[] | null = [];
  const note = (each: Note) => {
    if (waiting) waiting.push(each);
    else void invoke('class_note', { note: JSON.stringify(each) }).catch((error) => console.error('a note of the class is lost', error));
  };
  /** From a viewer's clock, which began with its own page, to this one's. */
  const clocks = () => performance.now() - frame.performance.now();
  const tell: Telling = {
    place: (page, click, at) => note({ t: clock.ms(at + clocks()), page, click }),
    line({ points, ...line }) {
      const apart = clocks();
      const from = points[0][2] + apart;
      if (!clock.on(from)) return false;
      const t = clock.ms(from);
      // what is written while paused is left out
      const off = points.findIndex(([, , at]) => !clock.on(at + apart));
      const kept = off < 0 ? points : points.slice(0, off);
      note({ ...line, t, points: kept.map(([x, y, at]) => [short(x), short(y), Math.round(clock.ms(at + apart) - t)]) });
      return true;
    },
    gone: (gone, at) => note({ t: clock.ms(at + clocks()), gone }),
  };

  let folder: string | null = null;
  // a large deck takes a while to copy
  panel.hidden = false;
  draw();
  try {
    const bytes = await view.begin(tell);
    const title = name.replace(/\.[^.]+$/, '');
    const fit = fitting('', title, AROUND) || APP;
    const begun = await invoke<{ folder: string; document: string }>('class_begin', { title: fit, name: bytes ? `${fit}.pdf` : name, deck: bytes ? null : path });
    folder = begun.folder;
    if (bytes) await invoke('class_document', bytes, { headers: { folder: encodeURIComponent(folder), name: encodeURIComponent(begun.document) } });
    const head: Head = { title, document: begun.document };
    await invoke('class_go', { folder, head: JSON.stringify(head), microphone });
  } catch (error) {
    hide();
    await view.end();
    if (folder) await invoke('class_drop', { folder }).catch(() => {});
    await fail('수업 저장을 시작하지 못했습니다.', error);
    return;
  }
  clock.go(performance.now());
  const before = waiting;
  waiting = null;
  before.forEach(note);
  going = { folder, view, frame, clock, paused: false };
  show();
}

/** Finer than a pixel of the largest video. */
const short = (part: number) => Math.round(part * 1e5) / 1e5;

async function pause(): Promise<void> {
  if (!going || busy) return;
  busy = true;
  try {
    const at = performance.now();
    const ms = await invoke<number>('class_pause', { paused: !going.paused });
    if (going.paused) going.clock.go(performance.now());
    else going.clock.pause(at, ms);
    going.paused = !going.paused;
  } catch (error) {
    await fail(going.paused ? '수업 저장을 이어 가지 못했습니다. 마이크를 확인해 주세요.' : '수업 저장을 멈추지 못했습니다.', error);
  } finally {
    busy = false;
    draw();
  }
}

/** Ends the class and makes its lecture, saying `why` first when it ends by itself, or nothing as the app `closes`. */
export async function endClass(why = '', closes = false): Promise<void> {
  if (!going) return;
  const { folder, view } = going;
  busy = true;
  draw();
  try {
    // a viewer already gone has nothing to end
    await Promise.resolve(view.end()).catch(() => {});
    await invoke('class_stop');
    going = null;
    making = true;
    const made = await finish(folder);
    hide();
    if (made && !closes) await tellMade(made, why || '수업을 강의로 저장했습니다.');
  } catch (error) {
    going = null;
    hide();
    await fail(`${why ? `${why}\n\n` : ''}녹음과 판서는 남아 있습니다. 앱을 다시 켜면 강의로 다시 마무리합니다.`, error);
  } finally {
    busy = making = false;
  }
}

/** Makes the lecture of the class in `folder`: its lesson.json, or none when nothing was heard. */
async function finish(folder: string): Promise<string | null> {
  const kept = await invoke<{ notes: string; ms: number }>('class_kept', { folder });
  const { head, notes } = notesOf(kept.notes);
  const { lesson, cuts } = lessonOf(head, notes, kept.ms);
  if (!kept.ms || !cuts.length) {
    const stays = await invoke<boolean>('class_drop', { folder });
    if (stays) await message(`녹음된 소리가 없어 강의로 만들지 못했습니다. 판서는 수업 폴더에 남겨 두었습니다.\n\n${folder}`, { title: APP, kind: 'warning' });
    return null;
  }
  // a point of a stroke on one line, as a long class has hundreds of thousands
  const text = JSON.stringify(lesson, null, 1).replace(/\[\n *([^\s",[\]{}]+),\n *([^\s",[\]{}]+),\n *(\d+)\n *\]/g, '[$1, $2, $3]');
  return invoke<string>('class_finish', { folder, lesson: text, cuts });
}

/** Says where the lecture is, and opens it when asked. */
async function tellMade(path: string, said: string): Promise<void> {
  if (await ask(`${said}\n\n${path}`, { title: APP, kind: 'info', okLabel: '강의 열기', cancelLabel: '닫기' })) open(path);
}

// ---------- the panel ----------

const panel = Object.assign(document.createElement('div'), { className: 'hv-class', hidden: true });
panel.innerHTML = '<i></i><b role="status"></b><span class="time"></span><span class="level"><u></u></span><button type="button" class="btn" value="pause"></button><button type="button" class="btn" value="end">끝내기</button>';
const part = <T extends HTMLElement>(what: string) => panel.querySelector<T>(what)!;
let ticking = 0;

function show(): void {
  panel.hidden = false;
  draw();
  ticking = window.setInterval(() => {
    // the tab closed, or shows something else
    if (going && !busy && !isHere()) return void endClass('수업하던 문서를 닫아 수업 저장을 끝냈습니다.');
    if (going) draw();
    void invoke<number>('class_level').then((level) => (part('u').style.width = meterWidth(dbfs(going?.paused ? 0 : level))), () => {});
  }, 200);
}

function draw(): void {
  const paused = !going || going.paused;
  panel.classList.toggle('paused', paused);
  const said = !going ? '수업 저장 준비 중' : busy ? '기다리는 중' : paused ? '수업 저장 멈춤' : '수업 저장 중';
  // read out as it changes, unlike the time beside it: the microphone would hear it all along
  if (part('b').textContent !== said) part('b').textContent = said;
  part('.time').textContent = going ? clockOf(going.clock.ms(performance.now())) : '';
  part('[value=pause]').textContent = going?.paused ? '계속' : '일시 정지';
  for (const button of panel.querySelectorAll('button')) button.disabled = busy;
}

function hide(): void {
  clearInterval(ticking);
  panel.hidden = true;
}

/** Listens for what ends or pauses a class by itself, and makes the lectures of the classes cut off. */
export async function followClass(document: () => Shown | null, openLecture: (path: string) => void): Promise<void> {
  shown = document;
  open = openLecture;
  window.document.body.append(panel);
  part('[value=pause]').addEventListener('click', () => void pause());
  part('[value=end]').addEventListener('click', () => void toggleClass());
  const win = getCurrentWebviewWindow();
  await win.listen<number>('class-lost', ({ payload }) => {
    if (!going) return;
    going.clock.pause(performance.now(), payload);
    going.paused = true;
    draw();
    void message('마이크 소리가 끊겨 수업 저장을 멈췄습니다. 마이크를 확인한 뒤 「계속」을 누르세요. 그때까지의 수업은 남아 있습니다.', { title: APP, kind: 'warning' });
  });
  await win.listen<string>('class-full', ({ payload }) => void endClass(payload));
  const failed = (error: unknown) => fail('지난번에 끝내지 못한 수업을 강의로 마무리하지 못했습니다. 녹음과 판서는 남아 있습니다.', error);
  // all are made before the first is told of, which waits for the user
  const told: (() => Promise<unknown>)[] = [];
  for (const folder of await invoke<string[]>('class_left').catch((error) => (told.push(() => failed(error)), []))) {
    try {
      const made = await finish(folder);
      if (made) told.push(() => tellMade(made, '지난번에 끝내지 못한 수업을 강의로 마무리했습니다.'));
    } catch (error) {
      told.push(() => failed(error));
    }
  }
  for (const tell of told) await tell();
}
