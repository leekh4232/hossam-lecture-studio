// The pages an AI asks viewer_read for (src/shell/mcp.ts); no side effects.

/**
 * The first and the last page of "3" or "2-5", of a document of `count` pages
 * where that is known; none for all of them. Anything else is refused: the
 * whole text given for it would be taken for the pages asked for.
 */
export function pagesOf(text: string | number | null | undefined, count: number | null): [number, number] | [] {
  const asked = String(text ?? '').trim();
  if (!asked) return [];
  const found = /^(\d+)\s*(?:-\s*(\d+))?$/.exec(asked);
  if (!found) throw new Error(`쪽 범위 「${asked}」을(를) 알 수 없습니다. "3"이나 "2-5"처럼 한 번에 한 범위만 적으세요. 떨어진 쪽은 나누어 부르세요`);
  const [first, last] = [Number(found[1]), Number(found[2] ?? found[1])];
  if (first < 1 || last < first) throw new Error(`쪽 범위 「${asked}」이(가) 맞지 않습니다. 쪽은 1부터 세고, 앞 쪽을 먼저 적으세요`);
  if (count !== null && last > count) throw new Error(`${last}쪽이 없습니다. 이 문서는 ${count}쪽까지 있습니다`);
  return [first, last];
}
