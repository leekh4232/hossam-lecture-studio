// What goes to YouTube with a video (docs/LESSON.md 「유튜브 자료」).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { readDraft } from '../src/draft/draft.ts';
import { aboutFaults, aboutOf, aboutText, readAbout, uploadHints } from '../src/lesson/about.ts';
import { chaptersOf, read, timesOf, totalOf, type Lesson } from '../src/lesson/lesson.ts';

const scene = (id: string, more: object = {}) => ({ id, page: 1, duration_ms: 20_000, ...more });
const lessonOf = (scenes: object[], more: object = {}): Lesson => read({ format: 'hossam-lecture', version: 1, title: 'List<T> 읽기', document: 'a.pdf', scenes, ...more }).lesson!;
const about = (lesson: Lesson, draft?: unknown) => {
  const { times } = timesOf(lesson.scenes, lesson.scenes.map(({ duration_ms }) => duration_ms));
  return aboutOf(lesson, chaptersOf(times, lesson.title).chapters, totalOf(times), draft ? readDraft(draft).draft : null);
};

test('tells of the chapters and of the sources its scenes name, by letters YouTube takes', () => {
  const sources = [
    { id: 'a', title: '도움말', url: 'https://example.com/a?b=<c>' },
    { id: 'b', title: '책 <1권>' },
    { id: 'c', title: '쓰지 않은 자료', url: 'https://example.com/c' },
    { id: 'd', title: '지운 장면의 자료', url: 'https://example.com/d' },
    { id: 'e', title: '같은 도움말', url: 'https://example.com/a?b=<c>' },
  ];
  const say = (...ids: string[]) => ({ page: 1, say: [{ say: '말', sources: ids }] });
  const draft = { format: 'hossam-draft', version: 1, title: 'x', document: 'a.pdf', sources, scenes: [{ id: 's1', ...say('b') }, { id: 's2', ...say('a', 'b', 'e') }, { id: 'gone', ...say('d') }] };
  const lesson = lessonOf([scene('s1'), scene('s2', { chapter: 'a < b' })]);
  assert.deepEqual(about(lesson, draft), { title: 'List＜T＞ 읽기', description: '00:00 List＜T＞ 읽기\n00:20 a ＜ b\n\n근거 자료\n- 책 ＜1권＞\n- 도움말 https://example.com/a?b=%3Cc%3E' });
  assert.deepEqual(about(lessonOf([scene('s1')])), { title: 'List＜T＞ 읽기', description: '' });
  assert.deepEqual(aboutFaults(about(lesson, draft)), []);
});

test('the file reads back as it was written, and as others write it', () => {
  for (const each of [{ title: '제목', description: '첫 줄\n\n둘째 줄' }, { title: '제목', description: '' }, { title: '', description: '설명' }]) assert.deepEqual(readAbout(aboutText(each)), each);
  assert.deepEqual(readAbout('\uFEFF제목 \r\n설명\r\n둘째\r\n'), { title: '제목', description: '설명\n둘째' });
  assert.deepEqual(readAbout(''), { title: '', description: '' });
});

test('tells what YouTube would refuse', () => {
  assert.deepEqual(aboutFaults({ title: '가'.repeat(100), description: '가'.repeat(5000) }), []);
  assert.deepEqual(aboutFaults({ title: '가'.repeat(101), description: `>${'가'.repeat(5000)}` }), ['제목이 101자입니다. 유튜브는 100자까지 받습니다', '설명이 5,001자입니다. 유튜브는 5,000자까지 받습니다', '설명에 <나 >가 있습니다. 유튜브가 받지 않습니다']);
  assert.deepEqual(aboutFaults({ title: '', description: '' }), ['제목이 비었습니다']);
  const hints = (video: object, total: number) => uploadHints(lessonOf([scene('s1')], { video }), total).length;
  assert.deepEqual([hints({}, 900_000), hints({}, 900_001), hints({ width: 480, height: 480 }, 0)], [0, 1, 2]);
});
