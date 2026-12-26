// What the closing window asks before it closes. Nothing ends until every
// question is answered: one kept open after a broadcast was let go would
// otherwise find it ended all the same.

/**
 * A question of the closing window, asked once those before it are answered:
 * null when there is nothing to ask, false when the user keeps the window,
 * else what ends once the window does close.
 */
export type Question = () => Promise<null | false | (() => unknown)>;

/** Asks each in turn; when none keeps the window, ends what they let go, and gives whether it closes. */
export async function closes(questions: Question[]): Promise<boolean> {
  const ends: (() => unknown)[] = [];
  for (const question of questions) {
    const end = await question();
    if (end === false) return false;
    if (end) ends.push(end);
  }
  for (const end of ends) await end();
  return true;
}
