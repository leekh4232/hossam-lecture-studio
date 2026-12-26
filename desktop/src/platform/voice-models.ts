// 설정 「음성」 (docs/VOICE.md 「모델」): the models of the voices made by the
// computer, each with what it takes before it is got. The getting itself goes
// on in the app (src-tauri/src/speech/models.rs) with this page closed or not.
import { invoke } from '@tauri-apps/api/core';
import { ask } from '@tauri-apps/plugin-dialog';
import type { Computer } from '../draft/voice.ts';
import type { OwnVoice } from './voice-own.ts';

type Going = { models: string[]; step: 'get' | 'check' | 'make'; done: number; size: number };
type Model = { id: string; ready: boolean; size: number; have: number; room: number; keeps: number };
type VoiceModels = { folder: string; free: number | null; going: Going | null; failed: string | null; models: Model[] };

const NAMES: Record<string, [name: string, what: string]> = {
  own: ['내 목소리', 'Qwen3-TTS 1.7B Base · Apache-2.0'],
  preset: ['준비된 목소리', 'Qwen3-TTS 1.7B CustomVoice · Apache-2.0'],
  hear: ['받아쓰기로 확인', 'Whisper large-v3-turbo · MIT · 위의 두 목소리 모두에 필요'],
};

export const gigabytes = (bytes: number): string => (bytes < 1e9 ? `${Math.ceil(bytes / 1e6)}MB` : `${(bytes / 1e9).toFixed(1)}GB`);

export function goingSaid({ step, done, size }: Going): string {
  if (step === 'make') return '받은 모델을 이 컴퓨터에 맞게 바꾸는 중';
  return `${step === 'check' ? '원본과 같은지 확인하는 중' : '받는 중'} · ${gigabytes(size)} 가운데 ${gigabytes(done)}`;
}

function standing({ ready, size, have, room, keeps }: Model): string {
  if (ready) return `받음 · ${gigabytes(keeps)}`;
  const got = have ? ` 가운데 ${gigabytes(have)} 받음` : '';
  return `받는 크기 ${gigabytes(size)}${got} · 필요한 빈 공간 ${gigabytes(room)} · 받은 뒤 ${gigabytes(keeps)}`;
}

/** What is still to be done before the computer speaks in `voice`; empty when nothing is. */
export async function lacksOf(voice: Computer): Promise<string> {
  const [{ models }, { lasts }] = await Promise.all([invoke<VoiceModels>('voice_models'), invoke<OwnVoice>('voice_own')]);
  const absent = models.filter(({ id, ready }) => !ready && (id === voice || id === 'hear'));
  const size = absent.reduce((sum, { size, have }) => sum + size - have, 0);
  // got, but stopped before it was made into what the computer uses
  const toGet = size ? `모델 받기(${gigabytes(size)})` : '받은 모델 마저 바꾸기(「이어받기」)';
  const lacks = [absent.length && toGet, voice === 'own' && lasts === null && '내 목소리 녹음'].filter(Boolean);
  return lacks.length ? `설정 「음성」에서 먼저 할 일: ${lacks.join(', ')}` : '';
}

/** Fills `section`, and follows the getting while there is any. */
export function showVoiceModels(section: HTMLElement): () => Promise<void> {
  section.innerHTML = `<h3>음성</h3>
    <p>강의의 음성을 컴퓨터로 만들 때 쓰는 모델입니다. 직접 녹음만 하면 받지 않아도 됩니다. 쓸 목소리 하나와 「받아쓰기로 확인」이 있어야 합니다. huggingface.co의 정해 둔 버전을 받아 원본과 같은지 확인하고, 받은 뒤에는 인터넷 없이 씁니다. 대본과 목소리는 컴퓨터 밖으로 보내지 않습니다.</p>
    <div class="group-h">모델</div><div class="group"></div>
    <p role="status"></p><p style="user-select:text;word-break:break-all"></p>`;
  const group = section.querySelector('.group')!;
  const [, said, place] = section.querySelectorAll('p');
  let timer = 0;

  const row = (model: Model, going: Going | null): HTMLElement => {
    const made = Object.assign(document.createElement('div'), { className: 'lrow' });
    made.innerHTML = '<span class="l"><small></small><small></small></span><span style="display:flex;gap:6px"></span>';
    const [name, what] = NAMES[model.id];
    const mine = going?.models.includes(model.id) ? going : null;
    const [note, state] = made.querySelectorAll('small');
    made.querySelector('.l')!.prepend(name);
    note.textContent = what;
    state.textContent = mine && !model.ready ? goingSaid(mine) : standing(model);
    if (mine && !model.ready) state.after(Object.assign(document.createElement('progress'), { max: mine.size, value: mine.done, style: 'width:100%' }));
    const button = (label: string, press: () => Promise<unknown>, off = false) => {
      const one = Object.assign(document.createElement('button'), { type: 'button', className: 'btn plain', textContent: label, disabled: off });
      one.setAttribute('aria-label', `${name} ${label}`);
      one.addEventListener('click', () => void press().then(() => show(), (why) => show(String(why))));
      made.lastElementChild!.append(one);
    };
    if (mine && !model.ready) button('취소', () => invoke('voice_models_stop'));
    else {
      if (!model.ready) button(model.have ? '이어받기' : '받기', () => invoke('voice_models_get', { ids: [model.id] }), !!going);
      if (model.ready || model.have) button('지우기', () => drop(model, name), !!going);
    }
    return made;
  };

  const drop = async (model: Model, name: string) => {
    const said = `「${name}」 모델을 지울까요? 다시 쓰려면 ${gigabytes(model.size || model.keeps)}를 새로 받아야 합니다. 이미 만든 음성은 그대로 있습니다.`;
    if (await ask(said, { title: 'Hossam Lecture Studio', kind: 'warning', okLabel: '지우기', cancelLabel: '취소' })) await invoke('voice_models_delete', { id: model.id });
  };

  async function show(why?: string): Promise<void> {
    clearTimeout(timer);
    const now = await invoke<VoiceModels>('voice_models');
    // a press waits for nothing while the rows are made anew each second
    const label = document.activeElement?.getAttribute('aria-label');
    group.replaceChildren(...now.models.map((model) => row(model, now.going)));
    if (label) group.querySelector<HTMLElement>(`[aria-label="${label}"]`)?.focus();
    said.textContent = why ?? now.failed ?? '';
    place.textContent = `저장 위치: ${now.folder}${now.free === null ? '' : ` · 남은 공간 ${gigabytes(now.free)}`}`;
    if (now.going) timer = window.setTimeout(show, 1000);
  }
  return () => show();
}
