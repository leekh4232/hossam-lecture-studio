// The ids of headings and the links to them (#제목), as GitHub makes them: marks
// go, and each space is one -. The Android app has the same file
// (android/feature/document/src/main/assets/web/anchor.js).

export const idOf = (title) =>
  title
    .trim()
    .toLowerCase()
    .replace(/[^\p{L}\p{N}\s_-]/gu, '')
    .replace(/\s/g, '-') || 'section';

const squeezed = (id) => id.toLowerCase().replace(/-+/g, '-');

/** Which of `ids` the link to `id` means, one written with a single - for spaces in a row too; -1 for none. */
export function indexOfId(ids, id) {
  for (const same of [(it) => it === id, (it) => it === id.toLowerCase(), (it) => squeezed(it) === squeezed(id)]) {
    const index = ids.findIndex(same);
    if (index >= 0) return index;
  }
  return -1;
}
