// The broadcast window's lists and buttons as they are drawn again
// (src/broadcast/keep.ts), what the toolbar says, and the viewer's page
// (src-tauri/broadcast-viewer/index.html) with a browser made up around it.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';
import { fill, pickOf, redraw } from '../src/broadcast/keep.ts';
import { CAST_OFF, castLabel } from '../src/platform/broadcast-state.ts';

const items = (...values: string[]) => values.map((value) => ({ value, text: `모니터 ${value}` }));

test('a list read again keeps what was picked (117)', () => {
  assert.equal(pickOf(items('1', '2'), '2', '1'), '2');
  // the monitor picked is gone (119)
  assert.equal(pickOf(items('1', '3'), '2', '3'), '3');
  assert.equal(pickOf(items('1', '3'), '2'), '1');
  assert.equal(pickOf([], '2'), '');

  Object.assign(globalThis, { Option: function (text: string, value: string) { return { text, value }; } });
  const select = {
    value: '',
    options: [] as { text: string; value: string }[],
    drawn: 0,
    replaceChildren(...options: { text: string; value: string }[]) {
      this.options = options;
      this.value = options[0]?.value ?? '';
      this.drawn++;
    },
  };
  const read = (...values: string[]) => fill(select as unknown as HTMLSelectElement, items(...values), '1');
  assert.equal(read('1', '2'), true);
  select.value = '2';
  assert.equal(read('1', '2'), false);
  assert.equal(select.drawn, 1);
  assert.equal(read('0', '1', '2'), false);
  assert.deepEqual([select.value, select.drawn], ['2', 2]);
  assert.equal(read('0', '1'), true);
  assert.equal(select.value, '1');
});

test('the keyboard stays on its button as the viewers come and go (124)', () => {
  type Button = { dataset: Record<string, string>; focus(): void };
  const page = { activeElement: null as Button | null };
  Object.assign(globalThis, { document: page });
  let buttons: Button[] = [];
  let writes = 0;
  const list = {
    contains: (button: Button | null) => button !== null && buttons.includes(button),
    querySelectorAll: () => buttons,
    set innerHTML(html: string) {
      writes++;
      page.activeElement = null;
      buttons = [...html.matchAll(/\d+/g)].map(([kick]) => {
        const button: Button = { dataset: { kick }, focus: () => (page.activeElement = button) };
        return button;
      });
    },
  };
  const draw = (html: string) => redraw(list as unknown as HTMLElement, html);
  const on = () => page.activeElement?.dataset.kick;
  draw('1 2');
  assert.equal(on(), undefined);
  buttons[1]!.focus();
  draw('1 2');
  assert.equal(writes, 1);
  draw('1 2 3');
  assert.equal(on(), '2');
  draw('1 3');
  assert.equal(on(), '1');
});

test('the toolbar tells of a broadcast without its screen (118)', () => {
  const on = { ...CAST_OFF, stage: 'on' as const };
  assert.equal(castLabel(on), '방송 중 0');
  assert.equal(castLabel({ ...on, lost: true }), '화면 끊김');
});

test("the viewer's page says 일시 정지 again once a shaken connection is back (122)", async () => {
  const page = readFileSync(new URL('../src-tauri/broadcast-viewer/index.html', import.meta.url), 'utf8');
  const script = page.match(/<script>([^]*)<\/script>/)![1]!;
  const elements = new Map<string, Record<string, unknown>>();
  const element = (id: string) => {
    if (!elements.has(id)) elements.set(id, { hidden: true, textContent: '', addEventListener() {}, focus() {} });
    return elements.get(id)!;
  };
  const channel: { onmessage?: (event: { data: string }) => void } = {};
  const connection = {
    connectionState: 'new',
    onconnectionstatechange: () => {},
    localDescription: { sdp: '' },
    addTransceiver: () => ({ receiver: {} }),
    createDataChannel: () => channel,
    createOffer: async () => ({}),
    setLocalDescription: async () => {},
    setRemoteDescription: async () => {},
    close() {},
  };
  vm.runInNewContext(script, {
    document: { getElementById: element },
    location: { search: '?k=key', href: 'http://192.168.0.2:47800/' },
    sessionStorage: { getItem: () => null },
    RTCPeerConnection: function () { return connection; },
    MediaStream: class {},
    URLSearchParams,
    URL,
    addEventListener() {},
    fetch: async () => ({ ok: true, status: 201, headers: { get: () => null }, text: async () => '' }),
  });
  await new Promise((resolve) => setImmediate(resolve));
  const turn = (state: string) => {
    connection.connectionState = state;
    connection.onconnectionstatechange();
    return element('message-layer').hidden ? '' : element('message-title').textContent;
  };
  assert.equal(turn('connected'), '');
  channel.onmessage!({ data: '{"paused":true,"mic":false}' });
  assert.equal(turn('disconnected'), '연결이 끊겼습니다');
  assert.equal(turn('connected'), '일시 정지');
  channel.onmessage!({ data: '{"paused":false,"mic":true}' });
  assert.equal(turn('connected'), '');
});
