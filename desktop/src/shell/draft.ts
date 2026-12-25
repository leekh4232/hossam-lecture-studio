// What the app's MCP asks of a draft of a lecture (docs/DRAFT.md): its check,
// how far it is, and its screen opened in a tab. Nothing here writes a file or
// approves one: that is the user's own press there (src/draft/entry.ts).
import { OpenedDraft } from '../draft/load.ts';
import { faultLine } from '../lesson/lesson.ts';
import { plainPath } from '../md/paths.ts';

export type DraftAsk = { ask: 'draft'; what: 'check' | 'status' | 'open'; path: string };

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
