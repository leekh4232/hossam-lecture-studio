// The window 「불편한 점 보내기」 (src-tauri/src/feedback/mod.rs): the text of
// an issue for the app's GitHub repository, the code to sign in with, and how
// it went. It shows what the app tells it only: the sign-in, its tokens and
// the sending are the app's, and never come here.
import { Channel, invoke } from '@tauri-apps/api/core';
import { getCurrentWindow } from '@tauri-apps/api/window';

/** A line for the user with a link in it: the name `open_link` takes and its text. */
type Note = { text: string; link: [name: string, text: string] | null; after: string };
type Now = { phase: 'idle' | 'checking' | 'login' | 'posting'; code: string; note: Note; account: 'out' | 'in' | 'memory'; uncertain: boolean; clear: boolean };

const ACCOUNT = { out: 'GitHub 로그인 안 됨 (전송할 때 로그인)', in: 'GitHub 로그인됨', memory: 'GitHub 로그인됨 (앱을 끄면 로그아웃)' };

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const call = <T = void>(command: string, args?: Record<string, unknown>) => invoke<T>(`plugin:feedback|${command}`, args);
const title = $<HTMLInputElement>('title');
const body = $<HTMLTextAreaElement>('body');
const send = $<HTMLButtonElement>('send');
const close = $<HTMLButtonElement>('close');
const signOut = $<HTMLButtonElement>('sign-out');
const again = $<HTMLDialogElement>('again');
let now: Now | null = null;

const text = () => ({ title: title.value, body: body.value });
const openLink = (name: string) => void call('open_link', { name });

function showNote({ text, link, after }: Note): void {
  $('note').replaceChildren(text);
  if (!link) return;
  const [name, label] = link;
  const button = Object.assign(document.createElement('button'), { type: 'button', textContent: label });
  button.addEventListener('click', () => openLink(name));
  $('note').append(button, after);
}

function showSend(): void {
  send.disabled = now?.phase !== 'idle' || !title.value.trim();
}

function show(told: Now): void {
  now = told;
  const busy = told.phase !== 'idle';
  if (told.clear) title.value = body.value = '';
  title.readOnly = body.readOnly = busy;
  $('login').hidden = told.phase !== 'login';
  $('code').textContent = told.code;
  $('account').textContent = ACCOUNT[told.account];
  $('account').title = told.account === 'memory' ? '이 컴퓨터의 자격 증명 저장소를 쓸 수 없어 로그인 정보를 저장하지 않았습니다.' : '';
  signOut.hidden = told.account === 'out';
  signOut.disabled = busy;
  close.textContent = busy ? '취소' : '닫기';
  // nothing stops the registering once it has started
  close.disabled = told.phase === 'posting';
  showNote(told.note);
  showSend();
}

const save = () => call('save', text());

/** Keeps the text as it is written: at once, then no more often than this, as each keeping writes the file whole. */
const KEEP_APART = 300;
let changed = false;
let keeping = false;
async function keep(): Promise<void> {
  changed = true;
  if (keeping) return;
  keeping = true;
  while (changed) {
    changed = false;
    await save();
    await new Promise((done) => setTimeout(done, KEEP_APART));
  }
  keeping = false;
}

async function closeWindow(): Promise<void> {
  await save();
  await getCurrentWindow().close();
}

for (const field of [title, body]) {
  field.addEventListener('input', () => {
    showSend();
    void keep();
  });
}
send.addEventListener('click', () => {
  if (now?.uncertain) again.showModal();
  else void call('send', { ...text(), again: false });
});
again.addEventListener('close', () => {
  const picked = again.returnValue;
  again.returnValue = '';
  if (picked === 'issues') openLink('issues');
  else if (picked === 'send') void call('send', { ...text(), again: true });
  else if (picked === 'clear') void call('clear');
});
close.addEventListener('click', () => void (now?.phase === 'idle' ? closeWindow() : call('cancel')));
signOut.addEventListener('click', () => void call('sign_out'));
$('browser').addEventListener('click', () => openLink('login'));
$('copy').addEventListener('click', async () => {
  await navigator.clipboard.writeText($('code').textContent!);
  showNote({ text: '코드를 복사했습니다. 브라우저에서 로그인을 마치기를 기다리는 중…', link: null, after: '' });
});
// Esc closes the window as it does the app's dialogs, unless it ends a Korean letter or closes the question
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !event.isComposing && !again.open) void closeWindow();
});

const page = new Channel<Now>(show);
const start = await call<{ title: string; body: string; about: string }>('watch', { page });
$('about').textContent = start.about;
title.value = start.title;
body.value = start.body;
showSend();
title.focus();
