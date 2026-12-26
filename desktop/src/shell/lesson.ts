// Lecture files (docs/LESSON.md) as the window's page has them: the video of
// one made, one at a time, whichever tab is shown or closed meanwhile, and
// what the app's MCP asks of them (mcp.ts). The frames are drawn here as the
// player draws them (src/lesson/picture.ts) and handed to the system's encoder
// with the sound (src-tauri/src/lesson/); nothing of the screen is captured.
//
// Nothing here waits by a timer: the web view slows those of a window out of
// sight to one in half a second and more, and not the answers of the app.
import { invoke } from '@tauri-apps/api/core';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { readDraft, type Draft } from '../draft/draft.ts';
import { aboutFaults, aboutOf, aboutText, readAbout } from '../lesson/about.ts';
import type { Finished } from '../lesson/finish.ts';
import { captionsOf, chapterLines, faultLine, sceneAt, srtOf } from '../lesson/lesson.ts';
import { Opened, RATE, runsText } from '../lesson/load.ts';
import { Picture, pictureAt } from '../lesson/picture.ts';
import { plainPath, plainPaths } from '../md/paths.ts';
import { fitting } from '../platform/fitting.ts';

const APP = 'Hossam Lecture Studio';

/** The video being made or made last, as lesson_status tells it. */
type Status = {
  state: 'idle' | 'making' | 'done' | 'failed' | 'cancelled';
  /** The lecture it is of. */
  path?: string;
  title?: string;
  total_ms?: number;
  /** From 0 to 1. */
  progress?: number;
  scene?: string;
  scenes_left?: number;
  video?: string;
  subtitles?: string | null;
  /** The list of chapters for YouTube. */
  chapters?: string | null;
  /** The title and the description for YouTube, and the picture for it. */
  about?: string | null;
  cover?: string | null;
  error?: string;
  took_ms?: number;
};
let status: Status = { state: 'idle' };
/** Whether one is being made, from its check on. */
let busy = false;
let cancelled = false;

export const makingLesson = () => busy;

/** A lecture whose code the user has not let run. */
class Asks extends Error {}
/** What is wrong with a lecture, as an error, or for none nothing. */
function refuse({ errors, asks }: Opened): void {
  if (asks) throw new Asks(errors.map(faultLine).join('\n'));
  if (errors.length) throw new Error(`강의 파일에 오류가 ${errors.length}건 있습니다. 모두 고친 뒤 다시 하세요.\n${errors.map(faultLine).join('\n')}`);
}

/** The sound from sample `from` to `to` of the whole, stereo interleaved. */
async function soundOf(opened: Opened, from: number, to: number): Promise<Float32Array<ArrayBuffer>> {
  const mixed = new Float32Array((to - from) * 2);
  for (const [i, { voice, voice_ms }] of opened.times.entries()) {
    const start = Math.round((voice * RATE) / 1000);
    if (start >= to || start + (voice_ms * RATE) / 1000 <= from) continue;
    const sound = await opened.voice(i);
    if (!sound) continue;
    const [first, last] = [Math.max(from, start), Math.min(to, start + sound.length)];
    for (const side of [0, 1]) {
      const samples = sound.getChannelData(Math.min(side, sound.numberOfChannels - 1));
      for (let at = first; at < last; at++) mixed[(at - from) * 2 + side] = samples[at - start];
    }
  }
  return mixed;
}

/** The draft the lecture at `path` was made of, when it is beside it: for its sources. */
const draftOf = (path: string): Promise<Draft | null> =>
  invoke<ArrayBuffer>('lesson_read', { path, file: 'draft.json' }).then((bytes) => readDraft(JSON.parse(new TextDecoder().decode(bytes))).draft).catch(() => null);

/** The cover until the user takes another: the end of the first scene that shows the document. */
function coverOf({ times }: Opened): number {
  const { start, length } = times.find(({ scene }) => !scene.quiz) ?? times[0];
  return start + length - 1;
}

/** Draws every frame of `opened`, which was of `seal`, and hands them over with the sound, half a second at a time. */
async function write(opened: Opened, captions: boolean, seal: string | null): Promise<Pick<Status, 'video' | 'subtitles' | 'chapters' | 'about' | 'cover'>> {
  const { video, title } = opened.lesson!;
  const { width, height, fps } = video;
  const { frames, times } = opened;
  const name = fitting('', title, await invoke<string>('lesson_folder')) || APP;
  const picture = new Picture(opened, captions);
  const canvas = Object.assign(document.createElement('canvas'), { width, height });
  // its pixels are read at every change
  const context = canvas.getContext('2d', { alpha: false, willReadFrequently: true })!;
  const sampleAt = (frame: number) => Math.round((frame * RATE) / fps);

  await invoke('lesson_make_begin', { name, width, height, fps });
  let last = '';
  let same = 0;
  const repeat = async () => {
    if (same) await invoke('lesson_make_again', { times: same });
    same = 0;
  };
  const piece = Math.ceil(fps / 2);
  for (let first = 0; first < frames; first += piece) {
    const next = Math.min(frames, first + piece);
    await invoke('lesson_make_sound', (await soundOf(opened, sampleAt(first), sampleAt(next))).buffer);
    for (let frame = first; frame < next; frame++) {
      if (cancelled) throw new Error('취소했습니다');
      const t = (frame * 1000) / fps;
      const key = picture.keyAt(t);
      if (key === last) {
        same++;
        continue;
      }
      await repeat();
      await picture.ready(t);
      picture.draw(context, t);
      await invoke('lesson_make_picture', context.getImageData(0, 0, width, height).data.buffer);
      last = key;
    }
    await repeat();
    const at = sceneAt(times, (next * 1000) / fps);
    tell({ progress: next / frames, scene: times[at].scene.id, scenes_left: times.length - 1 - at });
  }
  const srt = srtOf(captionsOf(times));
  await invoke('lesson_make_cover', await pictureAt(opened, coverOf(opened)));
  const about = aboutOf(opened.lesson!, opened.chapters, opened.total, await draftOf(opened.path));
  return invoke('lesson_make_end', { path: opened.path, seal, srt: srt || null, chapters: chapterLines(opened.chapters, opened.total) || null, about: aboutText(about) });
}

/** Makes the video of `opened`, which it lets go of at the end. */
async function make(opened: Opened, captions: boolean, seal: string | null): Promise<void> {
  const began = performance.now();
  status = { state: 'making', path: opened.path, title: opened.lesson!.title, total_ms: Math.round(opened.total), progress: 0, scene: opened.times[0].scene.id, scenes_left: opened.times.length - 1 };
  tell({});
  try {
    const made = await write(opened, captions, seal);
    tell({ state: 'done', progress: 1, ...made });
  } catch (error) {
    await invoke('lesson_make_cancel');
    tell(cancelled ? { state: 'cancelled' } : { state: 'failed', error: error instanceof Error ? error.message : String(error) });
  } finally {
    opened.close();
    busy = false;
    tell({ took_ms: Math.round(performance.now() - began) });
  }
}

/** Checks the lecture at `path` and starts its video, which goes on by itself, `allowed` when the user just let its code run; throws with what is wrong with it. */
async function begin(path: string, captions: boolean, allowed = false): Promise<Opened> {
  if (busy) throw new Error('이미 영상을 만들고 있습니다. 끝나거나 취소한 뒤 다시 하세요');
  busy = true;
  cancelled = false;
  let opened: Opened | undefined;
  // before it is read, so that one changed meanwhile is not taken for what the video shows
  const seal = await invoke<string | null>('finish_seal', { path });
  try {
    opened = await Opened.at(path, allowed);
    refuse(opened);
  } catch (error) {
    opened?.close();
    busy = false;
    throw error;
  }
  void make(opened, captions, seal);
  return opened;
}

export function cancelLesson(): void {
  cancelled = true;
}

/** 「영상 만들기」 of the player: asks whether the subtitles go in the picture, and starts. */
export async function makeLesson(path: string): Promise<void> {
  const captions = await askHow();
  if (captions === null) return;
  const asked = async (error: unknown) => {
    if (!(error instanceof Asks)) throw error;
    if (await ask(runsText(path), { title: '강의의 코드 실행', kind: 'warning', okLabel: '허락하고 만들기', cancelLabel: '취소' })) await begin(path, captions, true);
  };
  await begin(path, captions).catch(asked).catch((error) => message(String(error instanceof Error ? error.message : error), { title: '영상 만들기', kind: 'error' }));
}

async function askHow(): Promise<boolean | null> {
  const folder = await invoke<string>('lesson_folder');
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-pick' });
  dialog.innerHTML = `
    <h3>영상 만들기</h3>
    <p></p>
    <label class="hv-choice"><input type="checkbox"> 자막을 영상 안에 넣기<small>끄면 같은 이름의 SRT 파일로만 저장</small></label>
    <div class="acts"><button type="button" class="btn main" value="start">만들기</button><button type="button" class="btn" value="cancel">취소</button></div>`;
  dialog.querySelector('p')!.textContent = `저장 폴더: ${folder}`;
  document.body.append(dialog);
  return new Promise((resolve) => {
    const done = (captions: boolean | null) => {
      dialog.close();
      dialog.remove();
      resolve(captions);
    };
    dialog.addEventListener('cancel', () => done(null));
    dialog.querySelector('[value=cancel]')!.addEventListener('click', () => done(null));
    dialog.querySelector('[value=start]')!.addEventListener('click', () => done(dialog.querySelector('input')!.checked));
    dialog.showModal();
    dialog.querySelector<HTMLElement>('[value=start]')!.focus();
  });
}

// ---------- how far it is ----------

const panel = Object.assign(document.createElement('div'), { className: 'hv-making', hidden: true });
panel.innerHTML = '<b role="status"></b><span></span><progress max="1"></progress><div class="acts"><button type="button" class="btn main" value="finish">완성본 확인</button><button type="button" class="btn" value="show">폴더에서 보기</button><button type="button" class="btn" value="end"></button></div>';
document.body.append(panel);
const [head, text, bar, look, reveal, end] = ['b', 'span', 'progress', '[value=finish]', '[value=show]', '[value=end]'].map((each) => panel.querySelector(each)!) as [HTMLElement, HTMLElement, HTMLProgressElement, HTMLButtonElement, HTMLButtonElement, HTMLButtonElement];
look.addEventListener('click', () => {
  panel.hidden = true;
  window.hvShell!.finishLesson(status.path!);
});
reveal.addEventListener('click', () => void invoke('rec_reveal', { path: status.video }));
end.addEventListener('click', () => (status.state === 'making' ? cancelLesson() : (panel.hidden = true)));

const HEADS = { idle: '', making: '영상 만드는 중', done: '영상을 저장했습니다', failed: '영상을 만들지 못했습니다', cancelled: '영상 만들기를 취소했습니다' };

/** Keeps how far the video is, and shows it over the tabs. */
function tell(more: Partial<Status>): void {
  status = { ...status, ...more };
  const { state, title, progress = 0, scenes_left, video, error } = status;
  const making = state === 'making';
  panel.hidden = false;
  if (head.textContent !== HEADS[state]) head.textContent = HEADS[state];
  // how far it is changes all along, which is not read out
  text.setAttribute('aria-live', making ? 'off' : 'polite');
  text.textContent = making ? `${title} · ${Math.floor(progress * 100)}% · 남은 장면 ${scenes_left}개` : (video ?? error ?? title ?? '');
  bar.hidden = !making;
  bar.value = progress;
  look.hidden = reveal.hidden = state !== 'done';
  end.textContent = making ? '취소' : '닫기';
}

// ---------- what the app's MCP asks ----------

/** A lecture as the player in a tab has it (src/lesson/entry.ts). */
type Playing = NonNullable<Window['hvLesson']>;
export type LessonAsk = { ask: 'lesson'; what: 'check' | 'play' | 'stop' | 'make' | 'status'; path?: string; scene?: string | number | null; captions?: boolean | null; making?: boolean | null };

function summaryOf(opened: Opened): Record<string, unknown> {
  const { lesson, times, total, chapters, errors, warnings, hints, path } = opened;
  const whole = (ms: number) => Math.round(ms);
  return {
    ok: !errors.length,
    path: plainPath(path),
    title: lesson?.title,
    total_ms: whole(total),
    errors,
    warnings,
    hints,
    chapters: chapters.map((chapter) => ({ ...chapter, start_ms: whole(chapter.start_ms) })),
    voices_to_remake: times.filter(({ scene }) => scene.stale).map(({ scene }) => scene.id),
    scenes: times.map(({ scene, start, length, voice, voice_ms }) => ({ id: scene.id, page: scene.page || undefined, click: scene.click || undefined, quiz: scene.quiz ? true : undefined, start_ms: whole(start), voice_ms: whole(voice), voice_length_ms: whole(voice_ms), length_ms: whole(length) })),
  };
}

/** How the video last made of the lecture at `path` stands, as the user sees it in 「완성본 확인」; undefined without one. */
async function videoOf(path: string): Promise<Record<string, unknown> | undefined> {
  const finished = await invoke<Finished | null>('finish_standing', { path });
  if (!finished) return undefined;
  const { at, made, about, same, wrong, redo, approved, approved_at } = finished;
  return {
    made_at: new Date(at).toISOString(),
    ...plainPaths(made),
    missing: wrong ?? undefined,
    // null where that cannot be told
    of_this_lecture: same,
    approved,
    approval_lifted: approved_at !== null && !approved ? true : undefined,
    about_errors: aboutFaults(readAbout(about)),
    scenes_to_fix: redo,
  };
}

/** Which scene `asked` is, by its id or its number from 1; the first for none. */
function sceneOf({ times }: Opened, asked: string | number | null | undefined): number {
  if (asked === undefined || asked === null) return 0;
  const at = times.findIndex(({ scene }, i) => scene.id === asked || i + 1 === asked);
  if (at < 0) throw new Error(`장면 「${asked}」이(가) 없습니다. 장면: ${times.map(({ scene }) => scene.id).join(', ')}`);
  return at;
}

/** Answers the app's MCP: `show` opens the lecture at a path in a tab, anew, and `all` are the players there are. */
export async function answerLesson({ what, path, scene, captions, making }: LessonAsk, show: (path: string) => Promise<Playing>, all: () => Playing[]): Promise<unknown> {
  if (what === 'status') return { ...status, path: status.path && plainPath(status.path), video: status.video && plainPath(status.video), busy, waiting_for_answer: all().flatMap((each) => each.asking() ?? []) };
  if (what === 'stop') {
    const stopped = all().flatMap((each) => each.pause() ?? []);
    if (making && busy) cancelLesson();
    return { stopped, ...(making ? { cancelled: busy } : {}) };
  }
  if (what === 'make') {
    const opened = await begin(path!, captions === true);
    const unsaved = all().some((each) => each.unsaved() === opened.path);
    return { making: true, ...summaryOf(opened), note: `lesson_status로 진행률과 끝난 파일의 경로를 봅니다${unsaved ? '. 사용자가 앱에서 편집하고 저장하지 않은 내용은 이 영상에 들어가지 않습니다' : ''}` };
  }
  if (what === 'check') {
    const opened = await Opened.at(path!);
    opened.close();
    return { ...summaryOf(opened), video: await videoOf(opened.path) };
  }
  const playing = await show(path!);
  const opened = await playing.opened;
  refuse(opened);
  const at = sceneOf(opened, scene);
  playing.play(at, captions ?? undefined);
  return { playing: true, scene: opened.times[at].scene.id, at_ms: Math.round(opened.times[at].start), total_ms: Math.round(opened.total), warnings: opened.warnings, hints: opened.hints };
}
