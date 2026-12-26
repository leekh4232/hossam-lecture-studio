// The window 「유튜브에 올리기」 (src-tauri/src/youtube/mod.rs): how to make a
// Google project of one's own, the connection to it, and the upload of a lecture. It shows what the app
// tells it only: the client's secret and the tokens are the app's, and never
// come here.
import { Channel, invoke } from '@tauri-apps/api/core';
import { getCurrentWindow } from '@tauri-apps/api/window';

/** A line for the user, and a page to open after it: the name `open_link` takes and the text of its button. */
type Note = { text: string; link: [name: string, text: string] | null };
type Privacy = 'private' | 'unlisted' | 'public';
type YouTubeChannel = { id: string; title: string };
type Lecture = {
  title: string;
  cover: boolean;
  /** The language of the subtitles. */
  subtitles: string | null;
  /** The seal of what is shown; none with `wrong`. */
  files: string | null;
  wrong: string | null;
  /** What was uploaded of it before, to this channel if any was. */
  upload: { channel: YouTubeChannel; privacy: Privacy; part: number; there: boolean; shown: boolean; done: boolean } | null;
};
type Now = {
  phase: 'idle' | 'login' | 'asking' | 'uploading';
  /** `unread` when the store of secrets does not give what it may have. */
  stage: 'none' | 'unread' | 'client' | 'connected';
  channel: YouTubeChannel | null;
  lecture: Lecture | null;
  step: { text: string; part: number | null } | null;
  note: Note;
  /** The upload that the note asks about: whether to go on all the same. */
  asks: string | null;
};
type Wish = { files: string; channel: string; privacy: Privacy; anew: string[]; without: boolean };

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const call = <T = void>(command: string, args?: Record<string, unknown>) => invoke<T>(`plugin:youtube|${command}`, args);
const close = $<HTMLButtonElement>('close');
const leave = $<HTMLDialogElement>('leave');
const sure = $<HTMLDialogElement>('sure');
const privacies = document.querySelectorAll<HTMLInputElement>('[name=privacy]');
let now: Now | null = null;
let busy = false;
/** What was last sent, to send anew once the user says so. */
let wish: Wish | null = null;

function linkTo(name: string, text: string): HTMLButtonElement {
  const button = Object.assign(document.createElement('button'), { type: 'button', className: 'link', textContent: text });
  button.dataset.link = name;
  return button;
}

/** What to tell while the app waits. */
const WAITS = { idle: '', login: '브라우저에서 로그인을 마치기를 기다리는 중입니다…', asking: '구글에 묻는 중입니다…', uploading: '올리는 중입니다…' };
const NAMES: Record<Privacy, string> = { private: '비공개', unlisted: '일부 공개', public: '공개' };
const WHO: Record<Privacy, string> = { private: '', unlisted: '주소를 아는 사람은 누구나 볼 수 있습니다.', public: '누구나 볼 수 있고, 구독자에게 알림이 갈 수 있습니다.' };

/** Asks before something others would see, on `yes` of `text`; true when the user pressed it. */
function agreed(title: string, text: string, yes: string): Promise<boolean> {
  const [head, line, go] = ['h3', 'p', '.main'].map((each) => sure.querySelector(each)!);
  [head.textContent, line.textContent, go.textContent] = [title, text, yes];
  sure.returnValue = '';
  sure.showModal();
  return new Promise((resolve) => sure.addEventListener('close', () => resolve(sure.returnValue === 'go'), { once: true }));
}

/** The upload of the lecture to the channel of the connection. */
const begun = ({ lecture, channel }: Now) => (lecture?.upload && lecture.upload.channel.id === channel?.id ? lecture.upload : null);

/** How the lecture stands to the channel. */
function standingOf(all: Now): string {
  const { lecture } = all;
  const upload = begun(all);
  if (lecture?.wrong) return lecture.wrong;
  if (!upload) return '';
  if (!upload.there) return `앞서 올리다 멈췄습니다(${Math.floor(upload.part * 100)}%). 멈춘 곳부터 이어서 올립니다.`;
  const picked = `고른 공개 상태는 「${NAMES[upload.privacy]}」입니다`;
  if (upload.done) return `이 채널에 올렸습니다. ${picked}. 시청자층과 나머지 설정, 공개 상태를 바꾸는 일은 유튜브 스튜디오에서 하세요.`;
  return `영상은 올렸고 남은 것이 있습니다. ${picked}. ${upload.shown || upload.privacy === 'private' ? '' : '남은 것이 끝날 때까지 비공개로 둡니다. '}영상은 다시 올리지 않습니다.`;
}

function show(all: Now): void {
  const { phase, stage, channel, lecture, step, note } = all;
  const asks = now?.asks ? null : all.asks;
  now = all;
  busy = phase !== 'idle';
  $('setup').hidden = stage !== 'none';
  $('unread').hidden = stage !== 'unread';
  $('login').hidden = stage !== 'client';
  $('connected').hidden = stage !== 'connected';
  $('disconnect').hidden = stage === 'none';
  $('channel').textContent = channel?.title ?? (busy ? '채널을 확인하는 중입니다…' : '채널을 확인하지 못했습니다');
  $('check').hidden = channel !== null;

  // none while the window turns to another lecture: who may see that one is picked anew
  if (!lecture) $('privacy').querySelector<HTMLInputElement>('[value=private]')!.checked = true;
  const upload = begun(all);
  $('upload').hidden = !channel || !lecture;
  $('title').textContent = lecture?.title ?? '';
  $('lecture').hidden = !lecture?.title;
  $('beside').textContent = `표지 ${lecture?.cover ? '있음' : '없음'} · 자막 ${lecture?.subtitles ?? '없음'}`;
  $('standing').textContent = busy ? '' : standingOf(all);
  $('privacy').hidden = $('rules').hidden = !lecture?.files || !!upload?.there;
  $('go').hidden = !lecture?.files || !!upload?.done;
  $('go').textContent = upload?.there ? '남은 것 다시 하기' : upload ? '이어서 올리기…' : '유튜브에 올리기…';
  $('without').hidden = !lecture?.files || !upload?.there || upload.shown || upload.privacy === 'private';
  for (const id of ['pick', 'pick-again', 'connect', 'check', 'read-again', 'disconnect', 'go', 'without', 'privacy']) $<HTMLButtonElement>(id).disabled = busy;

  close.textContent = busy ? '멈추기' : '닫기';
  const bar = $<HTMLProgressElement>('waiting');
  const part = step?.part ?? null;
  bar.hidden = part === null;
  bar.value = part ?? 0;
  const waits = step ? step.text + (part === null ? '' : ` ${Math.floor(part * 100)}%`) : WAITS[phase];
  $('note').replaceChildren(waits || note.text, ...(note.link && !busy ? [' ', linkTo(...note.link)] : []));
  if (asks && wish) void again(wish, asks, note.text);
}

/** Goes on with the upload, once the user has read why it asks about the one `about`. */
async function again(last: Wish, about: string, why: string): Promise<void> {
  if (await agreed('확인이 필요합니다', why, '확인했습니다, 올리기')) send({ ...last, anew: [...last.anew, about] });
}

function send(what: Wish): void {
  wish = what;
  // where it tells how far it is
  document.body.scrollTo(0, 0);
  void call('upload_go', { wish });
}

/** Sends what the window shows; what others could see, once the user has read who. */
async function go(without: boolean): Promise<void> {
  const { lecture, channel } = now!;
  const upload = begun(now!);
  const privacy = upload?.there ? upload.privacy : ([...privacies].find((each) => each.checked)!.value as Privacy);
  const what = { files: lecture!.files!, channel: channel!.id, privacy, anew: [], without };
  if (privacy !== 'private' && !upload?.shown) {
    const missing = without ? '올리지 못한 표지나 자막은 빠진 채로 바뀝니다. ' : '';
    const text = `채널 「${channel!.title}」, 제목 「${lecture!.title}」. ${missing}${WHO[privacy]}`;
    if (!(await agreed(`${NAMES[privacy]}로 ${without ? '바꿀까요' : '올릴까요'}?`, text, `${NAMES[privacy]}로 ${without ? '바꾸기' : '올리기'}`))) return;
  }
  send(what);
}

const finish = () => void (busy ? call('stop') : getCurrentWindow().close());

document.addEventListener('click', ({ target }) => {
  const name = (target as HTMLElement).dataset.link;
  if (name) void call('open_link', { name });
});
for (const id of ['pick', 'pick-again']) $(id).addEventListener('click', () => void call('pick_client'));
$('connect').addEventListener('click', () => void call('connect'));
for (const id of ['check', 'read-again']) $(id).addEventListener('click', () => void call('check'));
$('go').addEventListener('click', () => void go(false));
$('without').addEventListener('click', () => void go(true));
$('disconnect').addEventListener('click', () => leave.showModal());
leave.addEventListener('close', () => {
  const picked = leave.returnValue;
  leave.returnValue = '';
  if (picked === 'disconnect') void call('disconnect');
});
close.addEventListener('click', finish);
// Esc closes the window as it does the app's dialogs, unless it closes the question
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !leave.open && !sure.open) finish();
});

await call('watch', { page: new Channel<Now>(show) });
