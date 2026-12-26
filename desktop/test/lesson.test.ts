// A lecture file (docs/LESSON.md): every fault told at once with its scene,
// and the times of its scenes, marks and subtitles.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { askedAt, captionsOf, chapterLines, chaptersOf, drawnAt, faultLine, framesOf, read, sceneAt, srtOf, timesOf, totalOf, viewOf, type Kind, type Lesson } from '../src/lesson/lesson.ts';
import { kept } from '../src/lesson/load.ts';
import { strokeAt, type Stroke } from '../src/lesson/stroke.ts';
import { asLame } from '../src/lesson/mp3.ts';

const area = [0.1, 0.1, 0.2, 0.2];
const lesson = (scenes: unknown[], more: object = {}) => ({ format: 'hossam-lecture', version: 1, title: '강의', document: 'a.pdf', scenes, ...more });
const good = (scenes: unknown[], kind?: Kind): Lesson => {
  const { lesson: found, errors } = read(lesson(scenes), kind);
  assert.deepEqual(errors, []);
  return found!;
};

test('the fields left out take their defaults', () => {
  const { video, scenes } = good([{ id: 's1', page: 1, audio: 'a.wav' }]);
  assert.deepEqual(video, { width: 1920, height: 1080, fps: 30, background: '#ffffff' });
  assert.deepEqual([scenes[0].lead_ms, scenes[0].tail_ms, scenes[0].keep_marks, scenes[0].captions], [300, 600, false, null]);
});

test('every fault is told, with its scene', () => {
  const { errors, warnings } = read({
    ...lesson(
      [
        { id: 's1', page: 0, audio: 'a.wav', subtitle: 'x' },
        { id: 's1', page: 1 },
        { page: 1, duration_ms: 10, steps: [{ do: 'circle' }, { do: 'wave', target: { area } }, { do: 'box', target: { area, texts: 1 }, page: 3 }], captions: [{ start_ms: 5, end_ms: 5, text: 'x' }] },
        7,
      ],
      { video: { width: 1921, fps: 0, color: 1 } },
    ),
    version: 2,
    title: ' ',
  });
  const told = errors.map(faultLine);
  for (const part of ['version', 'title', 'width', 'fps', '[s1] page', '[s1] 같은 id', '[s1] audio나', '[3번째 장면] id', '1번째 판서: target', '2번째 판서: do', '3번째 판서: 장면의 쪽', '1번째 자막', '[4번째 장면] 장면은']) {
    assert.ok(told.some((line) => line.includes(part)), `${part}\n${told.join('\n')}`);
  }
  assert.deepEqual(warnings.map(({ scene }) => scene), [null, 's1', '3번째 장면']);
  const pageless = read(lesson([{ id: 'a', duration_ms: 1, steps: [{ do: 'box', target: { area }, page: 3 }] }])).errors.map(faultLine);
  assert.ok(pageless.includes('[a] 1번째 판서: 장면의 쪽(없음)과 다른 쪽(3)에는 그리지 않습니다'), pageless.join('\n'));
  assert.equal(read([]).lesson, null);
  assert.equal(read(lesson([])).lesson, null);
});

test('each kind of document says where a scene is in its own way', () => {
  const at = (id: string, more: object) => ({ id, duration_ms: 100, ...more });
  const slides = good([at('a', { page: 2 }), at('b', { page: 2, click: 1 }), at('c', { page: 2, click: 0 })], 'slides').scenes;
  assert.deepEqual(slides.map(({ page, click }) => [page, click]), [[2, 0], [2, 1], [2, 0]]);
  assert.deepEqual([viewOf(slides[0]) === viewOf(slides[1]), viewOf(slides[0]) === viewOf(slides[2])], [false, true]);

  // a scene that says no place stays where the one before was
  const show = { text: '결론' };
  const flow = good([at('a', {}), at('b', { show }), at('c', {}), at('d', { show: { picture: 1 } })], 'flow').scenes;
  assert.deepEqual(flow.map((scene) => scene.show), [null, show, show, { picture: 1 }]);

  const told = (scene: object, kind: Kind) => {
    const { errors, warnings } = read(lesson([at('s', scene)]), kind);
    return [errors.length, warnings.length];
  };
  assert.deepEqual(told({ page: 1, click: -1 }, 'slides'), [1, 0]);
  assert.deepEqual(told({ click: 1 }, 'slides'), [1, 0]);
  assert.deepEqual(told({ show: 3 }, 'flow'), [1, 0]);
  assert.deepEqual(told({ page: 1, click: 1, steps: [{ do: 'box', target: { area }, page: 4 }] }, 'flow'), [0, 3]);
  assert.deepEqual(told({ page: 1, click: 1, show }, 'pages'), [0, 2]);
});

test('a document that scrolls keeps its marks wherever it goes, each scene with its own', () => {
  const { scenes } = good(
    [
      { id: 'a', duration_ms: 100, steps: [{ do: 'box', target: { area } }] },
      { id: 'b', duration_ms: 100, show: { text: '아래' }, keep_marks: true },
    ],
    'flow',
  );
  const { times, warnings } = timesOf(scenes, [100, 100]);
  assert.deepEqual([times[1].marks.length, warnings.length], [1, 0]);
  assert.notEqual(times[0].marks[0], times[1].marks[0]);
});

test('a scene lasts its voice or its last mark, between lead and tail', () => {
  const { scenes } = good([
    { id: 'a', page: 1, audio: 'a.wav', steps: [{ do: 'box', target: { area }, start_ms: 1000 }, { do: 'circle', target: { area } }] },
    { id: 'b', page: 2, audio: 'b.wav', lead_ms: 0, tail_ms: 100 },
    { id: 'c', page: 2, duration_ms: 500 },
  ]);
  const { times } = timesOf(scenes, [2000, 3000, 500]);
  // the circle begins 300 after the box (1000 long) and takes 900
  assert.deepEqual(times.map(({ start, voice, length }) => [start, voice, length]), [[0, 300, 300 + 3200 + 600], [4100, 4100, 3100], [7200, 7500, 1400]]);
  assert.deepEqual(times[0].marks.map(({ begin, duration }) => [begin, duration]), [[1300, 1000], [2600, 900]]);
  assert.equal(totalOf(times), 8600);
  assert.equal(framesOf(8600, 30), 258);
  assert.equal(framesOf(100, 30), 3);
  assert.equal(framesOf(101, 30), 4);
  assert.deepEqual([0, 4099, 4100, 8600].map((t) => sceneAt(times, t)), [0, 0, 1, 2]);
});

test('marks go when erased, or with their scene unless kept on the same page', () => {
  const box = (id: string, start_ms: number) => ({ do: 'box', id, target: { area }, start_ms, duration_ms: 100 });
  const { scenes } = good([
    { id: 'a', page: 1, duration_ms: 1000, lead_ms: 0, tail_ms: 0, steps: [box('x', 0), box('y', 200), { do: 'erase', ids: ['x', 'z'], start_ms: 500 }] },
    { id: 'b', page: 1, duration_ms: 1000, lead_ms: 0, tail_ms: 0, keep_marks: true, steps: [{ do: 'erase', start_ms: 300 }, box('w', 300)] },
    { id: 'c', page: 2, duration_ms: 1000, keep_marks: true },
  ]);
  const { times, warnings } = timesOf(scenes, [1000, 1000, 1000]);
  const shown = (t: number) => times[sceneAt(times, t)].marks.filter((mark) => drawnAt(mark, t) !== null).map(({ step }) => step.id);
  assert.deepEqual([0, 250, 500, 1000, 1299, 1300, 2000].map(shown), [['x'], ['x', 'y'], ['y'], ['y'], ['y'], ['w'], []]);
  assert.equal(drawnAt(times[0].marks[0], 50), 0.5);
  assert.deepEqual(warnings.map(({ scene }) => scene), ['a', 'c']);
});

test('a mark erased just as its scene ends is not kept', () => {
  const steps = [{ do: 'box', id: 'x', target: { area }, start_ms: 0, duration_ms: 100 }, { ...ink, id: 'y', end_ms: 700 }, { ...ink, id: 'z' }, { do: 'erase', ids: ['x'], start_ms: 700 }];
  const of = (id: string, more = {}) => ({ id, page: 1, audio: `${id}.wav`, lead_ms: 300, tail_ms: 0, ...more });
  const { scenes } = good([of('a'), of('b', { steps }), of('c', { keep_marks: true })]);
  for (const first of [1000, 0.1, 1234.567, 3333.3333]) assert.deepEqual(timesOf(scenes, [first, 700, 500]).times[2].marks.map(({ step }) => step.id), ['z']);
});

test('what begins after the voice is a warning', () => {
  const { scenes } = good([{ id: 'a', page: 1, audio: 'a.wav', steps: [{ do: 'box', target: { area }, start_ms: 1000 }], captions: [{ start_ms: 1200, end_ms: 1300, text: 'x' }] }]);
  assert.equal(timesOf(scenes, [1000]).warnings.length, 2);
  assert.equal(timesOf(scenes, [1201]).warnings.length, 0);
});

test('the subtitles are in the time of the whole', () => {
  const { scenes } = good([
    { id: 'a', page: 1, audio: 'a.wav', text: '첫 장면' },
    { id: 'b', page: 1, audio: 'b.wav', captions: [{ start_ms: 0, end_ms: 500, text: '하나\n\n둘' }, { start_ms: 500, end_ms: 99_999, text: '셋' }] },
    { id: 'c', page: 1, duration_ms: 100 },
  ]);
  const captions = captionsOf(timesOf(scenes, [3_600_000, 1000, 100]).times);
  assert.equal(
    srtOf(captions),
    '1\n00:00:00,300 --> 01:00:00,300\n첫 장면\n\n2\n01:00:01,200 --> 01:00:01,700\n하나\n둘\n\n3\n01:00:01,700 --> 01:00:02,800\n셋\n',
  );
});

const asks = { question: '문제', choices: ['가', '나'], answer: 2 };

test('a scene that asks waits for the answer and shows it, with none of the marks before', () => {
  const box = { do: 'box', target: { area }, start_ms: 0 };
  const { scenes } = good([
    { id: 'a', page: 1, duration_ms: 1000, steps: [box] },
    { id: 'q', page: 1, quiz: asks },
    { id: 'r', page: 1, audio: 'r.wav', lead_ms: 0, tail_ms: 100, quiz: { ...asks, think_ms: 2500, answer_ms: 1000 } },
    { id: 'b', page: 1, duration_ms: 1000, keep_marks: true },
  ]);
  const { times, warnings } = timesOf(scenes, [1000, 0, 2000, 1000]);
  assert.deepEqual(times.map(({ start, length }) => [start, length]), [[0, 1900], [1900, 15_900], [17_800, 5600], [23_400, 1900]]);
  assert.deepEqual([17_800, 19_799, 19_800, 21_300, 22_299, 22_300, 23_399].map((t) => askedAt(times[2], t)), ['question', 'question', 3, 1, 1, 'answer', 'answer']);
  assert.deepEqual(times[3].marks, []);
  assert.deepEqual(warnings.map(faultLine), ['[b] 앞 장면이 멈춤 문제라 keep_marks를 쓰지 않습니다']);
});

test('every fault of a question is told, and what it does not use', () => {
  const told = (quiz: unknown, more: object = {}, kind?: Kind) => {
    const { errors, warnings } = read(lesson([{ id: 'q', page: 1, quiz, ...more }]), kind);
    return [errors, warnings].map((faults) => faults.map(({ message }) => message));
  };
  assert.deepEqual(told(3), [['quiz는 { }로 적어야 합니다'], []]);
  assert.deepEqual(told({ choices: ['가', ' '], answer: 6, explain: 1, think_ms: 999, answer_ms: 120_001, hint: 1 }), [
    [
      'quiz의 question(문제)이 없습니다',
      'quiz의 choices(보기)는 비지 않은 글 2~5개여야 합니다',
      'quiz의 answer는 1에서 보기의 수 사이의 정수여야 합니다',
      'quiz의 explain은 글자여야 합니다',
      'quiz의 think_ms는 1000에서 120000 사이의 수(밀리초)여야 합니다',
      'quiz의 answer_ms는 1000에서 120000 사이의 수(밀리초)여야 합니다',
    ],
    ['quiz의 모르는 필드 「hint」은 쓰지 않습니다'],
  ]);
  assert.equal(told({ ...asks, answer: 3 })[0].length, 1);
  assert.equal(told({ ...asks, choices: ['가'], answer: 5 })[0].length, 1);
  const unused = { steps: 7, show: { nope: 1 }, keep_marks: true };
  assert.deepEqual(told(asks, unused), [[], ['steps', 'show', 'keep_marks'].map((name) => `멈춤 문제 장면에서는 ${name}를 쓰지 않습니다`)]);

  // the scene after stays where the one before the question was
  const show = { text: '결론' };
  const { scenes } = good([{ id: 'a', duration_ms: 1, show }, { id: 'q', quiz: asks, show: { text: '다른 곳' } }, { id: 'b', duration_ms: 1 }], 'flow');
  assert.deepEqual(scenes[2].show, show);
});

test('the chapters start with the first scene, and are told of when YouTube takes them for none', () => {
  const of = (scenes: object[], ms: number) => {
    const { scenes: all } = good(scenes.map((more, i) => ({ id: `s${i}`, page: 1, duration_ms: ms, lead_ms: 0, tail_ms: 0, ...more })));
    const { times } = timesOf(all, all.map(() => ms));
    const { chapters, warnings } = chaptersOf(times, ' 강의\n제목 ');
    return [chapterLines(chapters, totalOf(times)), warnings.map(faultLine)];
  };
  assert.deepEqual(of([{}, {}], 10_000), ['', []]);
  assert.deepEqual(of([{}, { chapter: ' 둘 \r\n 째 ' }, {}, { chapter: '셋  넷' }], 10_999), ['00:00 강의 제목\n00:10 둘 째\n00:32 셋 넷\n', []]);
  assert.deepEqual(of([{ chapter: '하나' }, { chapter: '둘' }], 9999), [
    '00:00 하나\n00:09 둘\n',
    ['챕터가 2개입니다. 유튜브는 3개 이상이어야 챕터로 씁니다', '[s0] 「하나」 챕터가 10초보다 짧습니다. 유튜브가 챕터로 쓰지 않습니다', '[s1] 「둘」 챕터가 10초보다 짧습니다. 유튜브가 챕터로 쓰지 않습니다'],
  ]);
  assert.equal(of([{}, { chapter: '끝' }], 1_799_999)[0], '00:00 강의 제목\n29:59 끝\n');
  assert.equal(of([{}, { chapter: '끝' }], 1_800_000)[0], '0:00:00 강의 제목\n0:30:00 끝\n');
  assert.equal(read(lesson([{ id: 'a', page: 1, duration_ms: 1, chapter: ' ' }])).errors[0].message, 'chapter는 챕터의 제목이어야 합니다');
});

test('a script changed since its voice was made is told of', () => {
  const told = (more: object) => read(lesson([{ id: 'a', page: 1, audio: 'a.wav', ...more }])).warnings.length;
  assert.deepEqual([{}, { text: '가', audio_text: ' 가\n' }, { text: '가', audio_text: '나' }, { audio_text: '나' }, { text: '가', audio_text: '나', audio: undefined, duration_ms: 1 }].map(told), [0, 0, 1, 1, 0]);
  assert.equal(read(lesson([{ id: 'a', page: 1, duration_ms: 1, audio_text: 1 }])).errors[0].message, 'audio_text는 글자여야 합니다');
});

test('the note of an mp3 by ffmpeg is read as one by LAME, and nothing else is touched', () => {
  const file = (name: string, note = 'Info') => Buffer.from(`ID3\xff\xfb${note}${'\x80'.repeat(116)}${name}63.24\x24\x04`, 'latin1');
  const read = (bytes: Buffer) => Buffer.from(asLame(new Uint8Array(bytes).buffer));
  for (const name of ['Lavc', 'Lavf']) for (const note of ['Info', 'Xing']) assert.deepEqual(read(file(name, note)), file('LAME', note));
  for (const other of [file('LAME'), file('Lavc', 'RIFF'), Buffer.from('Lavc'), Buffer.alloc(0)]) assert.deepEqual(read(other), other);
});

const ink = { do: 'ink', pen: 'pen', color: '#ff3b30', width: 3, start_ms: 100, duration_ms: 200, points: [[0.1, 0.2, 0], [0.3, 0.2, 100], [0.3, 0.6, 200]] };

test('every fault of a stroke is told, and what it does not use', () => {
  const told = (more: object, kind?: Kind) => {
    const { errors, warnings } = read(lesson([{ id: 'a', page: 1, duration_ms: 1000, steps: [{ ...ink, ...more }] }]), kind);
    return [errors, warnings].map((faults) => faults.map(({ message }) => message.replace('1번째 판서: ', '')));
  };
  assert.deepEqual(told({}, 'slides'), [[], []]);
  assert.deepEqual(told({}, 'flow')[0], ['ink는 쪽이 있는 문서(PDF, Slidev)에서만 씁니다']);
  const points = 'points는 [가로, 세로, 밀리초]를 하나 이상 적은 목록이어야 합니다';
  const times = 'points의 시각은 0 이상이고 줄지 않으며 duration_ms를 넘지 않아야 합니다';
  const end = 'end_ms는 start_ms보다 크고 start_ms + duration_ms보다 작지 않아야 합니다';
  const wrong: [object, string][] = [
    [{ start_ms: undefined }, 'start_ms는 0 이상의 수(밀리초)여야 합니다'],
    [{ duration_ms: -1 }, 'duration_ms는 0 이상의 수(밀리초)여야 합니다'],
    [{ color: undefined }, 'color는 "#ff3b30"처럼 적어야 합니다'],
    [{ id: '' }, 'id는 글자여야 합니다'],
    [{ pen: 'marker' }, 'pen은 pen이나 highlighter여야 합니다'],
    [{ width: 0 }, 'width는 0보다 크고 100 이하인 수여야 합니다'],
    [{ width: 100.1 }, 'width는 0보다 크고 100 이하인 수여야 합니다'],
    [{ end_ms: 299 }, end],
    [{ start_ms: 0, duration_ms: 0, end_ms: 0, points: [[0, 0, 0]] }, end],
    [{ points: [] }, points],
    [{ points: [[0, 0]] }, points],
    [{ points: [[0, null, 0]] }, points],
    [{ points: [[0, 0, 5], [0, 0, 4]] }, times],
    [{ points: [[0, 0, 201]] }, times],
    [{ points: [[-0.1, 0, 0], [1.1, 0, 0]] }, 'points가 모두 쪽 밖에 있습니다'],
  ];
  for (const [more, message] of wrong) assert.deepEqual(told(more), [[message], []]);
  assert.deepEqual(told({ target: 3, from: {} }), [[], ['ink에서는 target을 쓰지 않습니다', 'ink에서는 from을 쓰지 않습니다']]);
  const box = { do: 'box', target: { area }, pen: 'pen', width: 1, points: [], end_ms: 1 };
  assert.deepEqual(read(lesson([{ id: 'a', page: 1, duration_ms: 1, steps: [box] }])).warnings.map(({ message }) => message), ['pen은', 'width는', 'points는', 'end_ms는'].map((name) => `1번째 판서: ${name} ink에서만 씁니다`));
});

test('a stroke is drawn as it was written, and goes when it was erased', () => {
  const scene = { page: 1, duration_ms: 1000, lead_ms: 100, tail_ms: 0 };
  const { scenes } = good([
    { id: 'a', ...scene, steps: [{ ...ink, id: 'x' }, { ...ink, id: 'y', start_ms: 0, duration_ms: 0, points: [[0.5, 0.5, 0]] }, { ...ink, id: 'z', end_ms: 400 }, { ...ink, id: 'w', end_ms: 900 }, { do: 'erase', ids: ['w'], start_ms: 500 }] },
    { id: 'b', ...scene, keep_marks: true, steps: [{ do: 'erase', ids: ['z'], start_ms: 0 }] },
  ]);
  const { times, warnings } = timesOf(scenes, [1000, 1000]);
  const shown = (t: number) => times[sceneAt(times, t)].marks.filter((mark) => drawnAt(mark, t) !== null).map(({ step }) => step.id);
  assert.deepEqual([0, 200, 499, 500, 600, 1099, 1100].map(shown), [['y'], ['y', 'x', 'z', 'w'], ['y', 'x', 'z', 'w'], ['y', 'x', 'w'], ['y', 'x'], ['y', 'x'], ['y', 'x']]);
  assert.equal(drawnAt(times[1].marks[1], 1100), 1);
  assert.deepEqual(warnings.map(faultLine), ['[b] 1번째 판서: 지울 판서 「z」이(가) 그때 없습니다']);
  assert.deepEqual(strokeAt(ink as Stroke, 0, [100, 50]), [[10, 10]]);
  assert.deepEqual(strokeAt(ink as Stroke, 150, [100, 50]), [[10, 10], [30, 10], [30, 20]]);
  assert.equal(strokeAt(ink as Stroke, 9999, [100, 50]).length, 3);
  assert.deepEqual(strokeAt({ ...ink, points: [[0, 0, 10]] } as Stroke, 5, [100, 50]), []);
});

test('a caption that is none is told of, and the others keep their times', () => {
  const { lesson: found, errors } = read(lesson([{ id: 'a', page: 1, audio: 'a.wav', captions: [null, { start_ms: 0, end_ms: 500, text: '하나' }, { start_ms: 1 }] }, { id: 'a', page: 0 }]));
  assert.equal(errors.filter(({ message }) => message.includes('번째 자막: ')).length, 2);
  // the other faults too
  assert.ok(errors.length > 2);
  assert.deepEqual(found!.scenes[0].captions, [{ start_ms: 0, end_ms: 500, text: '하나' }]);
  assert.doesNotThrow(() => timesOf(found!.scenes, [1000, 0]));
});

test('what could not be read once is read anew the next time', async () => {
  let there = false;
  let read = 0;
  const get = kept(async (name: string) => {
    read++;
    if (!there) throw new Error('gone');
    return name;
  }, (name) => name);
  await assert.rejects(get('a'));
  there = true;
  assert.equal(await get('a'), 'a');
  assert.equal(await get('a'), 'a');
  assert.equal(read, 2);
});
