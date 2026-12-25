// The player of a lecture file in a tab (docs/LESSON.md 「재생」): the lecture
// given as ?path= is checked, and played on a canvas of the video's size by
// the sound's clock (player.ts), drawn as its video is (picture.ts). Over it
// the pen of the md and HTML viewers, whose lines stay on their page and are
// neither saved nor in the video, and the PDF viewer's toolbar.
import { message } from '@tauri-apps/plugin-dialog';
import { Ink, type Space } from '../ink/ink.ts';
import { serveMenu } from '../ink/page.ts';
import { Bar } from '../ink/toolbar.ts';
import { Zoom } from '../ink/zoom.ts';
import { takeDrops } from '../platform/drop.ts';
import { shell } from '../platform/shell.ts';
import { faultLine, sceneAt } from './lesson.ts';
import { Opened, runsText } from './load.ts';
import { Picture } from './picture.ts';
import { Player } from './player.ts';

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const [view, sheet, canvas] = [$('view'), $('sheet'), $<HTMLCanvasElement>('picture')];
const [play, scenes, slider, captions] = [$('play'), $<HTMLSelectElement>('scenes'), $<HTMLInputElement>('at'), $('captions')];
const path = new URLSearchParams(location.search).get('path')!;

let opened: Opened | null = null;
let picture: Picture | null = null;
let player: Player | null = null;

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
  if (picture.has(t)) {
    const key = picture.keyAt(t);
    if (key !== drawn) picture.draw(canvas.getContext('2d', { alpha: false })!, t);
    drawn = key;
    const { scene } = opened.times[at];
    const on = JSON.stringify([scene.page, scene.show]);
    if (page !== on) {
      page = on;
      ink.draw();
    }
  } else void picture.ready(t).then(show, tell);
  play.textContent = player.playing ? '일시 정지' : '재생';
  if (scenes.selectedIndex !== at) scenes.selectedIndex = at;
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

// ---------- the controls ----------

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
$('make').addEventListener('click', () => {
  pause();
  shell.makeLesson(path);
});
$('warnings').addEventListener('click', () => void message(opened!.warnings.map(faultLine).join('\n'), { title: '강의 파일의 경고', kind: 'warning' }));
$('failed').querySelector('button')!.addEventListener('click', () => location.reload());

document.addEventListener('keydown', (event) => {
  if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || (event.target as Element).closest('input, select, button, dialog')) return;
  if (event.key === ' ') toggle();
  else if (event.key === 'ArrowRight' || event.key === 'PageDown') step(1);
  else if (event.key === 'ArrowLeft' || event.key === 'PageUp') step(-1);
  else return;
  event.preventDefault();
});

// ---------- the window's page ----------

takeDrops();
serveMenu(ink, zoom, bar, { prev: () => step(-1), next: () => step(1), page: (n) => goTo(Number(n) - 1) });
// a scene is to the AI what a page is (src/shell/mcp.ts)
window.hvRead = {
  where: () => ({ page: opened && player ? sceneAt(opened.times, player.now) + 1 : null, pages: opened?.times.length ?? null, kind: '강의 파일(쪽 번호는 장면 번호)' }),
  shown: async () => (opened && player ? opened.times[sceneAt(opened.times, player.now)].scene.text : ''),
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
  const { times, lesson, total, warnings } = opened;
  Object.assign(canvas, { width: lesson!.video.width, height: lesson!.video.height });
  picture = new Picture(opened, false);
  player = new Player(opened);
  player.onEnd = show;
  scenes.append(...times.map(({ scene }, i) => new Option(`${i + 1}. ${scene.id}`)));
  slider.max = String(total);
  $('warnings').hidden = !warnings.length;
  $('warnings').textContent = `경고 ${warnings.length}건`;
  $('stage').hidden = false;
  bar.title(name, `강의 파일 · 장면 ${times.length}개 · 판서는 저장되지 않음`);
  bar.turning();
  fit();
  show();
}
shell.report(window, { name, failed: false, dirty: false });
settled(opened);
