// 「음성 만들기…」 (docs/VOICE.md 「목소리의 세 가지 길」): whose voice the draft
// gets, with what each still needs and how long it takes, before anything is
// made. One that is not ready leads to 설정 「음성」 and is looked at again after.
import { invoke } from '@tauri-apps/api/core';
import { button, make } from '../lesson/edits.ts';
import { shell } from '../platform/shell.ts';
import { lacksOf } from '../platform/voice-models.ts';
import { minutesOf, type Draft } from './draft.ts';
import { takes } from './speaker.ts';
import { spokenOf, type Computer, type Voiced } from './voice.ts';

/** How many sentences of `draft` the computer has to make in `voice`, and how long that takes. */
async function workOf(path: string, draft: Draft, voice: Computer): Promise<string> {
  const { parts } = await invoke<Voiced>('voice_parts', { path, sentences: spokenOf(draft).flat(), voice });
  const left = draft.scenes.flatMap(({ sentences }) => sentences).filter((_, i) => !parts[i]);
  if (!left.length) return '모든 문장에 음성이 있습니다';
  return `${left.length}문장을 만듭니다. 이 컴퓨터에서 약 ${minutesOf(await takes(left.reduce((sum, { length }) => sum + length, 0)))}`;
}

const WAYS: [way: 'mic' | Computer, name: string][] = [
  ['mic', '직접 녹음'],
  ['own', '내 목소리로 만들기'],
  ['preset', '준비된 목소리로 만들기'],
];

/** Asks whose voice the draft at `path` gets, `last` picked first; null when it is let go of. */
export function askWay(path: string, draft: Draft, last: Computer | null): Promise<'mic' | Computer | null> {
  return new Promise((resolve) => {
    const done = (way: 'mic' | Computer | null) => {
      document.removeEventListener('visibilitychange', look);
      dialog.remove();
      resolve(way);
    };
    const lacks: Partial<Record<Computer, string>> = {};
    const rows = WAYS.map(([way, name]) => {
      const radio = make('input', { type: 'radio', name: 'way', value: way, checked: way === (last ?? 'mic') });
      const note = make('small', { textContent: way === 'mic' ? '화면에 나오는 문장을 하나씩 읽습니다. 받을 것이 없습니다' : '확인하는 중…' });
      return { way, note, row: make('label', {}, radio, make('span', {}, make('b', { textContent: name }), note)) };
    });
    const picked = () => dialog.querySelector<HTMLInputElement>('input:checked')!.value as 'mic' | Computer;
    const go = button('', () => {
      const way = picked();
      if (way !== 'mic' && lacks[way]) shell.openSettings('options.html#sec-voice');
      else done(way);
    });
    const show = () => {
      const way = picked();
      go.textContent = way === 'mic' ? '녹음 준비' : lacks[way] ? '설정 「음성」 열기' : '만들기 시작';
      go.dataset.key = go.textContent;
      go.disabled = way !== 'mic' && lacks[way] === undefined;
    };
    // once more as 환경 설정 closes
    const look = async () => {
      for (const { way, note } of rows) {
        if (way === 'mic') continue;
        lacks[way] = await lacksOf(way);
        note.textContent = lacks[way] || (await workOf(path, draft, way));
      }
      show();
    };
    const dialog = make(
      'dialog',
      { className: 'sheet ways' },
      make('h3', { textContent: '음성을 어떻게 만들까요?' }),
      make('p', { textContent: '한 강의에서 섞어 쓸 수 있습니다. 직접 녹음한 문장은 그 녹음을 쓰고, 나머지만 고른 목소리로 만듭니다.' }),
      ...rows.map(({ row }) => row),
      make('p', { textContent: '음성은 이 컴퓨터 안에서 만들어 강의 폴더에만 저장합니다. 앱이 대본과 목소리를 밖으로 보내지 않습니다.' }),
      make('div', { className: 'acts' }, go, button('취소', () => done(null))),
    );
    dialog.addEventListener('change', show);
    dialog.addEventListener('cancel', () => done(null));
    document.addEventListener('visibilitychange', look);
    document.body.append(dialog);
    dialog.showModal();
    show();
    void look().catch((error) => rows.slice(1).forEach(({ note }) => (note.textContent = String(error))));
  });
}
