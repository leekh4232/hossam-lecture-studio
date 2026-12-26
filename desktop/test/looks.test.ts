// What the app looks for in a lecture on its own (docs/LESSON.md 「자동 점검」).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { faultLine, read, timesOf, type Caption, type Timed } from '../src/lesson/lesson.ts';
import { crossingsOf, cutOf, hiddenOf, looksOf, mistimedOf, smallOf, smallTargetsOf, voicesOf, type Page } from '../src/lesson/looks.ts';
import type { Word } from '../src/lesson/load.ts';
import type { Rect } from '../upstream/pdf-viewer/src/shared/protocol.ts';

const video = { width: 1920, height: 1080, fps: 30, background: '#ffffff' };
const word = (text: string, ...rects: Rect[]): Word => ({ text, rects });
const page = (words: Word[], more: Partial<Page> = {}): Page => ({ size: [960, 540], scale: 2, unit: 1, words, cut: [], ...more });
/** The scenes said, each with a voice of `ms`, their marks on `rects`. */
function timed(scenes: object[], ms: number, rects: Rect[] = []): Timed[] {
  const { lesson, errors } = read({ format: 'hossam-lecture', version: 1, title: '강의', document: 'a.pdf', scenes });
  assert.deepEqual(errors, []);
  const { times } = timesOf(lesson!.scenes, scenes.map(() => ms));
  for (const { marks } of times) for (const mark of marks) mark.rects = rects;
  return times;
}
const box = { do: 'box', target: { text: '표준 편차' } };
const lines = (faults: Parameters<typeof faultLine>[0][]) => faults.map(faultLine);

test('a voice far off what it says is told of, and one as spoken is not', () => {
  const of = (text: string, ms: number) => lines(voicesOf(timed([{ id: 's1', page: 1, audio: 'a.wav', text }], ms)));
  const text = '가'.repeat(20);
  assert.deepEqual([of(text, 2000), of(text, 5000), of('네.', 5000)], [[], [], []]);
  assert.match(of(text, 1000)[0], /짧습니다/);
  assert.match(of(text, 9000)[0], /깁니다/);
  // digits take longer to say than to write
  assert.deepEqual(of('2026년 12월 26일', 6000), []);
  const captions = [{ start_ms: 0, end_ms: 9000, text: '가'.repeat(61) }];
  assert.deepEqual(lines(voicesOf(timed([{ id: 's1', page: 1, audio: 'a.wav', captions }], 9000))), ['[s1] 1번째 자막이 61자로 깁니다(60자 안쪽 권장)']);
});

test('a mark through other words is told of, and one beside them is not', () => {
  const target: Rect = [100, 100, 200, 124];
  const of = (step: object, ...words: Word[]) => lines(crossingsOf(timed([{ id: 's1', page: 1, duration_ms: 1000, steps: [step] }], 1000, [target])[0], page([word('표준', target), ...words])));
  const [under, right, far] = [word('아래', [100, 126, 200, 150]), word('옆', [203, 100, 240, 124]), word('멀리', [400, 400, 500, 424])];
  assert.deepEqual(of(box, far), []);
  // its right side goes down through the word beside it
  assert.deepEqual(of(box, right, far), ['[s1] 1번째 판서가 대상이 아닌 글을 지나갑니다: 「옆」']);
  assert.deepEqual(of({ ...box, do: 'underline' }, under), []);
  assert.deepEqual(of({ ...box, do: 'highlight' }, right, under), []);
});

test('a mark is weighed against the sentence that says its target', () => {
  const said: Caption[] = [{ start_ms: 0, end_ms: 3000, text: '먼저 평균입니다' }, { start_ms: 3000, end_ms: 6000, text: '다음은 표준편차입니다' }, { start_ms: 6000, end_ms: 12_000, text: '끝' }];
  const of = (start_ms: number, step: object = box) => lines(mistimedOf(timed([{ id: 's1', page: 1, duration_ms: 12_000, steps: [{ ...step, start_ms }] }], 12_000)[0], said));
  assert.deepEqual([of(2500), of(4000), of(6500)], [[], [], []]);
  assert.deepEqual(of(1000), ['[s1] 1번째 판서가 대상을 말하는 문장보다 2초 일찍 시작합니다']);
  assert.deepEqual(of(9000), ['[s1] 1번째 판서가 대상을 말하는 문장보다 3초 늦게 시작합니다']);
  // nobody says it as it is written
  assert.deepEqual(of(9000, { do: 'box', target: { text: '분산' } }), []);
});

test('small text is told of by its share of the video', () => {
  const times = timed([{ id: 's1', page: 1, duration_ms: 1000, steps: [box] }], 1000, [[0, 0, 50, 8]]);
  const [tiny, plain] = [word('각주', [0, 0, 50, 8]), word('본문입니다', [0, 20, 90, 44])];
  assert.deepEqual(lines(smallOf(times[0], page([tiny, plain]), video)), []);
  assert.match(lines(smallOf(times[0], page([tiny]), video))[0], /「각주」 1\.5%/);
  assert.match(lines(smallTargetsOf(times[0], page([tiny, plain]), video))[0], /1번째 판서의 대상 글이 작습니다/);
  // a formula may be lower than a line of its size
  const formula = word('$x$', tiny.rects[0]);
  assert.deepEqual(lines([...smallOf(times[0], page([formula]), video), ...smallTargetsOf(times[0], page([formula, plain]), video)]), []);
});

test('what is cut off or under the subtitles is told of once a page', () => {
  const words = [word('안쪽', [10, 10, 60, 34]), word('넘친', [940, 10, 964, 34]), word('바닥', [400, 500, 500, 524])];
  assert.deepEqual(cutOf(words, [960, 540]), ['넘친']);
  const scenes = ['s1', 's2'].map((id) => ({ id, page: 1, duration_ms: 1000, text: '자막' }));
  const times = timed(scenes, 1000);
  const under = () => [700, 960, 1200, 1026] as Rect;
  assert.deepEqual(lines(hiddenOf(times[0], page(words), video, under)), ['[s1] 자막을 영상 안에 넣으면 글을 가립니다: 「바닥」']);
  const shown = page(words, { cut: cutOf(words, [960, 540]) });
  const { warnings, hints } = looksOf(times, [shown, shown], [[], []], video, under);
  assert.deepEqual(lines(warnings), ['[s1] 글이 화면에서 잘립니다: 「넘친」']);
  assert.equal(hints.length, 1);
});
