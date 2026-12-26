// What the extension's options page (upstream options.ts) has of Chrome, and
// what the app adds to it and leaves out (DESIGN 「설정」): 「화면 모양」 first
// and 「창과 탭」, kept by the app as `app`; 처음 읽기 테마 and 처음 확대 with 「처음 열 때」;
// the app's own 정보. How PDFs open from the browser is the extension's, so
// those switches are not shown. It shows in a panel of the window's page
// (src/shell/), which Esc closes.
import { invoke } from '@tauri-apps/api/core';
import { loadSettings, saveSetting, type Settings } from '../../upstream/pdf-viewer/src/shared/settings.ts';
import { byId, isOn, setOn } from '../../upstream/pdf-viewer/src/viewer/dom.ts';
import { followMcp, setMcp, type McpState } from './mcp-switch.ts';
import { keepApp, LOOKS, readApp, type Look } from './app-settings.ts';
import { dbfs, meterWidth, type Levels, type RecInfo, type Unheard } from './record-state.ts';
import { shell } from './shell.ts';
import { showVoiceModels } from './voice-models.ts';
import { showOwnVoice } from './voice-own.ts';
import { isComposing } from '../../upstream/pdf-viewer/src/shared/composing.ts';
import { plainPath } from '../md/paths.ts';

declare const HV_VERSION: string;

const listening = { addListener: () => {} };
(window as unknown as { chrome: unknown }).chrome = {
  runtime: { getManifest: () => ({ version: HV_VERSION }) },
  extension: { isAllowedFileSchemeAccess: async () => true },
  permissions: { contains: async () => false, request: async () => false, remove: async () => true, onAdded: listening, onRemoved: listening },
};

const hide = (element: Element | null) => element && ((element as HTMLElement).hidden = true);
// the notes under the rows of 「녹화」 have the rows' padding, not the card's edge
document.head.append(Object.assign(document.createElement('style'), { textContent: '.tb,.about-meta{display:none!important}#sec-record .group>p{margin:0;padding:8px 12px}#sec-voice .l small{display:block}' }));

// ---------- 처음 열 때 ----------

for (const id of ['file-redirect', 'web-auto']) {
  const group = byId(id).closest('.group')!;
  hide(group.previousElementSibling);
  hide(group);
}
const openTab = document.querySelector('[aria-controls=sec-open]')!;
openTab.lastChild!.textContent = '처음 열 때';
document.querySelector('#sec-open h3')!.textContent = '처음 열 때';

/** A row with a list of `choices` ([value, label]). */
function listRow(label: string, choices: [string | number, string][], small = ''): [HTMLElement, HTMLSelectElement] {
  const row = Object.assign(document.createElement('div'), { className: 'lrow' });
  row.innerHTML = `<span class="l"></span><label class="pick plain"><select></select><svg class="ic sm" aria-hidden="true"><use href="#i-down"/></svg></label>`;
  const name = row.querySelector('.l')!;
  name.textContent = label;
  if (small) name.append(Object.assign(document.createElement('small'), { textContent: small }));
  const select = row.querySelector('select')!;
  select.setAttribute('aria-label', label);
  select.append(...choices.map(([value, text]) => new Option(text, String(value))));
  return [row, select];
}

/** A row with a switch. */
function switchRow(label: string, small: string): [HTMLElement, HTMLButtonElement] {
  const row = Object.assign(document.createElement('div'), { className: 'lrow' });
  row.innerHTML = `<span class="l"></span><button type="button" class="tog" role="switch"></button>`;
  row.querySelector('.l')!.append(label, Object.assign(document.createElement('small'), { textContent: small }));
  const button = row.querySelector('button')!;
  button.setAttribute('aria-label', label);
  return [row, button];
}

const settings = await loadSettings();
const [themeRow, theme] = listRow('읽기 테마', [['light', '밝게'], ['sepia', '세피아'], ['dark', '어둡게']]);
const [zoomRow, zoom] = listRow('확대', [['width', '폭 맞춤'], ['page', '쪽 맞춤'], ['actual', '실제 크기']], '전에 보던 자리가 있는 문서는 그 자리와 확대로 엽니다');
theme.value = settings.theme;
zoom.value = settings.zoom;
theme.addEventListener('change', () => void saveSetting('theme', theme.value as Settings['theme']));
zoom.addEventListener('change', () => void saveSetting('zoom', zoom.value as Settings['zoom']));
byId('layout').closest('.group')!.append(themeRow, zoomRow);

// ---------- 창과 탭 ----------

const app = await readApp();
const range = (from: number, to: number): [number, string][] => Array.from({ length: to - from + 1 }, (_, i) => [from + i, `${from + i}개`]);

const [tabsRow, tabsOn] = switchRow('탭 사용', '켜면 문서를 한 창의 탭으로 엽니다. 끄면 보고 있는 문서 대신 엽니다');
const [maxRow, maxTabs] = listRow('최대 탭 수', range(2, 10), '탭을 쓸 때 한 창에 여는 문서 수');
const [placeRow, place] = switchRow('창 크기와 자리 기억', '끄면 1280×860 크기로 화면 가운데에 엽니다');
const [recentRow, recentCount] = listRow('최근 문서 개수', range(0, 20), '0개이면 최근 문서를 남기지 않습니다');
setOn(tabsOn, app.tabs === true);
maxTabs.value = String(app.maxTabs);
setOn(place, app.rememberWindow !== false);
recentCount.value = String(app.recentCount);
for (const [button, id] of [[tabsOn, 'tabs'], [place, 'rememberWindow']] as const) {
  button.addEventListener('click', () => {
    setOn(button, !isOn(button));
    void keepApp(id, isOn(button));
  });
}
for (const [select, id] of [[maxTabs, 'maxTabs'], [recentCount, 'recentCount']] as const) select.addEventListener('change', () => void keepApp(id, Number(select.value)));

const section = Object.assign(document.createElement('section'), { id: 'sec-window' });
section.setAttribute('role', 'tabpanel');
section.innerHTML = '<h3>창과 탭</h3><div class="group"></div><p>탭 설정은 다음에 여는 문서부터 씁니다. 이미 열린 탭은 그대로 둡니다.</p><div class="group-h">창</div><div class="group"></div><div class="group-h">최근 문서</div><div class="group"></div>';
const [tabGroup, windowGroup, recentGroup] = section.querySelectorAll('.group');
tabGroup.append(tabsRow, maxRow);
windowGroup.append(placeRow);
recentGroup.append(recentRow);

// The folders whose decks the user let run in a tab (src-tauri/src/slidev.rs).
const leaveGroup = Object.assign(document.createElement('div'), { className: 'group' });
function showLeaves(folders: string[]): void {
  leaveGroup.replaceChildren(
    ...folders.map((folder) => {
      const row = Object.assign(document.createElement('div'), { className: 'lrow' });
      row.innerHTML = '<span class="l" style="user-select:text;word-break:break-all"></span><button type="button" class="btn plain">지우기</button>';
      row.querySelector('.l')!.textContent = plainPath(folder);
      const button = row.querySelector('button')!;
      button.setAttribute('aria-label', `${plainPath(folder)} 허락 지우기`);
      button.addEventListener('click', async () => {
        // read again, as a tab may have added one since
        const left = (await readApp()).slidevFolders.filter((each) => each !== folder);
        await keepApp('slidevFolders', left);
        showLeaves(left);
      });
      return row;
    }),
  );
  if (!folders.length) leaveGroup.append(Object.assign(document.createElement('div'), { className: 'lrow', textContent: '허락한 폴더가 없습니다' }));
}
showLeaves(app.slidevFolders);
section.append(
  Object.assign(document.createElement('div'), { className: 'group-h', textContent: 'Slidev 실행을 허락한 폴더' }),
  leaveGroup,
  Object.assign(document.createElement('p'), { textContent: '「Slidev로 보기」에서 허락한 폴더입니다. 지우면 다음에 열 때 다시 묻습니다. 이미 열린 슬라이드는 그대로 둡니다. 강의 파일의 허락은 따로 묻고 여기에 남기지 않습니다.' }),
);
byId('sec-open').before(section);

// ---------- 화면 모양 ----------

/** Each look's name, what it is and a small picture of its places. */
const LOOK_CARDS: Record<Look, [name: string, note: string, art: string]> = {
  line: ['한 줄 정리', '탭과 도구를 위에 모음', '<path d="M0 0h160v100H0z" fill="#dce1e9"/><path d="M0 0h160v19H0z" fill="#f4f6f9"/><path d="M0 0h44v9H0z" fill="#0b5cc7"/><path d="M8 14h92" stroke="#1a1e26" stroke-width="3" stroke-dasharray="6 4"/><path d="M4 23h152v77H4z" fill="#fff"/>'],
  stage: ['무대', '문서를 가득, 도구는 아래에', '<path d="M0 0h160v100H0z" fill="#d4d6d9"/><path d="M4 4h152v96H4z" fill="#fff"/><path d="M5 5h34v8H5zM121 5h34v8h-34zM30 82h100v12H30z" fill="#26282c"/><path d="M38 88h84" stroke="#fff" stroke-width="4" stroke-dasharray="5 5"/>'],
  case: ['필통', '귀여운 펜을 집어서 씀', '<path d="M0 0h160v100H0z" fill="#e6e0f7"/><path d="M0 0h160v10H0z" fill="#fff"/><path d="M56 2h48v7H56z" fill="#ffb3c9"/><path d="M4 14h152v86H4z" fill="#fff"/><path d="M32 100V84q0-4 4-4h88q4 0 4 4v16z" fill="#ffd873"/><path d="M52 100V72l5-9 5 9v28z" fill="#d92d20"/><path d="M68 100V78h11v22z" fill="#f2a900"/><path d="M85 100V80h11v20z" fill="#ffb3c9"/>'],
};
const lookSection = Object.assign(document.createElement('section'), { id: 'sec-look' });
lookSection.setAttribute('role', 'tabpanel');
lookSection.innerHTML =
  '<h3>화면 모양</h3><p>고르면 바로 바뀝니다. 열린 문서와 판서는 그대로 있습니다.</p>' +
  `<div class="looks" role="group" aria-label="화면 모양">${LOOKS.map((look) => {
    const [name, note, art] = LOOK_CARDS[look];
    return `<button type="button" data-look="${look}"><svg viewBox="0 0 160 100" aria-hidden="true">${art}</svg><b>${name}</b><small>${note}</small></button>`;
  }).join('')}</div>`;
document.head.append(
  Object.assign(document.createElement('style'), {
    textContent:
      '.looks{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:18px}' +
      '.looks button{padding:0;border:0;background:none;text-align:left}' +
      '.looks svg{display:block;width:100%;margin-bottom:8px;border:1px solid var(--sep)}' +
      '.looks button[aria-pressed=true] svg{outline:3px solid var(--accent);outline-offset:2px}' +
      '.looks :is(b,small){display:block}.looks small{color:var(--label2)}',
  }),
);
const lookButtons = lookSection.querySelectorAll<HTMLElement>('[data-look]');
const pressLook = (look: string) => lookButtons.forEach((button) => button.setAttribute('aria-pressed', String(button.dataset.look === look)));
pressLook(shell.look);
for (const button of lookButtons) {
  button.addEventListener('click', () => {
    shell.setLook(button.dataset.look as Look);
    pressLook(shell.look);
  });
}
section.before(lookSection);

/** The button of a section in the list at the side. */
function navTab(section: string, html: string): HTMLButtonElement {
  const tab = Object.assign(document.createElement('button'), { type: 'button' as const, innerHTML: html });
  tab.setAttribute('role', 'tab');
  tab.setAttribute('aria-controls', section);
  tab.setAttribute('aria-selected', 'false');
  return tab;
}
const lookTab = navTab('sec-look', '<svg class="ic sm" viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="5" width="18" height="14"/><path d="M3 10h18"/></svg>화면 모양');
const windowTab = navTab('sec-window', '<svg class="ic sm" aria-hidden="true"><use href="#i-doc"/></svg>창과 탭');
openTab.before(lookTab, windowTab);
// 화면 모양 shows first; the page's own code then shows one section at a time
for (const tab of byId('nav').querySelectorAll('[role=tab]')) {
  tab.setAttribute('aria-selected', String(tab === lookTab));
  byId(tab.getAttribute('aria-controls')!).hidden = tab !== lookTab;
}

// ---------- AI 연결(MCP) ----------

// The app's local MCP server (src-tauri/src/mcp.rs): off until turned on here;
// how an AI connects stays the same once it is.
const [mcpRow, mcpOn] = switchRow('AI 연결(MCP)', '켜면 이 컴퓨터의 AI가 열린 문서를 읽을 수 있습니다. 읽기만 하고 문서를 바꾸지 않습니다');
const mcpInfo = Object.assign(document.createElement('div'), { className: 'group' });
/** A row of `text` to copy, named `label`. */
function copyRow(label: string, text: string): HTMLElement {
  const row = Object.assign(document.createElement('div'), { className: 'lrow' });
  row.innerHTML = '<span class="l"><small style="user-select:text;word-break:break-all;font-family:ui-monospace,monospace"></small></span><button type="button" class="btn plain">복사</button>';
  row.querySelector('.l')!.prepend(label);
  row.querySelector('small')!.textContent = text;
  const button = row.querySelector('button')!;
  const say = (said: string) => {
    button.textContent = said;
    button.setAttribute('aria-label', `${label} ${said}`);
  };
  say('복사');
  button.addEventListener('click', () => void navigator.clipboard.writeText(text).then(() => say('복사함'), () => say('복사하지 못함')));
  return row;
}
function showMcp(mcp: McpState): void {
  setOn(mcpOn, mcp.on);
  const port = new URL(mcp.url).port;
  const said = Object.assign(document.createElement('p'), {
    textContent: mcp.error ?? (mcp.on ? `${mcp.url}에서 듣고 있습니다. 이 컴퓨터 안에서만, 아래 접속 키로만 읽을 수 있습니다.` : '꺼져 있습니다. 켜면 아래 방법으로 AI를 붙입니다.'),
  });
  mcpInfo.replaceChildren(
    said,
    copyRow('Claude Code에 붙이기(권장, 앱이 꺼져 있으면 알려 줌)', `claude mcp add -s user hossam-lecture-studio -e LECTURE_STUDIO_MCP_KEY=${mcp.key} -- "${mcp.program}" --mcp-stdio ${port}`),
    copyRow('주소(Streamable HTTP)', mcp.url),
    copyRow('요청 머리글', `Authorization: Bearer ${mcp.key}`),
  );
}
mcpOn.addEventListener('click', () => void setMcp(!isOn(mcpOn)).then(showMcp));
followMcp(showMcp);
const mcpHead = Object.assign(document.createElement('div'), { className: 'group-h', textContent: 'AI 연결(MCP)' });
const mcpGroup = Object.assign(document.createElement('div'), { className: 'group' });
// what the AI may draw, and do with lecture files, asked at each call (mcp.rs)
const [drawRow, drawOn] = switchRow('AI 판서', '켜면 연결한 AI가 보이는 문서 위에 판서를 그리고 지웁니다. 화면에만 보이고 파일에 저장하지 않습니다');
setOn(drawOn, app.mcpDraw === true);
drawOn.addEventListener('click', () => {
  setOn(drawOn, !isOn(drawOn));
  void keepApp('mcpDraw', isOn(drawOn));
});
const [lessonRow, lessonOn] = switchRow('강의 파일', '켜면 연결한 AI가 이 컴퓨터의 강의 파일과 초안을 검사하고, 강의를 재생하고 영상으로 만듭니다. 영상은 녹화 저장 폴더에만 저장합니다');
setOn(lessonOn, app.mcpLesson === true);
lessonOn.addEventListener('click', () => {
  setOn(lessonOn, !isOn(lessonOn));
  void keepApp('mcpLesson', isOn(lessonOn));
});
mcpGroup.append(mcpRow, drawRow, lessonRow);
section.append(mcpHead, mcpGroup, mcpInfo);

// ---------- 녹화 ----------

// 설정 「녹화」 (DESIGN 「녹화」): where the files go, the quality with the one
// recommended for this computer, the microphone (its device, volume, a meter
// with the loudness recommended, noise taken out) and the system's sound.
// The recording itself reads these as it starts (src/shell/record.ts).
const recInfo = await invoke<RecInfo>('rec_info');
const rec = app.record;
const keepRec = () => void keepApp('record', rec);

/** A row with a slider of `min` to `max` %, its value shown beside it. */
function rangeRow(label: string, small: string, value: number, max: number, change: (value: number) => void): [HTMLElement, HTMLInputElement] {
  const row = Object.assign(document.createElement('div'), { className: 'lrow' });
  row.innerHTML = '<span class="l"></span><span style="display:flex;align-items:center;gap:8px"><input type="range" min="0" step="5" style="width:140px"><output style="min-width:42px;text-align:right;font-variant-numeric:tabular-nums"></output></span>';
  row.querySelector('.l')!.append(label, Object.assign(document.createElement('small'), { textContent: small }));
  const slider = row.querySelector('input')!;
  const shown = row.querySelector('output')!;
  slider.max = String(max);
  slider.setAttribute('aria-label', label);
  const show = () => {
    shown.textContent = `${slider.value}%`;
    slider.style.setProperty('--v', `${(Number(slider.value) / max) * 100}%`);
  };
  slider.value = String(Math.round(value * 100));
  show();
  slider.addEventListener('input', () => {
    show();
    change(Number(slider.value) / 100);
  });
  return [row, slider];
}

const recSection = Object.assign(document.createElement('section'), { id: 'sec-record', hidden: true });
recSection.setAttribute('role', 'tabpanel');
recSection.innerHTML = '<h3>녹화</h3>';
if (!recInfo.supported) recSection.append(Object.assign(document.createElement('p'), { textContent: `이 컴퓨터에서는 녹화할 수 없습니다. ${recInfo.reason}` }));

/** A titled group of `rows` in the section. */
function recGroup(title: string, ...rows: HTMLElement[]): void {
  const group = Object.assign(document.createElement('div'), { className: 'group' });
  group.append(...rows);
  recSection.append(Object.assign(document.createElement('div'), { className: 'group-h', textContent: title }), group);
}

// 저장 폴더
const folderRow = Object.assign(document.createElement('div'), { className: 'lrow' });
folderRow.innerHTML = '<span class="l">저장 폴더<small style="user-select:text;word-break:break-all"></small></span><span style="display:flex;gap:6px"><button type="button" class="btn plain">바꾸기</button><button type="button" class="btn plain">기본 폴더</button></span>';
const folderShown = folderRow.querySelector('small')!;
const showFolder = () => (folderShown.textContent = rec.folder || `${recInfo.defaultFolder} (기본)`);
showFolder();
const [pickFolder, defaultFolder] = folderRow.querySelectorAll('button');
pickFolder.addEventListener('click', async () => {
  const picked = await invoke<string | null>('rec_pick_folder', { now: rec.folder || recInfo.defaultFolder });
  if (!picked) return;
  rec.folder = picked;
  showFolder();
  keepRec();
});
defaultFolder.addEventListener('click', () => {
  rec.folder = '';
  showFolder();
  keepRec();
});
recGroup('파일', folderRow);

// 품질
const { recommended, qualities } = recInfo;
const qualityName = (h: number, fps: number) => `${h}p ${fps}fps (가변, 평균 목표 ${qualities.find((q) => q.height === h && q.fps === fps)?.mbps}Mbps)`;
const [qualityRow, quality] = listRow(
  '품질',
  [['0', `권장: ${qualityName(recommended.height, recommended.fps)}`], ...qualities.map(({ height, fps }): [string, string] => [`${height}/${fps}`, qualityName(height, fps)])],
  `권장 근거: ${recommended.why}`,
);
quality.value = rec.height ? `${rec.height}/${rec.fps}` : '0';
quality.addEventListener('change', () => {
  const [height, fps] = quality.value.split('/').map(Number);
  Object.assign(rec, { height: height || 0, fps: fps || 30 });
  keepRec();
});
recGroup('화면', qualityRow, Object.assign(document.createElement('p'), { textContent: '앱 화면과 모니터 전체는 녹화를 시작할 때 고릅니다. 화면 비율은 그대로 두고 고른 품질 안에 맞춥니다. 영상은 H.264 MP4로, 운영체제의 압축기만 씁니다. 비트레이트는 화면이 바뀌는 만큼만 쓰는 가변 방식이라 괄호 안 값(YouTube 권장값)은 움직임이 많을 때의 평균 목표이고, 글과 슬라이드처럼 잘 바뀌지 않는 화면은 훨씬 작게 저장됩니다.' }));

// 마이크
const [micOnRow, micOn] = switchRow('마이크', '말소리를 녹화에 넣습니다');
setOn(micOn, rec.micOn);
micOn.addEventListener('click', () => {
  setOn(micOn, !isOn(micOn));
  rec.micOn = isOn(micOn);
  keepRec();
});
const defaultName = recInfo.mics.find(({ id }) => id === recInfo.defaultMic)?.name;
const [micRow, mic] = listRow('마이크 장치', [['', `운영체제 기본${defaultName ? ` (${defaultName})` : ''}`], ...recInfo.mics.map(({ id, name }): [string, string] => [id, name])]);
mic.value = recInfo.mics.some(({ id }) => id === rec.micId) ? rec.micId : '';
mic.addEventListener('change', () => {
  rec.micId = mic.value;
  keepRec();
  if (metering) void startMeter();
});
const [volumeRow] = rangeRow('마이크 볼륨', '권장 100%: 마이크 소리 그대로. 말할 때 아래 막대가 초록 구간에 들어오게 맞춥니다', rec.micVolume, 200, (value) => {
  rec.micVolume = value;
  keepRec();
  if (metering) void startMeter();
});

// the meter: -60 to 0 dBFS, the recommended loudness of speech (-18 to -6 dBFS) in green
const meterRow = Object.assign(document.createElement('div'), { className: 'lrow' });
meterRow.innerHTML = `<span class="l">소리 크기<small>권장 구간(초록): 말소리 최대값 -18 ~ -6 dBFS. 넘어서 빨갛게 되면 볼륨을 낮춥니다</small><small class="unheard" role="alert" style="color:var(--red)"></small></span>
  <span style="display:flex;align-items:center;gap:8px">
    <span style="position:relative;width:140px;height:8px;border-radius:4px;background:var(--fill);overflow:hidden">
      <span style="position:absolute;left:70%;width:20%;top:0;bottom:0;background:rgb(52 199 89/.35)"></span>
      <span class="bar" style="position:absolute;left:0;top:0;bottom:0;width:0;background:var(--accent)"></span>
    </span>
    <button type="button" class="btn plain">확인</button>
  </span>`;
const bar = meterRow.querySelector<HTMLElement>('.bar')!;
const meterButton = meterRow.querySelector('button')!;
const unheard = meterRow.querySelector('.unheard')!;
let metering = 0;
async function startMeter(): Promise<void> {
  await stopMeter();
  unheard.textContent = '';
  try {
    await invoke('rec_meter', { source: 'mic', id: rec.micId, volume: rec.micVolume });
  } catch (error) {
    unheard.textContent = (error as Unheard).why;
    return;
  }
  meterButton.textContent = '멈춤';
  metering = window.setInterval(async () => {
    const level = (await invoke<Levels>('rec_levels')).mic ?? 0;
    const db = dbfs(level);
    bar.style.width = meterWidth(db);
    bar.style.background = db > -6 ? 'var(--red)' : db >= -18 ? 'rgb(52 199 89)' : 'var(--accent)';
  }, 66);
}
async function stopMeter(): Promise<void> {
  if (!metering) return;
  clearInterval(metering);
  metering = 0;
  meterButton.textContent = '확인';
  bar.style.width = '0';
  await invoke('rec_meter_stop');
}
meterButton.addEventListener('click', () => void (metering ? stopMeter() : startMeter()));
// also one still opening
addEventListener('pagehide', () => void invoke('rec_meter_stop'));

const [denoiseOnRow, denoiseOn] = switchRow('주변 소음 억제', '권장 켬: 선풍기·키보드·에어컨 소리를 줄입니다(RNNoise)');
setOn(denoiseOn, rec.denoiseOn);
denoiseOn.addEventListener('click', () => {
  setOn(denoiseOn, !isOn(denoiseOn));
  rec.denoiseOn = isOn(denoiseOn);
  keepRec();
});
const [denoiseRow] = rangeRow('소음 억제 세기', '권장 70%: 소음을 줄이면서 목소리가 뭉개지지 않는 정도. 100%는 가장 많이 지웁니다', rec.denoise, 100, (value) => {
  rec.denoise = value;
  keepRec();
});
recGroup('마이크', micOnRow, micRow, volumeRow, meterRow, denoiseOnRow, denoiseRow);

// 운영체제 소리
const [systemOnRow, systemOn] = switchRow('운영체제 소리', '동영상·알림처럼 이 컴퓨터에서 나는 소리를 녹화에 넣습니다');
setOn(systemOn, rec.systemOn);
systemOn.addEventListener('click', () => {
  setOn(systemOn, !isOn(systemOn));
  rec.systemOn = isOn(systemOn);
  keepRec();
});
const [systemRow] = rangeRow('운영체제 소리 볼륨', '권장 70%: 목소리보다 약 3dB 작게 섞어 말소리가 묻히지 않게 합니다', rec.systemVolume, 200, (value) => {
  rec.systemVolume = value;
  keepRec();
});
recGroup('운영체제 소리', systemOnRow, systemRow, Object.assign(document.createElement('p'), { textContent: '마이크와 운영체제 소리는 한 트랙(48kHz 스테레오 AAC)에 섞습니다. 녹화 단축키는 「단축키」에서 바꿉니다.' }));

const recTab = navTab('sec-record', '<svg class="ic sm" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="6"/></svg>녹화');
section.after(recSection);
windowTab.after(recTab);

// ---------- 음성 ----------

const voiceSection = Object.assign(document.createElement('section'), { id: 'sec-voice', hidden: true });
voiceSection.setAttribute('role', 'tabpanel');
const voiceTab = navTab('sec-voice', '<svg class="ic sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 10v4M8 6v12M12 3v18M16 7v10M20 10v4"/></svg>음성');
recSection.after(voiceSection);
recTab.after(voiceTab);
const [voiceModels, ownVoice] = [document.createElement('div'), document.createElement('div')];
voiceSection.append(voiceModels, ownVoice);
for (const showVoice of [showVoiceModels(voiceModels), showOwnVoice(ownVoice)]) {
  void showVoice();
  voiceTab.addEventListener('click', () => void showVoice());
}

// ---------- 정보 ----------

// the app in place of the extension; the licences open in the panel itself
const about = [...document.querySelectorAll('#sec-about .group-h')].find((head) => head.textContent === '이 확장 프로그램')!;
about.textContent = '이 앱';
about.nextElementSibling!.innerHTML = `
  <div class="lrow"><span class="l">Hossam Lecture Studio<small>© 2026 이광호 · GNU AGPL 3.0 이상 · Hossam PDF Viewer의 뷰어로 만듦</small></span><a class="btn plain" href="LICENSE.txt">라이선스</a></div>
  <div class="lrow"><span class="l">음성 도구<small>qwentts.cpp, ggml, llamafile, whisper.cpp · MIT</small></span><a class="btn plain" href="VOICE-LICENSE.txt">라이선스</a></div>
  <div class="lrow"><span class="l">수식<small>KaTeX · MIT</small></span><a class="btn plain" href="md/katex/LICENSE.txt">라이선스</a></div>
  <div class="lrow"><span class="l">소스 코드<small>github.com/leekh4232/hossam-lecture-studio</small></span><button type="button" class="btn plain" data-page="github">열기</button></div>
  <div class="lrow"><span class="l">소개 페이지</span><button type="button" class="btn plain" data-page="site">열기</button></div>
  <div class="lrow"><span class="l">의견과 문제<small>이 앱의 GitHub 저장소에 공개 이슈로 등록합니다</small></span><button type="button" class="btn plain" data-feedback>불편한 점 보내기</button></div>`;
// a licence shows in place of the section, with a way back
const licence = Object.assign(document.createElement('section'), { hidden: true });
licence.innerHTML = '<button type="button" class="btn">돌아가기</button><pre style="white-space:pre-wrap;user-select:text"></pre>';
byId('sec-about').after(licence);
byId('nav').addEventListener('click', () => (licence.hidden = true));
licence.querySelector('button')!.addEventListener('click', () => {
  licence.hidden = true;
  byId('sec-about').hidden = false;
});
byId('sec-about').addEventListener('click', (event) => {
  const target = event.target as Element;
  const page = target.closest<HTMLElement>('[data-page]')?.dataset.page;
  if (page) void invoke('open_page', { page });
  if (target.closest('[data-feedback]')) void invoke('feedback_show');
  const link = target.closest<HTMLAnchorElement>('a[href]');
  if (!link) return;
  event.preventDefault();
  void fetch(link.href)
    .then((response) => response.text())
    .then((text) => {
      licence.querySelector('pre')!.textContent = text;
      byId('sec-about').hidden = true;
      licence.hidden = false;
    });
});

// Esc closes the panel, unless the page used it (a key button waiting for a key)
window.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !event.defaultPrevented && !isComposing(event)) shell.closeSettings();
});
