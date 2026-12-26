// The voice of a draft (docs/VOICE.md): which sentence is which, the names of
// the files, and the lecture its sentences' voices are made into.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { readDraft } from '../src/draft/draft.ts';
import { filesOf, lectureOf, spokenOf, type Part } from '../src/draft/voice.ts';
import { read } from '../src/lesson/lesson.ts';
import { AROUND, fitting } from '../src/platform/fitting.ts';

const target = { area: [0.1, 0.1, 0.2, 0.2] };
const draft = {
  format: 'hossam-lecture-draft',
  version: 1,
  title: '강의',
  document: 'a.pdf',
  about: { topic: '주제' },
  mood: 1,
  scenes: [
    { id: 's1', page: 1, note: '부탁', mood: 1, say: ['가나다라', { say: '에이아이 도구', text: 'AI 도구' }, '끝입니다'], steps: [{ do: 'box', target, on: '도구' }, { do: 'box', target }] },
    { id: 'q1', page: 1, say: ['끝입니다'], quiz: { question: '무엇', choices: ['가', '나'], answer: 1 } },
  ],
};
const part = (from: number, to: number): Part => ({ file: 'audio/.parts/x.wav', from, to, wrong: null, heard: null, mic: true });

test('a sentence is told by what is read and how often it was before', () => {
  assert.deepEqual(spokenOf(readDraft(draft).draft), [
    [{ say: '가나다라', nth: 0 }, { say: '에이아이 도구', nth: 0 }, { say: '끝입니다', nth: 0 }],
    [{ say: '끝입니다', nth: 1 }],
  ]);
});

test('the lecture is as long as its voices, and each mark starts with its words', () => {
  const lesson = lectureOf(draft, [[part(100, 1100), part(0, 800), part(50, 550)], [part(0, 700)]], ['audio/s1.wav', 'audio/q1.wav']);
  const { lesson: is, errors, warnings } = read(lesson, 'pages');
  assert.deepEqual([errors, warnings], [[], []]);
  const [first, asks] = is!.scenes;
  assert.deepEqual(first.captions, [
    { start_ms: 0, end_ms: 1350, text: '가나다라' },
    { start_ms: 1350, end_ms: 2500, text: 'AI 도구' },
    { start_ms: 2500, end_ms: 3000, text: '끝입니다' },
  ]);
  // half of what shows of the second
  assert.deepEqual(first.steps.map(({ start_ms }) => start_ms), [1750, undefined]);
  assert.deepEqual([first.audio, first.text, asks.audio], ['audio/s1.wav', '가나다라 AI 도구 끝입니다', 'audio/q1.wav']);
  assert.deepEqual(Object.keys(lesson), ['format', 'version', 'title', 'document', 'scenes']);
  assert.deepEqual(Object.keys((lesson.scenes as object[])[0]), ['id', 'page', 'audio', 'text', 'captions', 'steps', 'audio_text']);
});

test('a voice takes a name both systems have, and never one that is there', () => {
  const tidy = (id: string) => fitting('', id, AROUND);
  assert.deepEqual(filesOf(['s1', 'S1', 'a:b/c', 'CON', '..', '가'], ['s1.wav', 's1-2.wav', '\u1100\u1161.wav'], tidy), ['s1-3', 'S1-4', 'a_b_c', '_CON', 'scene', '가-2'].map((name) => `audio/${name}.wav`));
});
