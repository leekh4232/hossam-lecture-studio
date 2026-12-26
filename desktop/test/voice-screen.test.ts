// The screen a draft's voice is made on as the AI meets it (src/shell/draft.ts),
// and what the computer still needs before it speaks (src/platform/voice-models.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { lacksOf } from '../src/platform/voice-models.ts';
import { answerDraft } from '../src/shell/draft.ts';

type Now = NonNullable<ReturnType<NonNullable<Window['hvSpeaking']>['now']>>;

test('the AI does not open anew a draft whose voice screen the user is at', async () => {
  const ask = async (what: 'open' | 'make', now: Partial<Now> | null, asks = false) => {
    const page = { hvSpeaking: { asks: () => asks, now: () => now && ({ by: 'computer', idle: true, making: null, waits_for_user: false, said: '', ...now }) } } as unknown as Window;
    let opened = false;
    const show = async () => {
      opened = true;
      throw new Error('opened');
    };
    const why = await answerDraft({ ask: 'draft', what, path: '/a/draft.json' }, show, () => page).catch(String);
    return { opened, why: String(why) };
  };
  for (const what of ['open', 'make'] as const) {
    // read by the user, between two sentences too, and a lecture being made
    for (const now of [{ by: 'user', idle: false }, { by: 'user' }, { idle: false }] as const) {
      const { opened, why } = await ask(what, now);
      assert.equal(opened, false);
      assert.match(why, /음성 화면을 열어 두어/);
    }
    assert.match((await ask(what, { idle: false, making: { done: 1, of: 2, left_ms: 3 } })).why, /만드는 중/);
  }
  assert.match((await ask('open', {})).why, /음성 화면을 열어 두어/);
  // one that asks for a microphone, or whether to make the lecture so
  assert.match((await ask('open', null, true)).why, /묻고 있어/);
  assert.match((await ask('make', {}, true)).why, /묻고 있어/);
  // one the computer is done on goes on
  assert.doesNotMatch((await ask('make', {})).why, /음성 화면을 열어 두어/);
});

test('a model got but not yet made into what is used is still to be done', async () => {
  const model = (id: string, ready: boolean, have: number) => ({ id, ready, size: ready ? 0 : 2e9, have, room: 0, keeps: 2e9 });
  const lacks = (...models: object[]) => {
    Object.assign(globalThis, { window: { __TAURI_INTERNALS__: { invoke: async (what: string) => (what === 'voice_models' ? { models } : { lasts: 9 }) } } });
    return lacksOf('own');
  };
  const hear = model('hear', true, 0);
  assert.equal(await lacks(model('own', true, 0), hear), '');
  assert.match(await lacks(model('own', false, 2e9), hear), /받은 모델 마저 바꾸기/);
  assert.match(await lacks(model('own', false, 5e8), hear), /모델 받기\(1\.5GB\)/);
  // another voice's is not asked for
  assert.equal(await lacks(model('own', true, 0), model('preset', false, 0), hear), '');
});
