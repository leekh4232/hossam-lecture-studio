// 낡은 웹뷰에 없는 함수(old.js)와 그것을 먼저 읽는 화면
import assert from 'node:assert/strict';
import { test } from 'node:test';
import vm from 'node:vm';
import { read } from './assets.mjs';

test('빠진 함수를 채움', () => {
  const context = vm.createContext({ URL: class { constructor(...address) { Object.assign(this, { url: new URL(...address) }); } }, Element: class {} });
  vm.runInContext('delete Array.prototype.at; delete Array.prototype.findLastIndex;', context);
  vm.runInContext(read('old.js'), context);
  const run = (code) => vm.runInContext(code, context);
  assert.equal(run('[1, 2, 3].at(-1)'), 3);
  assert.equal(run('[].at(-1)'), undefined);
  assert.equal(run('[1, 2, 3, 1].findLastIndex((n) => n < 3)'), 3);
  assert.equal(run('[1, 2].findLastIndex((n) => n > 3)'), -1);
  assert.equal(run('URL.canParse("그림.png", "file:///lecture/a.md")'), true);
  assert.equal(run('URL.canParse("그림.png")'), false);
  assert.equal(run('typeof Element.prototype.checkVisibility'), 'function');
  assert.deepEqual([...run('Object.keys([1])')], ['0']);
});

test('있는 함수는 그대로 둠', () => {
  const context = vm.createContext({ URL, Element: class {} });
  const before = vm.runInContext('Array.prototype.findLastIndex', context);
  vm.runInContext(read('old.js'), context);
  assert.equal(vm.runInContext('Array.prototype.findLastIndex', context), before);
});

test('md, ipynb, 수식의 화면은 old.js를 가장 먼저 읽음', () => {
  for (const page of ['page.html', 'quiz.html']) assert.match(/<script[^>]*src="([^"]+)"/.exec(read(page))[1], /^old\.js$/, page);
});
