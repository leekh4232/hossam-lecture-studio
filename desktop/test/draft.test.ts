// A draft of a lecture (docs/DRAFT.md): the lecture it would be, when its
// marks start, and every fault told at once with its scene.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { minutesOf, readDraft, stageOf } from '../src/draft/draft.ts';
import { lettersOf, overlapsOf } from '../src/lesson/looks.ts';
import { faultLine, timesOf, type Kind } from '../src/lesson/lesson.ts';
import type { Rect } from '../upstream/pdf-viewer/src/shared/protocol.ts';

const area = [0.1, 0.1, 0.2, 0.2];
const draftOf = (scenes: unknown, more: object = {}) => ({ format: 'hossam-lecture-draft', version: 1, title: '강의', document: 'a.pdf', about: { topic: '주제' }, scenes, ...more });
const told = (value: unknown, kind?: Kind) => {
  const { errors, warnings } = readDraft(value, kind);
  return { errors: errors.map(faultLine), warnings: warnings.map(faultLine) };
};
/** Has each of `parts` in one of the `lines`, in order. */
function has(lines: string[], parts: string[]): void {
  assert.equal(lines.length, parts.length, lines.join('\n'));
  parts.forEach((part, i) => assert.ok(lines[i].includes(part), `${part}\n${lines.join('\n')}`));
}

test('a draft is the lecture its letters would take', () => {
  const say = ['가'.repeat(37), { say: '에이아이 도구를 씁니다', text: 'AI 도구를 씁니다', sources: ['a'] }];
  const { draft, lesson, errors, warnings } = readDraft(draftOf([{ id: 's1', page: 1, say }], { sources: [{ id: 'a', title: '자료' }] }));
  assert.deepEqual([errors, warnings], [[], []]);
  const [first, second] = draft.scenes[0].sentences;
  assert.deepEqual([first.from, first.length, second.from], [0, 6000, 6000]);
  assert.equal(lesson!.scenes[0].text, `${'가'.repeat(37)} AI 도구를 씁니다`);
  assert.equal(lesson!.scenes[0].duration_ms, Math.round((47 / 370) * 60_000));
  assert.equal(draft.about_ms, 300 + lesson!.scenes[0].duration_ms + 600);
  assert.equal(lettersOf('가 나.\n다'), 4);
  assert.deepEqual([minutesOf(59_400), minutesOf(60_000), minutesOf(303_000)], ['59초', '1분', '5분 3초']);
});

test('a mark starts with its words, those shown first', () => {
  const say = ['가나다라', { say: '에이아이 도구', text: 'AI 도구' }, '도구는 끝'];
  const start = (on: string) => readDraft(draftOf([{ id: 's1', page: 1, say, steps: [{ do: 'box', target: { area }, on }] }]));
  const at = (letters: number) => Math.round((letters / 370) * 60_000);
  assert.equal(start('다라').lesson!.scenes[0].steps[0].start_ms, at(2));
  // half of what shows of the sentence is half of what is said
  assert.equal(start('AI 도구').lesson!.scenes[0].steps[0].start_ms, at(4));
  // only said, not shown
  assert.equal(start('아이 도구').lesson!.scenes[0].steps[0].start_ms, at(6));
  has(start('도구').errors.map(faultLine), ['[s1] 1번째 판서: on의 말 「도구」이(가) 대본에 2번']);
  // not over the end of a sentence
  has(start('다라 AI').errors.map(faultLine), ['한 문장 안에 없습니다']);
});

test('every fault is told, with its scene', () => {
  const { errors, warnings } = told({
    format: 'hossam-lecture',
    version: 2,
    document: 'a.pdf',
    about: { audience: 1, minutes: 0, goals: [''], who: 1 },
    sources: [{ id: 'a' }, { id: 'a', title: 'x', url: 'javascript:alert(1)' }, 1],
    scenes: [
      { id: 's1', page: 0, say: [], audio: 'a.wav', text: 'x', captions: [], audio_text: 'x', duration_ms: 1, mood: 1 },
      { page: 1, say: ['', { say: '말', text: ' ', sources: ['b'], unsure: '' }, { say: '말', extra: 1 }] },
      { id: 's3', page: 1, say: ['말'], steps: [{ do: 'ink' }, { do: 'box', target: { area }, start_ms: 1, end_ms: 2 }, { do: 'wave', target: { area }, on: 1 }] },
    ],
  });
  has(errors, [
    'format이', 'about.topic', 'audience', 'goals', 'minutes', '1번째 근거: title', '2번째 근거: 같은 id', '2번째 근거: url', '3번째 근거', 'version', 'title(강의',
    '[s1] audio', '[s1] text', '[s1] captions', '[s1] audio_text', '[s1] say', '[s1] page',
    '[2번째 장면] 1번째 문장: say', '[2번째 장면] 2번째 문장: text', '[2번째 장면] 2번째 문장: unsure', '[2번째 장면] 2번째 문장: 근거 「b」', '[2번째 장면] id',
    '[s3] 1번째 판서: ink', '[s3] 2번째 판서: start_ms', '[s3] 2번째 판서: end_ms', '[s3] 3번째 판서: on', '[s3] 3번째 판서: do',
  ]);
  has(warnings, ['about의 모르는 필드 「who」', '[s1] 모르는 필드 「duration_ms」', '[s1] 모르는 필드 「mood」', '[2번째 장면] 3번째 문장의 모르는 필드 「extra」']);
});

test('what to look at is warned of', () => {
  const { errors, warnings } = told(
    draftOf([{ id: 's1', page: 1, note: '더 짧게', say: ['가'.repeat(61), { say: '3개의 AI입니다', unsure: '근거 없음' }] }], { about: { topic: '주제', minutes: 5 } }),
  );
  assert.deepEqual(errors, []);
  has(warnings, ['바라는 길이(5분)와 30%', '[s1] 답하지 않은 부탁이 있습니다: 더 짧게', '1번째 문장이 61자', '2번째 문장은 확인이 필요합니다: 근거 없음', '숫자나 영어가 있습니다: 3, AI']);
});

test('one not written yet needs no document, and says how far it is', () => {
  const stage = (value: unknown, approved = false, voiced = false) => {
    const { draft, errors } = readDraft(value);
    return [errors.length, stageOf(draft, errors, approved, voiced)];
  };
  assert.deepEqual(stage(draftOf([], { document: undefined })), [0, '기획']);
  assert.deepEqual(stage(draftOf([{ id: 's1', page: 1, say: ['말'] }], { document: undefined })), [1, '대본 쓰는 중']);
  assert.deepEqual(stage(draftOf([{ id: 's1', page: 1, say: ['말'], note: '부탁' }])), [0, '대본 쓰는 중']);
  assert.deepEqual(stage(draftOf([{ id: 's1', page: 1, say: ['말'], note: ' ' }])), [0, '확인할 수 있음']);
  const written = draftOf([{ id: 's1', page: 1, say: ['말'] }]);
  assert.deepEqual([stage(written, false, true), stage(written, true), stage(written, true, true)], [[0, '확인할 수 있음'], [0, '승인됨'], [0, '음성과 영상']]);
  has(told(draftOf(undefined)).errors, ['scenes']);
});

test('marks seen together on the same place are told of once', () => {
  const box = (id?: string) => ({ do: 'box', target: { area }, ...(id ? { id } : {}) });
  const overlaps = (scenes: unknown[], places: Rect[][]) => {
    const { times } = timesOf(readDraft(draftOf(scenes)).lesson!.scenes, scenes.map(() => 1000), true);
    let i = 0;
    for (const { scene, marks } of times) for (const mark of marks) if (scene.steps.includes(mark.step)) mark.rects = places[i++];
    // one kept is where it was
    for (const { marks } of times.slice(1)) for (const mark of marks) if (!mark.rects.length) mark.rects = places[0];
    return overlapsOf(times).map(faultLine);
  };
  const [here, half, far]: Rect[][] = [[[0, 0, 100, 10]], [[50, 0, 150, 10]], [[0, 50, 9, 59]]];
  const scene = (id: string, steps: unknown[], more = {}) => ({ id, page: 1, say: ['말'], steps, ...more });
  assert.deepEqual(overlaps([scene('s1', [box(), box()])], [here, here]), ['[s1] 1번째 판서와 2번째 판서의 대상이 겹칩니다']);
  assert.deepEqual(overlaps([scene('s1', [box(), box(), box()])], [here, half, far]), []);
  assert.deepEqual(overlaps([scene('s1', [box(), { ...box(), do: 'arrow' }])], [here, here]), []);
  assert.deepEqual(overlaps([scene('s1', [box('a'), { do: 'erase', ids: ['a'] }, box()])], [here, here]), []);
  assert.deepEqual(overlaps([scene('s1', [box()]), scene('s2', [box()], { keep_marks: true })], [here, here]), ['[s2] 앞 장면에서 남긴 판서와 1번째 판서의 대상이 겹칩니다']);
  assert.deepEqual(overlaps([scene('s1', [box()]), scene('s2', [box()])], [here, here]), []);
});

test('the draft the guide shows is a good one', () => {
  const guide = readFileSync(new URL('../src-tauri/src/draft-guide.md', import.meta.url), 'utf8');
  const { errors, warnings } = told(JSON.parse(/```json\n([^]*?)```/.exec(guide)![1]), 'slides');
  assert.deepEqual(errors, []);
  has(warnings, ['바라는 길이', '확인이 필요합니다']);
});
