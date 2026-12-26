// The links of an md: where they go, the paths of their files and the ids of headings.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { idOf, indexOfId } from '../upstream/md-viewer/extension/anchor.js';
import { fileUrl, linkOf, pathOf } from '../src/md/paths.ts';

// under Node os.ts takes the system for Windows
test('a % that is no code stays in the path of a file', () => {
  const beside = (name: string) => pathOf(new URL(name, fileUrl('C:\\강의\\a.md')).href);
  assert.equal(beside('100%.png'), 'C:\\강의\\100%.png');
  assert.equal(beside('100%25.png'), 'C:\\강의\\100%.png');
  assert.equal(beside('%EA%B7%B8%EB%A6%BC 50%.png'), 'C:\\강의\\그림 50%.png');
  // bytes that are no UTF-8
  assert.equal(beside('%FF.png'), 'C:\\강의\\%FF.png');
  assert.equal(pathOf(fileUrl('\\\\?\\UNC\\server\\share\\10% 할인.md')), '\\\\server\\share\\10% 할인.md');
});

test('a link goes to the web or to a file', () => {
  const next = `viewer.html?file=${encodeURIComponent('file:///C:/%EA%B0%95%EC%9D%98/02%20a&b.md')}`;
  assert.deepEqual(linkOf(next), { path: 'C:\\강의\\02 a&b.md' });
  assert.deepEqual(linkOf('file:///C:/a/b.pdf'), { path: 'C:\\a\\b.pdf' });
  for (const web of ['https://hossam.kr/?a=1#b', 'mailto:a@example.com']) assert.deepEqual(linkOf(web), { web });
  for (const none of ['javascript:alert(1)', 'viewer.html?file=javascript:alert(1)', 'ftp://a/b.md', '02.md']) assert.deepEqual(linkOf(none), {}, none);
});

test('a link to a heading as GitHub writes it, or with one - for spaces in a row', () => {
  const ids = ['개요 & 목표', 'C++ 설치', '1. Set Up'].map(idOf);
  assert.deepEqual(ids, ['개요--목표', 'c-설치', '1-set-up']);
  for (const id of ['개요--목표', '개요-목표']) assert.equal(indexOfId(ids, id), 0, id);
  assert.equal(indexOfId(ids, '1-Set-Up'), 2);
  assert.equal(indexOfId(ids, '없음'), -1);
});
