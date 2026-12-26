// What is asked before a lecture is made again (docs/VOICE.md): which of the
// scenes that changed both in the draft and in the scene editor become the
// draft's, all in one box, with none picked for the user.
import { button, make } from '../lesson/edits.ts';

/** Asks of each of `scenes`, `gone` for one no longer in the draft; the ids of those that stay as they were edited, null when it is let go of. */
export function askClashes(scenes: { id: string; name: string; gone: boolean }[]): Promise<Set<string> | null> {
  return new Promise((resolve) => {
    const done = (kept: Set<string> | null) => {
      dialog.remove();
      resolve(kept);
    };
    const boxes = scenes.map(({ id, name, gone }, i) => {
      const of = (value: string, label: string) => {
        const radio = make('input', { type: 'radio', name: `clash-${i}`, value });
        radio.dataset.scene = id;
        return make('label', {}, radio, label);
      };
      return make('fieldset', {}, make('legend', { textContent: gone ? `${name} (초안에 없음)` : name }), of('draft', gone ? '강의에서도 없앰' : '초안대로 새로'), of('kept', '편집한 것 그대로'));
    });
    const picked = () => [...dialog.querySelectorAll<HTMLInputElement>('input:checked')];
    const go = button('만들기', () => done(new Set(picked().flatMap(({ value, dataset }) => (value === 'kept' ? [dataset.scene!] : [])))), true);
    const dialog = make(
      'dialog',
      { className: 'sheet clashes' },
      make('h3', { textContent: '초안과 강의에서 모두 바뀐 장면이 있습니다' }),
      make('p', { textContent: `강의를 만든 뒤 초안도 바뀌고 장면 편집에서도 고친 장면이 ${scenes.length}개입니다. 장면마다 하나를 고르세요. 「초안대로 새로」와 「강의에서도 없앰」은 장면 편집에서 고친 것이 없어집니다. 「편집한 것 그대로」는 음성도 전의 것이라 새 대본이 들어가지 않습니다.` }),
      make('div', { className: 'each' }, ...boxes),
      make('div', { className: 'acts' }, go, button('취소', () => done(null))),
    );
    dialog.addEventListener('change', () => (go.disabled = picked().length < scenes.length));
    dialog.addEventListener('cancel', () => done(null));
    document.body.append(dialog);
    dialog.showModal();
  });
}
