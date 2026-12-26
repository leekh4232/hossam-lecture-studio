// Whose a key is: the document's, a button's of the window, or the input method's.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { cancelsCount, staysHere } from '../src/shell/keys.ts';
import { isComposing } from '../upstream/pdf-viewer/src/shared/composing.ts';

/** Where a key is pressed: on a button of a panel, or nowhere in particular. */
const on = (button: boolean) => ({ closest: (selector: string) => (button && selector === 'button' ? {} : null) }) as unknown as Element;

test('a button of a panel keeps the keys that press it, and the document gets the others', () => {
  for (const key of ['Tab', 'Shift', 'Enter', ' ']) {
    assert.ok(staysHere(key, on(true), false), key);
    assert.ok(!staysHere(key, on(false), false), key);
  }
  for (const key of ['PageDown', 'p', 'Escape']) assert.ok(!staysHere(key, on(true), false), key);
});

test('all keys stay in a dialog', () => {
  for (const key of ['a', '가', 'Tab', 'Enter', 'Escape']) assert.ok(staysHere(key, on(false), true), key);
});

test('a key that ends a Korean letter is not for the page, also as WebKit tells of it', () => {
  assert.ok(isComposing({ isComposing: true, keyCode: 27 }));
  assert.ok(isComposing({ isComposing: false, keyCode: 229 }));
  assert.ok(!isComposing({ isComposing: false, keyCode: 27 }));
});

test('Esc cancels the count of a recording whatever the document does with its keys', () => {
  assert.ok(cancelsCount('Escape', 'counting'));
  assert.ok(!cancelsCount('Escape', 'recording'));
  assert.ok(!cancelsCount('r', 'counting'));
});
