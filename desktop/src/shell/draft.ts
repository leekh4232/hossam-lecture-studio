// What the app's MCP asks of a draft of a lecture (docs/DRAFT.md): its check,
// how far it is, and its screen opened in a tab. Nothing here writes a file or
// approves one: that is the user's own press there (src/draft/entry.ts). Its
// voice is made only once they did, and only in the one they picked there.
import { invoke } from '@tauri-apps/api/core';
import type { Draft } from '../draft/draft.ts';
import { OpenedDraft } from '../draft/load.ts';
import { spokenOf, type Voiced } from '../draft/voice.ts';
import { faultLine } from '../lesson/lesson.ts';
import { plainPath } from '../md/paths.ts';
import { readApp } from '../platform/app-settings.ts';
import { lacksOf } from '../platform/voice-models.ts';

export type DraftAsk = { ask: 'draft'; what: 'check' | 'status' | 'open' | 'make'; path: string };

/** How far the voice of the draft at `path` is, and which of its sentences are to be made again or listened to. */
async function voiceOf(path: string, draft: Draft) {
  const spoken = spokenOf(draft).flatMap((scene, i) => scene.map(({ say, nth }, n) => ({ scene: draft.scenes[i].id, sentence: n + 1, say, nth })));
  const { parts, lesson } = await invoke<Voiced>('voice_parts', { path, sentences: spoken.map(({ say, nth }) => ({ say, nth })), voice: (await readApp()).computerVoices[path] ?? null });
  const wrong = spoken.flatMap(({ nth: _, ...where }, i) => (parts[i]?.wrong ? [{ ...where, why: parts[i].wrong, heard: parts[i].heard ?? undefined }] : []));
  return { ready: parts.filter((part) => part && part.wrong !== 'empty').length, to_listen: wrong, lecture: lesson ? plainPath(lesson.path) : undefined };
}

/** Throws while the user or the computer is at the voice of the draft on `page`: opened anew, what is being made, read or asked would end, and the screen the user is at with it. */
function refuseHeld(page: Window | undefined, what: 'open' | 'make'): void {
  const speaking = page?.hvSpeaking?.now();
  if (speaking?.making) throw new Error('이 초안의 음성을 만드는 중입니다. draft_status로 진행을 보세요');
  // one where the computer is done goes on with what is left
  if (speaking && (what === 'open' || speaking.by === 'user' || !speaking.idle)) throw new Error('사용자가 앱에서 이 초안의 음성 화면을 열어 두어 다시 열지 않습니다. 초안이 바뀌면 앱이 스스로 다시 읽습니다. 다시 열어야 하면 사용자에게 「음성 화면 닫기」를 눌러 달라고 하세요');
  if (page?.hvSpeaking?.asks()) throw new Error('앱이 이 초안에 대해 사용자에게 묻고 있어 다시 열지 않습니다. 사용자가 답한 뒤에 다시 하세요');
}

/** Has the voice of the draft at `path` made in its tab, in the one the user picked, and the lecture of it. */
async function makeVoice(path: string, show: (path: string) => Promise<Window>, shown: (path: string) => Window | undefined): Promise<unknown> {
  const opened = await OpenedDraft.at(path);
  opened.close();
  if (!opened.draft || !opened.approved) throw new Error('승인된 초안이 아니라 음성을 만들지 않았습니다. 승인은 사용자가 앱의 대본 확인 화면에서만 합니다');
  const voice = (await readApp()).computerVoices[path];
  if (!voice) throw new Error('사용자가 이 초안의 목소리를 고르지 않았습니다. 앱의 대본 확인 화면에서 「음성 만들기…」를 눌러 목소리를 고르거나 직접 녹음해 달라고 하세요');
  const lacks = await lacksOf(voice);
  if (lacks) throw new Error(`아직 음성을 만들 수 없습니다. 사용자가 앱에서 할 일이 있습니다. ${lacks}`);
  // the user may have begun to read meanwhile
  refuseHeld(shown(path), 'make');
  const page = await show(path);
  await page.hvDraft;
  await page.hvSpeaking!.start();
  return { path: plainPath(path), started: true, making: page.hvSpeaking!.now()?.making };
}

/** Answers the app's MCP: `show` opens the draft at a path in a tab, anew, and `shown` is the page of the one that has it. */
export async function answerDraft({ what, path }: DraftAsk, show: (path: string) => Promise<Window>, shown: (path: string) => Window | undefined): Promise<unknown> {
  const page = shown(path);
  const speaking = page?.hvSpeaking?.now();
  if (what === 'open' || what === 'make') refuseHeld(page, what);
  if (what === 'make') return makeVoice(path, show, shown);
  const opened = await (what === 'open' ? (await show(path)).hvDraft! : OpenedDraft.at(path));
  // that of a tab is still shown there
  if (what !== 'open') opened.close();
  const { draft, errors, warnings, hints, lesson } = opened;
  // not even read
  if (!draft) throw new Error(errors.map(faultLine).join('\n'));
  const sentences = draft.scenes.flatMap((scene) => scene.sentences);
  const counts = { scenes: draft.scenes.length, sentences: sentences.length, unsure: sentences.filter(({ unsure }) => unsure).length };
  if (what !== 'check') {
    const { changes } = opened;
    return {
      path: plainPath(path),
      stage: opened.stage,
      approved: opened.approved,
      // what the user has to look at again
      changed_since_approval: changes && !opened.approved ? { whole: changes.whole, scenes: [...changes.scenes] } : undefined,
      notes: draft.scenes.flatMap(({ id, note }) => (note ? [{ scene: id, note }] : [])),
      errors: errors.length,
      ...counts,
      voice: opened.standing.voiced || speaking ? { ...(await voiceOf(path, draft)), ...speaking } : undefined,
    };
  }
  return {
    ok: !errors.length,
    path: plainPath(path),
    title: lesson?.title,
    about_ms: Math.round(draft.about_ms),
    ...counts,
    with_sources: sentences.filter(({ sources }) => sources.length).length,
    errors,
    warnings,
    hints,
    each_scene: opened.times.map(({ scene, length }, i) => ({ id: scene.id, page: scene.page || undefined, click: scene.click || undefined, sentences: draft.scenes[i]?.sentences.length, about_ms: Math.round(length) })),
  };
}
