// The video made of a lecture, looked at in the lecture's tab (docs/LESSON.md
// 「완성본 확인」): the file itself, what the check of the lecture found, and
// what goes to YouTube with it. The user approves it here and nowhere else, or
// picks the scenes to do again and goes to where that is done. While it shows,
// the files are looked at every moment, as others may write them.
import { convertFileSrc, invoke } from '@tauri-apps/api/core';
import { message } from '@tauri-apps/plugin-dialog';
import { shell } from '../platform/shell.ts';
import { aboutFaults, aboutText, lettersOf, MOST, readAbout, uploadHints } from './about.ts';
import { button, choose, copy, listOf, make, timeOf } from './edits.ts';
import { clock, type Fault } from './lesson.ts';
import type { Opened } from './load.ts';
import { pictureAt } from './picture.ts';

/** How what was made of a lecture stands (src-tauri/src/lesson/finish.rs). */
export type Finished = {
  at: number;
  made: { video: string; subtitles: string | null; chapters: string | null; about: string | null; cover: string | null };
  /** The text of the file `made.about`. */
  about: string;
  /** The seal of all that was made; null with `wrong`. */
  files: string | null;
  wrong: string | null;
  /** Whether the lecture is still what the video was made of; null where that cannot be told. */
  same: boolean | null;
  redo: string[];
  approved_at: number | null;
  approved: boolean;
  draft: string | null;
  video_is: string;
  cover_is: string;
};

export type FinishHost = {
  /** Has the video made anew. */
  make(): void;
  /** Shows scene `at` in the scene editor. */
  edit(at: number): void;
  /** It shows now in place of the lecture. */
  shown(): void;
  /** Whether what is typed could not be written changed (`failed`). */
  changed(): void;
};

/** How often the files are looked at, in milliseconds. */
const LOOK = 1000;

const fail = (title: string) => (error: unknown) => void message(String(error instanceof Error ? error.message : error), { title, kind: 'error' });

export class Finish {
  private readonly box: HTMLElement;
  /** What it takes the place of. */
  private readonly behind: HTMLElement;
  private readonly path: string;
  private readonly opened: Opened;
  private readonly host: FinishHost;
  private finished: Finished | null = null;
  /** The files as they were when they were read, and at the last look. */
  private seen = '';
  private last = '';
  /** The text the file of the title and the description has. */
  private text = '';
  private saving: Promise<void> | null = null;
  /** Whether something was typed since it was last written. */
  private dirty = false;
  /** Whether what is typed could not be written. */
  failed = false;

  private readonly said = make('span', { role: 'status' });
  private readonly again = button('영상 다시 만들기…', () => this.host.make());
  private readonly retry = button('다시 저장', () => this.typed());
  private readonly approval = button('승인…', () => void this.approve().catch(fail('승인하지 못했습니다')));
  private readonly video = make('video', { controls: true, playsInline: true, preload: 'auto' });
  private readonly found = make('div');
  private readonly title = make('input');
  private readonly description = make('textarea', { rows: 12 });
  private readonly counts = [make('span'), make('span')];
  private readonly refused = listOf('errors', []);
  private readonly cover = make('img', { className: 'cover', alt: '표지 그림' });
  private readonly take = button('영상의 지금 화면을 표지로', () => void this.takeCover().catch(fail('표지를 바꾸지 못했습니다')));
  private readonly scenes = make('ol', { className: 'scenes' });

  constructor(box: HTMLElement, behind: HTMLElement, path: string, opened: Opened, host: FinishHost) {
    this.box = box;
    this.behind = behind;
    this.path = path;
    this.opened = opened;
    this.host = host;
    this.approval.className = 'main';
    for (const field of [this.title, this.description]) field.addEventListener('input', () => this.typed());
    const copies = [
      button('제목 복사', () => void copy(copies[0], this.title.value)),
      button('설명 복사', () => void copy(copies[1], this.description.value)),
      button('폴더에서 보기', () => void invoke('rec_reveal', { path: this.finished!.made.video })),
      button('유튜브에 올리기…', () => void this.upload().catch(fail('올리기 창을 열지 못했습니다'))),
    ];
    box.append(
      make('div', { className: 'head' }, button('강의로 돌아가기', () => this.hide()), this.said, this.retry, this.again, this.approval),
      make(
        'div',
        { className: 'watch' },
        this.video,
        make(
          'aside',
          { id: 'made', ariaLabel: '완성본' },
          this.found,
          make('h3', { textContent: '유튜브 자료' }),
          make('label', {}, '제목 ', this.counts[0], this.title),
          make('label', {}, '설명 ', this.counts[1], this.description),
          this.refused,
          make('div', { className: 'row' }, ...copies),
          this.cover,
          make('div', { className: 'row' }, this.take),
          make('h3', { textContent: '장면' }),
          make('p', { textContent: '고칠 장면을 표시해 두고, 음성이나 화면을 고치러 갈 수 있습니다.' }),
          this.scenes,
        ),
      ),
    );
  }

  get on(): boolean {
    return !this.box.hidden;
  }

  /** Shows the video last made of the lecture, if there is one. */
  async show(): Promise<void> {
    await this.read().catch(fail('완성본을 보여 주지 못했습니다'));
    if (!this.finished) return void choose('아직 만든 영상이 없습니다', '「영상 만들기…」로 영상을 만든 뒤에 확인하세요.', ['확인']);
    if (this.on) return;
    this.host.shown();
    this.box.hidden = false;
    this.behind.hidden = true;
    void this.look();
  }

  hide(): void {
    this.pause();
    this.box.hidden = true;
    this.behind.hidden = false;
  }

  pause(): void {
    this.video.pause();
  }

  /** Lets go of what is typed and could not be written once the user says so, `asking` before they are asked; false when they stay. */
  async leave(asking = () => {}): Promise<boolean> {
    await this.saving;
    if (!this.failed) return true;
    asking();
    return !(await choose('제목과 설명을 저장하지 못했습니다', '지금 닫으면 완성본 확인에서 쓴 제목과 설명이 없어집니다.', ['닫기', '계속하기']));
  }

  // ---------- the files ----------

  private readonly glance = () => invoke<string>('finish_glance', { path: this.path });

  /** Takes the files as they are now, and what they say in place of what is typed when `anew`, which what could not be written is not lost by. */
  private async read(anew = !this.saving && !this.failed): Promise<void> {
    // before they are read, so that one changed meanwhile is seen
    const seen = await this.glance().catch(() => '');
    const finished = await invoke<Finished | null>('finish_standing', { path: this.path });
    Object.assign(this, { seen, finished });
    if (!finished) return;
    if (anew && finished.about !== this.text) {
      const { title, description } = readAbout(finished.about);
      Object.assign(this.title, { value: title });
      Object.assign(this.description, { value: description });
      this.text = finished.about;
    }
    this.render();
  }

  /** Reads the files anew once they changed and nobody writes them any more. */
  private async look(): Promise<void> {
    while (this.on) {
      const now = await this.glance().catch(() => '');
      if (now === this.last && now !== this.seen && !this.saving) await this.read().catch(() => {});
      this.last = now;
      await new Promise((resolve) => setTimeout(resolve, LOOK));
    }
  }

  /** What is typed, as the file has it. */
  private get written(): string {
    return aboutText({ title: this.title.value, description: this.description.value });
  }

  private typed(): void {
    // not what was approved, nor what can be until it is read
    Object.assign(this.finished!, { approved: false, files: null });
    this.dirty = true;
    this.fails(false);
    this.render();
    this.saving ??= this.save()
      .catch((error) => {
        this.fails(true);
        this.render();
        fail('저장하지 못했습니다')(error);
      })
      .finally(() => (this.saving = null));
  }

  private fails(on: boolean): void {
    if (this.failed === on) return;
    this.failed = on;
    this.host.changed();
  }

  private async save(): Promise<void> {
    while (this.dirty) {
      this.dirty = false;
      const text = this.written;
      if (text !== this.text && !(await invoke<boolean>('finish_write', { path: this.path, was: this.text, text }))) {
        await this.read(true);
        return void choose('제목과 설명을 다시 읽었습니다', '다른 프로그램이 유튜브 자료를 고쳐, 방금 쓴 글은 저장하지 않았습니다.', ['확인']);
      }
      this.text = text;
      if (!this.dirty) await this.read();
    }
  }

  private async takeCover(): Promise<void> {
    const at = Math.min(this.video.currentTime * 1000, this.opened.total - 1);
    await invoke('finish_cover', await pictureAt(this.opened, at), { headers: { path: encodeURIComponent(this.path) } });
    await this.read();
  }

  private async approve(): Promise<void> {
    await this.saving;
    const { files } = this.finished!;
    const { warnings, hints, total } = this.opened;
    const rest = [warnings.length && `경고 ${warnings.length}건`, hints.length && `살펴볼 것 ${hints.length}건`].filter(Boolean).join(', ');
    const answer = await choose('이 영상을 승인할까요?', `길이는 ${clock(total)}입니다. ${rest ? `${rest}이 남아 있습니다. ` : ''}승인한 뒤에 영상이나 유튜브 자료, 강의가 바뀌면 다시 확인해야 합니다.`, ['승인', '취소']);
    if (answer) return;
    const kept = await invoke<boolean>('finish_approve', { path: this.path, files });
    await this.read();
    if (!kept) await choose('승인하지 않았습니다', '그 사이에 영상이나 자료, 강의가 바뀌었습니다. 다시 읽은 내용을 확인한 뒤 승인하세요.', ['확인']);
  }

  /** Opens the window where the user uploads it, which reads the files itself. */
  private async upload(): Promise<void> {
    await this.saving;
    const other = await invoke<string | null>('youtube_show', { path: this.path });
    if (other !== null) await choose('다른 강의를 올리는 중입니다', `「${other}」을(를) 유튜브에 올리고 있습니다. 다 올라가거나 멈춘 뒤에 이 강의를 올리세요.`, ['확인']);
  }

  // ---------- the screen ----------

  /** What there is to do before it is approved, or that it is. */
  private stateOf({ wrong, same, redo, approved, approved_at, files }: Finished, faults: string[]): string {
    if (this.failed) return '제목과 설명을 저장하지 못했습니다';
    if (wrong) return `${wrong}. 영상을 다시 만드세요`;
    if (same === false) return '영상을 만든 뒤 강의가 바뀌었습니다. 영상을 다시 만드세요';
    if (same === null) return '영상을 만드는 동안 강의가 바뀌었거나, 강의 폴더가 너무 커서 견줄 수 없습니다. 강의에 쓰는 파일만 두고 영상을 다시 만드세요';
    if (faults.length) return '유튜브가 받지 않는 글이 있습니다. 고친 뒤 승인하세요';
    if (redo.length) return `고칠 장면 ${redo.length}개를 표시했습니다`;
    if (!files) return '저장하는 중입니다…';
    if (approved) return `${timeOf(approved_at!)}에 승인했습니다`;
    return approved_at ? '승인한 뒤 영상이나 자료가 바뀌었습니다. 다시 확인하고 승인하세요' : '영상을 끝까지 보고 승인하세요';
  }

  private render(): void {
    const { opened, finished } = this;
    if (!finished) return;
    const about = readAbout(this.written);
    const faults = aboutFaults(about);
    const { made, same, redo, approved, files, video_is, cover_is } = finished;
    this.said.textContent = this.stateOf(finished, faults);
    this.again.hidden = same === true && !finished.wrong;
    this.retry.hidden = !this.failed;
    this.approval.hidden = approved;
    this.approval.disabled = this.failed || !same || !files || faults.length > 0 || redo.length > 0;

    const show = (el: HTMLVideoElement | HTMLImageElement, file: string, state: string) => {
      const src = `${convertFileSrc(file)}?${encodeURIComponent(state)}`;
      if (el.src !== src) el.src = src;
    };
    show(this.video, made.video, `${finished.at} ${video_is}`);
    if (made.cover) show(this.cover, made.cover, cover_is);
    // drawn of the lecture, which is no longer what the video shows
    this.take.disabled = !same;

    this.counts.forEach((el, i) => (el.textContent = `(${lettersOf([about.title, about.description][i].length)}/${lettersOf([MOST.title, MOST.description][i])}자)`));
    this.refused.replaceChildren(...listOf('', faults).children);
    const lists: [string, Fault[]][] = [['경고', opened.warnings], ['살펴볼 것', [...opened.hints, ...uploadHints(opened.lesson!, opened.total)]]];
    this.found.replaceChildren(
      ...lists.flatMap(([name, list]) => (list.length ? [make('h3', { textContent: `${name} ${list.length}건` }), make('ol', {}, ...list.map((fault) => make('li', {}, this.faultOf(fault))))] : [])),
    );
    if (!this.found.childElementCount) this.found.append(make('h3', { textContent: '경고 없음' }));
    this.scenes.replaceChildren(...opened.times.map((_, at) => this.sceneOf(at)));
  }

  /** Goes to the start of scene `at`. */
  private goTo(at: number): void {
    // just past it, as the frame before it may still show there
    this.video.currentTime = this.opened.times[at].start / 1000 + 0.01;
  }

  private faultOf({ scene, message: said }: Fault): HTMLElement {
    const at = this.opened.times.findIndex((timed) => timed.scene.id === scene);
    return button(at < 0 ? said : `${at + 1}. ${said}`, () => this.goTo(at), at < 0);
  }

  private sceneOf(at: number): HTMLElement {
    const { scene, start } = this.opened.times[at];
    const { redo, draft } = this.finished!;
    const marked = redo.includes(scene.id);
    const check = make('input', { type: 'checkbox', checked: marked });
    check.dataset.key = `redo-${scene.id}`;
    check.addEventListener('change', () => {
      const others = redo.filter((id) => id !== scene.id);
      void invoke('finish_redo', { path: this.path, redo: check.checked ? [...others, scene.id] : others })
        .then(() => this.read())
        .catch(fail('표시하지 못했습니다'));
    });
    const ways = [
      ...(draft ? [button('음성으로', () => shell.voiceAgain(draft, scene.id))] : []),
      button('편집으로', () => {
        this.hide();
        this.host.edit(at);
      }),
    ];
    const go = button(`${at + 1}. ${scene.chapter ?? scene.id} · ${clock(start)}`, () => this.goTo(at));
    // its name changes as the lecture is checked
    go.dataset.key = `scene-${scene.id}`;
    const line = make('div', { className: 'line' }, go, make('label', { className: 'check' }, check, '고칠 장면'));
    return make('li', {}, line, ...(marked ? [make('div', { className: 'row' }, ...ways)] : []));
  }
}
