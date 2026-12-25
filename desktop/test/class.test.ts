// A class kept as a lecture (docs/LESSON.md 「수업을 강의로 저장하기」): what of
// it is told, and the scenes, voices and strokes made of that.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { Lines, timesOf, type Line, type Timed } from '../src/class/lines.ts';
import { Clock, lessonOf, notesOf, type Note, type Written } from '../src/class/score.ts';
import { read, timesOf as sceneTimes, totalOf } from '../src/lesson/lesson.ts';

const HEAD = { title: '수업', document: 'slides.pdf' };
const line = (ink: number, t: number, page: number, ms = 400, more: Partial<Written> = {}): Written => ({ t, ink, page, pen: 'pen', color: '#ff3b30', width: 3, points: [[0.1, 0.1, 0], [0.2, 0.2, ms / 2], [0.3, 0.1, ms]], ...more });
type Step = { start_ms: number; duration_ms: number; end_ms?: number; points: number[][] };
type Scene = { id: string; page: number; click?: number; audio: string; steps?: Step[] };

/** The scenes and cuts of `notes`, once the lecture's own check found nothing wrong and its time is all of the sound. */
function made(notes: Note[], total: number, kind: 'pages' | 'slides' = 'pages') {
  const { lesson, cuts } = lessonOf(HEAD, notes, total);
  const { lesson: checked, errors, warnings } = read(lesson, kind);
  assert.deepEqual([errors, warnings], [[], []]);
  const { times, warnings: late } = sceneTimes(checked!.scenes, cuts.map(({ from, to }) => to - from));
  assert.deepEqual(late, []);
  assert.equal(totalOf(times), total);
  // the voices follow one another without a gap
  assert.equal(cuts[0].from, 0);
  cuts.slice(1).forEach(({ from }, i) => assert.equal(from, cuts[i].to));
  return { scenes: (lesson as { scenes: Scene[] }).scenes, cuts: cuts.map(({ from, to }) => [from, to]) };
}

test('a scene for each page and click, with its part of the sound', () => {
  const { scenes, cuts } = made([{ t: 0, page: 1, click: 0 }, { t: 3000.4, page: 1, click: 1 }, { t: 5000, page: 1, click: 1 }, { t: 7000, page: 2, click: 0 }], 9000, 'slides');
  assert.deepEqual(scenes.map(({ id, page, click, audio }) => [id, page, click, audio]), [['s001', 1, undefined, 'audio/s001.wav'], ['s002', 1, 1, 'audio/s002.wav'], ['s003', 2, undefined, 'audio/s003.wav']]);
  assert.deepEqual(cuts, [[0, 3000], [3000, 7000], [7000, 9000]]);
});

test('a page passed by makes no scene, and its sound goes to the next, or the last', () => {
  const places = (...all: [number, number][]) => all.map(([t, page]): Note => ({ t, page, click: 0 }));
  const at = (total: number, ...all: [number, number][]) => {
    const { scenes, cuts } = made(places(...all), total);
    return scenes.map(({ page }, i) => [page, ...cuts[i]]);
  };
  assert.deepEqual(at(9000, [0, 1], [3000, 2], [3200, 3], [3499, 4]), [[1, 0, 3000], [4, 3000, 9000]]);
  assert.deepEqual(at(3400, [0, 1], [3000, 2]), [[1, 0, 3400]]);
  // to the next page and back
  assert.deepEqual(at(9000, [0, 1], [3000, 2], [3300, 1]), [[1, 0, 9000]]);
  assert.deepEqual(at(9000, [0, 1], [3000, 2], [3500, 1]), [[1, 0, 3000], [2, 3000, 3500], [1, 3500, 9000]]);
  assert.deepEqual(at(300, [0, 1], [200, 2]), [[2, 0, 300]]);
});

test('strokes in the time of their scene, and those there already on a page gone back to', () => {
  const { scenes } = made(
    [{ t: 0, page: 1, click: 0 }, line(1, 1000, 1), line(2, 2000, 1), { t: 2600, gone: [2] }, { t: 4000, page: 2, click: 0 }, line(3, 4500, 2), { t: 6000, page: 1, click: 0 }, { t: 7000, gone: [1] }, line(4, 7500, 1)],
    9000,
  );
  const said = scenes.map(({ steps = [] }) => steps.map(({ start_ms, duration_ms, end_ms }) => [start_ms, duration_ms, end_ms]));
  assert.deepEqual(said, [[[1000, 400, undefined], [2000, 400, 2600]], [[500, 400, undefined]], [[0, 0, 1000], [1500, 400, undefined]]]);
  assert.deepEqual(scenes[2].steps![0].points.map(([, , ms]) => ms), [0, 0, 0]);
});

test('a line ends as its page turns or the class does, and one all out of the page is left out', () => {
  const { scenes } = made([{ t: 0, page: 1, click: 0 }, line(1, 2800, 1), { t: 3000, page: 2, click: 0 }, line(2, 4900, 2, 1000), line(3, 3500, 2, 100, { points: [[1.2, 0, 0], [1.3, 0, 100]] })], 5000);
  assert.deepEqual(scenes.map(({ steps }) => steps!.map(({ start_ms, duration_ms, points }) => [start_ms, duration_ms, points.length])), [[[2800, 200, 2]], [[1900, 0, 1]]]);
});

test('a line rubbed out at once keeps an end after its start', () => {
  const { scenes } = made([{ t: 0, page: 1, click: 0 }, line(1, 1000, 1, 0, { points: [[0.5, 0.5, 0]], width: 300 }), { t: 1000.2, gone: [1] }], 5000);
  assert.deepEqual(scenes[0].steps!.map(({ start_ms, end_ms }) => [start_ms, end_ms]), [[1000, 1001]]);
});

test('the time paused is no time of the sound', () => {
  const clock = new Clock();
  assert.deepEqual([clock.ms(50), clock.on(50)], [0, true]);
  clock.go(100);
  clock.pause(1100, 998);
  clock.go(5000);
  assert.deepEqual([600, 1099, 1100, 3000, 5000, 5500].map((at) => [clock.ms(at), clock.on(at)]), [[500, true], [998, true], [998, false], [998, false], [998, true], [1498, true]]);
});

test('the notes of an app cut off in the middle of a line', () => {
  const { head, notes } = notesOf(`${JSON.stringify(HEAD)}\n{"t":0,"page":1,"click":0}\n{"t":900,"in`);
  assert.deepEqual([head, notes], [HEAD, [{ t: 0, page: 1, click: 0 }]]);
});

test('a smoothed line keeps the time of the pen', () => {
  const at = timesOf([[0, 0], [5, 0], [10, 0], [20, 0]], [[0, 0], [10, 0], [10, 0], [20, 0]], [100, 200, 300, 350]);
  assert.deepEqual(at, [100, 150, 300, 350]);
});

const RED = { color: '#ff0000', width: 2 };
const across = (y: number, from = 0, to = 100): Line => ({ ...RED, points: [[from, y], [(from + to) / 2, y], [to, y]] });
function follow(keeps = () => true) {
  const told: (Timed | number[])[] = [];
  const lines = new Lines({ line: (each) => (told.push(each), keeps()), gone: (ids) => void told.push(ids) });
  const write = (page: number, each: Line, before: Line[], at: number[]) => {
    lines.wrote({ ...each, pen: 'highlighter', raw: each.points, at });
    lines.now(page, [...before, each], 900);
  };
  return { lines, write, said: () => told.splice(0).map((each) => (Array.isArray(each) ? each : [each.id, each.pen, ...each.at])) };
}

test('a line is told as it was written, and goes and comes back by eraser and undo', () => {
  const { lines, write, said } = follow();
  const [a, b] = [across(10), across(50)];
  write(1, a, [], [1, 2, 3]);
  write(1, b, [a], [4, 5, 6]);
  assert.deepEqual(said(), [[1, 'highlighter', 1, 2, 3], [2, 'highlighter', 4, 5, 6]]);
  lines.now(1, [b], 20);
  // a file's numbers are rounded
  lines.now(1, [across(10.01), b], 30);
  assert.deepEqual(said(), [[1], [3, 'highlighter', 30, 30, 30]]);
  // only a part rubbed out
  lines.now(1, [across(10.01), across(50, 0, 40), across(50, 60, 100)], 40);
  assert.deepEqual(said(), [[2], [4, 'highlighter', 40, 40, 40], [5, 'highlighter', 40, 40, 40]]);
});

test('lines of the document and those written while paused are never told', () => {
  let keeps = true;
  const { lines, write, said } = follow(() => keeps);
  const [own, paused] = [across(10), across(50)];
  lines.begin(1, [own]);
  lines.now(1, [across(10, 0, 40)], 5);
  lines.now(1, [own], 6);
  assert.deepEqual(said(), []);
  keeps = false;
  write(1, paused, [own], [7, 8, 9]);
  keeps = true;
  said();
  lines.now(1, [own, across(50, 60, 100)], 10);
  lines.now(1, [own], 11);
  lines.now(1, [own, paused], 12);
  assert.deepEqual(said(), []);
});
