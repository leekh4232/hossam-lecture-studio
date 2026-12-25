// What the app's MCP asks of a draft of a lecture (docs/DRAFT.md): its check,
// and how far it is. Nothing here writes a file or approves one.
import { OpenedDraft } from '../draft/load.ts';
import { stageOf } from '../draft/draft.ts';
import { faultLine } from '../lesson/lesson.ts';

export type DraftAsk = { ask: 'draft'; what: 'check' | 'status'; path: string };

/** Answers the app's MCP. */
export async function answerDraft({ what, path }: DraftAsk): Promise<unknown> {
  const opened = await OpenedDraft.at(path);
  opened.close();
  const { draft, errors, warnings, lesson } = opened;
  // not even read
  if (!draft) throw new Error(errors.map(faultLine).join('\n'));
  const sentences = draft.scenes.flatMap((scene) => scene.sentences);
  const counts = { scenes: draft.scenes.length, sentences: sentences.length, unsure: sentences.filter(({ unsure }) => unsure).length };
  if (what === 'status') {
    return {
      path,
      stage: stageOf(draft, errors),
      approved: false,
      notes: draft.scenes.flatMap(({ id, note }) => (note ? [{ scene: id, note }] : [])),
      errors: errors.length,
      ...counts,
    };
  }
  return {
    ok: !errors.length,
    path,
    title: lesson?.title,
    about_ms: Math.round(draft.about_ms),
    ...counts,
    with_sources: sentences.filter(({ sources }) => sources.length).length,
    errors,
    warnings,
    each_scene: opened.times.map(({ scene, length }, i) => ({ id: scene.id, page: scene.page || undefined, click: scene.click || undefined, sentences: draft.scenes[i]?.sentences.length, about_ms: Math.round(length) })),
  };
}
