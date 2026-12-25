// The player of a lecture file in a tab (docs/LESSON.md 「재생」): the lecture
// given as ?path= is checked, and played on a canvas of the video's size by
// the sound's clock (player.ts), drawn as its video is (picture.ts). Over it
// the pen of the md and HTML viewers, whose lines stay on their page and are
// neither saved nor in the video, and the PDF viewer's toolbar.
import { message } from '@tauri-apps/plugin-dialog';
import { Ink, type Space } from '../ink/ink.ts';
import { closeDoc, serveMenu } from '../ink/page.ts';
import { Bar } from '../ink/toolbar.ts';
import { Zoom } from '../ink/zoom.ts';
import { takeDrops } from '../platform/drop.ts';
import { mac } from '../platform/os.ts';
import { shell } from '../platform/shell.ts';
import { choose, Editor } from './editor.ts';
import { faultLine, sceneAt } from './lesson.ts';
import { Opened, runsText } from './load.ts';
import { Picture } from './picture.ts';
import { Player } from './player.ts';
import { boxesOf } from './quiz.ts';

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const [view, sheet, canvas] = [$('view'), $('sheet'), $<HTMLCanvasElement>('picture')];
const [play, scenes, slider, captions] = [$<HTMLButtonElement>('play'), $<HTMLSelectElement>('scenes'), $<HTMLInputElement>('at'), $('captions')];
const path = new URLSearchParams(location.search).get('path')!;

let opened: Opened | null = null;
let picture: Picture | null = null;
let player: Player | null = null;
let editor: Editor | null = null;

// ---------- the pen ----------

/** The page shown, or the place of a document without pages, which a line is kept on, in the video's pixels. */
let page = '';
const space: Space = {
  anchor: () => page,
  place: (at) => {
    const scale = canvas.width ? sheet.clientWidth / canvas.width : 1;
    return at === page ? { x: 0, y: 0, sx: scale, sy: scale, w: scale } : null;
  },
};
const zoom = new Zoom(fit, view);
const ink = new Ink(sheet, space);
const bar = new Bar(ink, zoom, { frame: true });

/** The picture as large as its place holds it, times the zoom. */
function fit(): void {
  if (!opened?.lesson) return;
  const { width, height } = opened.lesson.video;
  // scroll bars only for a larger picture: once there, they would keep themselves there by the room they take
  view.style.overflow = zoom.level > 1 ? 'auto' : 'hidden';
  const scale = Math.min(view.offsetWidth / width, view.offsetHeight / height) * zoom.level;
  sheet.style.width = `${Math.floor(width * scale)}px`;
  sheet.style.height = `${Math.floor(height * scale)}px`;
  ink.draw();
}
new ResizeObserver(fit).observe(view);

// ---------- what shows ----------

const clock = (ms: number) => {
  const s = Math.floor(ms / 1000);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
};
let drawn = '';

/** Shows the time the player is at, and goes on with each frame while it plays. */
function show(): void {
  if (!opened || !picture || !player) return;
  const t = player.now;
  const at = sceneAt(opened.times, t);
  ask(at);
  if (picture.has(t)) {
    const key = picture.keyAt(t);
    if (key !== drawn) picture.draw(canvas.getContext('2d', { alpha: false })!, t);
    drawn = key;
    const { scene } = opened.times[at];
    const on = JSON.stringify(scene.quiz ? scene.id : [scene.page, scene.show]);
    if (page !== on) {
      page = on;
      ink.draw();
    }
  } else void picture.ready(t).then(show, tell);
  play.disabled = player.asking !== null;
  play.textContent = player.playing ? '일시 정지' : '재생';
  if (scenes.selectedIndex !== at) scenes.selectedIndex = at;
  editor?.follow(at);
  if (!sliding) slider.value = String(t);
  $('time').textContent = `${clock(t)} / ${clock(opened.total)}`;
}
function follow(): void {
  show();
  if (player?.playing) requestAnimationFrame(follow);
}
const tell = (error: unknown) => {
  player?.pause();
  void message(`강의를 보여 주지 못했습니다.\n\n${error instanceof Error ? error.message : error}`, { title: 'Hossam Lecture Studio', kind: 'error' });
};

// ---------- a question ----------

const [choices, quiz] = [$('choices'), $('quiz')];
const [told, onward] = [quiz.querySelector('span')!, quiz.querySelector('button')!];
/** The scene whose question was answered, until it is left, and the one whose choices are there to pick. */
let answered: number | null = null;
let offered: number | null = null;

/** Shows what there is to do in scene `at` when it asks: pick a choice or skip it, and go on once it is answered. */
function ask(at: number): void {
  if (!picture || !player) return;
  if (answered !== at) {
    answered = null;
    picture.picked = null;
  }
  const asked = opened!.times[at].scene.quiz;
  const waits = player.asking !== null;
  if (offered !== player.asking) {
    offered = player.asking;
    const { width, height } = canvas;
    const boxes = waits ? boxesOf(canvas.getContext('2d', { alpha: false })!, asked!) : [];
    choices.replaceChildren(
      ...boxes.map(([left, top, right, bottom], i) => {
        const choice = Object.assign(document.createElement('button'), { type: 'button', ariaLabel: `${i + 1}. ${asked!.choices[i]}` });
        Object.assign(choice.style, { left: `${(left / width) * 100}%`, top: `${(top / height) * 100}%`, width: `${((right - left) / width) * 100}%`, height: `${((bottom - top) / height) * 100}%` });
        choice.addEventListener('click', () => pick(i + 1));
        return choice;
      }),
    );
  }
  const chosen = answered === null ? null : picture.picked;
  quiz.hidden = !waits && (chosen === null || player.playing);
  told.hidden = chosen === null;
  told.textContent = chosen === asked?.answer ? '맞았습니다' : '틀렸습니다';
  onward.textContent = waits ? '건너뛰기' : '계속';
}
/** Answers the question with `choice`, from 1, and shows what is right. */
function pick(choice: number): void {
  const at = player?.asking ?? null;
  if (at === null || choice > opened!.times[at].scene.quiz!.choices.length) return;
  answered = at;
  picture!.picked = choice;
  player!.seek(opened!.times[at].told);
  show();
  onward.focus();
}
/** Goes on from a question to the next scene. */
function goOn(): void {
  if (!opened || !player) return;
  const next = opened.times[sceneAt(opened.times, player.now) + 1];
  player.seek(next?.start ?? opened.total);
  if (next) start();
  else show();
}
onward.addEventListener('click', goOn);

// ---------- the controls ----------

/** Lists the scenes, and what the check warns of. */
function list(): void {
  const { times, total, warnings } = opened!;
  scenes.replaceChildren(...times.map(({ scene }, i) => new Option(`${i + 1}. ${scene.id}`)));
  slider.max = String(total);
  $('warnings').hidden = !warnings.length;
  $('warnings').textContent = `경고 ${warnings.length}건`;
}

function start(): void {
  void player?.play();
  follow();
}
function pause(): void {
  player?.pause();
  show();
}
const toggle = () => (player?.playing ? pause() : start());
/** Goes to scene `i`, playing on when it was. */
function goTo(i: number): void {
  const timed = opened?.times[i];
  if (!timed || !player) return;
  player.seek(timed.start);
  show();
}
function step(by: 1 | -1): void {
  if (opened && player) goTo(Math.max(0, sceneAt(opened.times, player.now) + by));
}
function caption(on: boolean): void {
  if (picture) picture.captions = on;
  captions.setAttribute('aria-pressed', String(on));
  show();
}

/** Whether the slider is held, when it says where to go and is not told. */
let sliding = false;
slider.addEventListener('input', () => {
  sliding = true;
  player?.seek(slider.valueAsNumber);
  show();
});
slider.addEventListener('change', () => (sliding = false));
play.addEventListener('click', toggle);
$('before').addEventListener('click', () => step(-1));
$('after').addEventListener('click', () => step(1));
scenes.addEventListener('change', () => goTo(scenes.selectedIndex));
captions.addEventListener('click', () => caption(!picture?.captions));
$('make').addEventListener('click', async () => {
  pause();
  if (editor?.dirty) {
    const answer = await choose('저장하지 않은 편집이 있습니다', '영상은 저장된 강의 파일로 만듭니다. 고친 내용을 넣으려면 먼저 저장하세요.', ['저장하고 만들기', '취소']);
    if (answer || !(await editor.save())) return;
  }
  shell.makeLesson(path);
});
const edit = $('edit');
edit.addEventListener('click', () => {
  editor!.show(!editor!.on);
  edit.setAttribute('aria-pressed', String(editor!.on));
});
$('warnings').addEventListener('click', () => void message(opened!.warnings.map(faultLine).join('\n'), { title: '강의 파일의 경고', kind: 'warning' }));
$('failed').querySelector('button')!.addEventListener('click', () => location.reload());

document.addEventListener('keydown', (event) => {
  // Windows keeps these from the menu
  const menu = !mac && event.ctrlKey && !event.altKey && !event.defaultPrevented ? { s: 'save', z: event.shiftKey ? 'redo' : 'undo', y: 'redo' }[event.key.toLowerCase()] : undefined;
  if (menu) {
    event.preventDefault();
    window.viewerMenu![menu]();
    return;
  }
  const typed = (event.target as Element).closest('input, select, textarea, dialog');
  if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || typed) return;
  if (editor?.key(event.key)) return event.preventDefault();
  if ((event.target as Element).closest('button')) return;
  if (event.key === ' ') toggle();
  else if (/^[1-5]$/.test(event.key) && player?.asking != null) pick(Number(event.key));
  else if (event.key === 'ArrowRight' || event.key === 'PageDown') step(1);
  else if (event.key === 'ArrowLeft' || event.key === 'PageUp') step(-1);
  else return;
  event.preventDefault();
});

// ---------- the window's page ----------

takeDrops();
/** 실행 취소 of the typing in a field, of the editor, or of the pen. */
const undo = (redo: boolean) => () => {
  if ((document.activeElement as HTMLElement | null)?.matches('input:not([type=range]), textarea')) document.execCommand(redo ? 'redo' : 'undo');
  else if (editor?.on) editor.undo(redo);
  else if (redo) ink.redo();
  else ink.undo();
};
/** 문서 닫기, asking about what is not saved first. */
const close = async () => (!editor || (await editor.leave())) && closeDoc();
serveMenu(ink, zoom, bar, { prev: () => step(-1), next: () => step(1), page: (n) => goTo(Number(n) - 1), undo: undo(false), redo: undo(true), save: () => editor?.save(), close });
window.viewerClose = close;
window.viewerLeave = async (asking) => {
  return !editor || (await editor.leave(asking)) ? async () => {} : null;
};
// a scene is to the AI what a page is (src/shell/mcp.ts)
window.hvRead = {
  where: () => ({ page: opened && player ? sceneAt(opened.times, player.now) + 1 : null, pages: opened?.times.length ?? null, kind: '강의 파일(쪽 번호는 장면 번호)' }),
  shown: async () => {
    if (!opened || !player) return '';
    const { text, quiz } = opened.times[sceneAt(opened.times, player.now)].scene;
    return quiz ? [text, quiz.question, ...quiz.choices.map((choice, i) => `${i + 1}. ${choice}`)].join('\n') : text;
  },
  selected: async () => '',
  all: async (from = 1, to = Infinity) => (opened?.lesson?.scenes ?? []).slice(from - 1, to).map(({ id, text }) => `[${id}] ${text}`).join('\n'),
};
let settled = (_: Opened) => {};
window.hvLesson = {
  opened: new Promise((resolve) => (settled = resolve)),
  play(scene, withCaptions) {
    if (withCaptions !== undefined) caption(withCaptions);
    goTo(scene);
    start();
  },
  pause() {
    if (!opened || !player?.playing) return null;
    pause();
    return { scene: opened.times[sceneAt(opened.times, player.now)].scene.id, at_ms: Math.round(player.now) };
  },
  unsaved: () => (editor?.dirty ? path : null),
  asking: () => (player && player.asking !== null ? opened!.times[player.asking].scene.id : null),
};
addEventListener('pagehide', () => opened?.close());
shell.ready(window);

opened = await Opened.at(path);
const name = opened.lesson?.title || path.split(/[\\/]/).at(-1)!;
document.title = name;
$('wait').hidden = true;
if (opened.asks) {
  // only the user's own click lets it, not the AI that opened it, which is told now
  shell.report(window, { name, failed: false, dirty: false });
  settled(opened);
  bar.title(name, '강의 파일 · 실행 허락 전');
  $('asks').querySelector('p')!.textContent = runsText(path);
  $('asks').hidden = false;
  await new Promise((resolve) => $('asks').querySelector('button')!.addEventListener('click', resolve, { once: true }));
  $('asks').hidden = true;
  $('wait').hidden = false;
  opened = await Opened.at(path, true);
  $('wait').hidden = true;
}
if (opened.errors.length) {
  $('failed').hidden = false;
  $('failed').querySelector('ul')!.append(...opened.errors.map((fault) => Object.assign(document.createElement('li'), { textContent: faultLine(fault) })));
  bar.title(name, `강의 파일 · 오류 ${opened.errors.length}건`);
} else {
  const { times, lesson } = opened;
  Object.assign(canvas, { width: lesson!.video.width, height: lesson!.video.height });
  picture = new Picture(opened, false);
  player = new Player(opened);
  picture.picked = null;
  player.onEnd = player.onAsk = show;
  editor = new Editor(
    {
      opened,
      picture,
      now: () => player!.now,
      seek: (t) => {
        player!.seek(t);
        show();
      },
      pause: () => player!.playing && pause(),
      renewed(at, offset) {
        const { start, length } = opened!.times[at];
        list();
        picture!.renew();
        player!.seek(start + Math.max(0, Math.min(offset, length - 1)));
        drawn = '';
        offered = null;
        choices.replaceChildren();
        show();
      },
      changed: (dirty) => shell.report(window, { name, failed: false, dirty }),
      goTo: (to) => location.replace(`?path=${encodeURIComponent(to)}`),
    },
    $('panel'),
    $('marks'),
  );
  list();
  $('stage').hidden = false;
  bar.title(name, `강의 파일 · 장면 ${times.length}개 · 판서는 저장되지 않음`);
  bar.turning();
  fit();
  show();
}
shell.report(window, { name, failed: false, dirty: false });
settled(opened);
