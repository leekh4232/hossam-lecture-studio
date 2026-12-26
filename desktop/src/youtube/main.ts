// The window 「유튜브에 올리기」 (src-tauri/src/youtube/mod.rs): how to make a
// Google project of one's own, and the connection to it. It shows what the app
// tells it only: the client's secret and the tokens are the app's, and never
// come here.
import { Channel, invoke } from '@tauri-apps/api/core';
import { getCurrentWindow } from '@tauri-apps/api/window';

/** A line for the user, and a page to open after it: the name `open_link` takes and the text of its button. */
type Note = { text: string; link: [name: string, text: string] | null };
type Now = { phase: 'idle' | 'login' | 'asking'; stage: 'none' | 'client' | 'connected'; channel: { id: string; title: string } | null; note: Note };

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const call = <T = void>(command: string, args?: Record<string, unknown>) => invoke<T>(`plugin:youtube|${command}`, args);
const close = $<HTMLButtonElement>('close');
const leave = $<HTMLDialogElement>('leave');
let busy = false;

function linkTo(name: string, text: string): HTMLButtonElement {
  const button = Object.assign(document.createElement('button'), { type: 'button', className: 'link', textContent: text });
  button.dataset.link = name;
  return button;
}

/** What to tell while the app waits. */
const WAITS = { idle: '', login: '브라우저에서 로그인을 마치기를 기다리는 중입니다…', asking: '구글에 묻는 중입니다…' };

function show({ phase, stage, channel, note }: Now): void {
  busy = phase !== 'idle';
  $('setup').hidden = stage !== 'none';
  $('login').hidden = stage !== 'client';
  $('connected').hidden = stage !== 'connected';
  $('disconnect').hidden = stage === 'none';
  $('channel').textContent = channel?.title ?? (busy ? '채널을 확인하는 중입니다…' : '채널을 확인하지 못했습니다');
  $('check').hidden = channel !== null;
  for (const id of ['pick', 'pick-again', 'connect', 'check', 'disconnect']) $<HTMLButtonElement>(id).disabled = busy;
  close.textContent = busy ? '멈추기' : '닫기';
  $('note').replaceChildren(WAITS[phase] || note.text, ...(note.link && !busy ? [' ', linkTo(...note.link)] : []));
}

const finish = () => void (busy ? call('stop') : getCurrentWindow().close());

document.addEventListener('click', ({ target }) => {
  const name = (target as HTMLElement).dataset.link;
  if (name) void call('open_link', { name });
});
for (const id of ['pick', 'pick-again']) $(id).addEventListener('click', () => void call('pick_client'));
$('connect').addEventListener('click', () => void call('connect'));
$('check').addEventListener('click', () => void call('check'));
$('disconnect').addEventListener('click', () => leave.showModal());
leave.addEventListener('close', () => {
  const picked = leave.returnValue;
  leave.returnValue = '';
  if (picked === 'disconnect') void call('disconnect');
});
close.addEventListener('click', finish);
// Esc closes the window as it does the app's dialogs, unless it closes the question
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !leave.open) finish();
});

await call('watch', { page: new Channel<Now>(show) });
