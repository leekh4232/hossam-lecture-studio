// 제목의 id와 문서 안 링크(#제목). GitHub처럼 기호를 빼고 빈칸 하나를 - 하나로 바꿈

export const idOf = (title) =>
  title
    .trim()
    .toLowerCase()
    .replace(/[^\p{L}\p{N}\s_-]/gu, '')
    .replace(/\s/g, '-') || 'section';

const squeezed = (id) => id.toLowerCase().replace(/-+/g, '-');

/** 링크의 [id]가 가리키는 것이 [ids]의 몇 번째인지. 이어진 빈칸을 - 하나로 줄여 적은 링크도 찾음. 없으면 -1 */
export function indexOfId(ids, id) {
  for (const same of [(it) => it === id, (it) => it === id.toLowerCase(), (it) => squeezed(it) === squeezed(id)]) {
    const index = ids.findIndex(same);
    if (index >= 0) return index;
  }
  return -1;
}
