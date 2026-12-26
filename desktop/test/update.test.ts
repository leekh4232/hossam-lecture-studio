// What the panel of a new version says (src/shell/update.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { asksOfRecording, updateText } from '../src/shell/update.ts';

test('the panel of an update shows only while it comes down and once it is', () => {
  assert.equal(updateText({ stage: 'looking' }), null);
  assert.equal(updateText({ stage: 'offering' }), null);
  assert.equal(updateText({ stage: 'getting', version: '2.0.0', percent: null }), '새 판 2.0.0을 받는 중');
  assert.equal(updateText({ stage: 'getting', version: '2.0.0', percent: 40 }), '새 판 2.0.0을 받는 중 40%');
  assert.match(updateText({ stage: 'ready', version: '2.0.0' })!, /앱을 끝낼 때 설치/);
});

test('「지금 다시 시작」은 녹화 중이면 먼저 묻는다', () => {
  const phases = ['idle', 'counting', 'recording', 'paused', 'ending'] as const;
  assert.deepEqual(phases.filter(asksOfRecording), ['counting', 'recording', 'paused']);
});
