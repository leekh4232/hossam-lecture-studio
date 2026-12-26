import assert from 'node:assert/strict';
import { test } from 'node:test';
import { load } from './assets.mjs';

const { idOf, indexOfId } = await load('anchor.js');

test('GitHub처럼 빈칸 하나를 - 하나로', () => {
  assert.equal(idOf('개요 & 목표'), '개요--목표');
  assert.equal(idOf(' C++ / Rust '), 'c--rust');
  assert.equal(idOf('1. 시작하기'), '1-시작하기');
  assert.equal(idOf('!?'), 'section');
});

test('두 가지로 적은 링크를 모두 찾음', () => {
  const ids = ['시작', '개요--목표', '개요-목표-1'];
  assert.equal(indexOfId(ids, '개요--목표'), 1);
  assert.equal(indexOfId(ids, '개요-목표'), 1);
  assert.equal(indexOfId(['Intro', 'a-b'], 'A-B'), 1);
  assert.equal(indexOfId(ids, '없음'), -1);
  // 적힌 그대로인 것이 먼저
  assert.equal(indexOfId(['a--b', 'a-b'], 'a-b'), 1);
});
