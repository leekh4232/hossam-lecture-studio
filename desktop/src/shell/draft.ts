// What the app's MCP asks of a draft of a lecture (docs/DRAFT.md): its check,
// how far it is, and its screen opened in a tab. Nothing here writes a file or
// approves one: that is the user's own press there (src/draft/entry.ts).
import { invoke } from '@tauri-apps/api/core';
import type { Draft } from '../draft/draft.ts';
import { OpenedDraft } from '../draft/load.ts';
import { spokenOf, type Voiced } from '../draft/voice.ts';
import { faultLine } from '../lesson/lesson.ts';
import { plainPath } from '../md/paths.ts';

export type DraftAsk = { ask: 'draft'; what: 'check' | 'status' | 'open'; path: string };

/** How far the voice of the draft at `path` is, and which of its sentences are to be recorded again or listened to. */
async function voiceOf(path: string, draft: Draft) {
  const spoken = spokenOf(draft).flatMap((scene, i) => scene.map(({ say, nth }, n) => ({ scene: draft.scenes[i].id, sentence: n + 1, say, nth })));
  const { parts, lesson } = await invoke<Voiced>('voice_parts', { path, sentences: spoken.map(({ say, nth }) => ({ say, nth })) });
  const wrong = spoken.flatMap(({ nth: _, ...where }, i) => (parts[i]?.wrong ? [{ ...where, why: parts[i].wrong }] : []));
  return { recorded: parts.filter((part) => part && part.wrong !== 'empty').length, to_listen: wrong, lecture: lesson ? plainPath(lesson.path) : undefined };
}

/** Answers the app's MCP: `show` opens the draft at a path in a tab, anew. */
export async function answerDraft({ what, path }: DraftAsk, show: (path: string) => Promise<OpenedDraft>): Promise<unknown> {
  const opened = await (what === 'open' ? show(path) : OpenedDraft.at(path));
  // that of a tab is still shown there
  if (what !== 'open') opened.close();
  const { draft, errors, warnings, lesson } = opened;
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
      voice: opened.standing.voiced ? await voiceOf(path, draft) : undefined,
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
    each_scene: opened.times.map(({ scene, length }, i) => ({ id: scene.id, page: scene.page || undefined, click: scene.click || undefined, sentences: draft.scenes[i]?.sentences.length, about_ms: Math.round(length) })),
  };
}
