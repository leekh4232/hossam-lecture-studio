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

/** Said of a PDF still being read. */
export const OPENING = '문서가 아직 열리는 중입니다. 잠시 뒤 다시 읽으세요';
/** Why a PDF's viewer shows no pages, by what it says under the name (upstream main.ts). */
const NO_PAGES: Record<string, string> = {
  '암호가 걸린 문서': '암호가 걸린 문서입니다. 사용자가 앱의 그 탭에서 암호를 넣어야 읽을 수 있습니다. AI 연결로는 넣을 수 없습니다',
  '임시 보관된 변경 있음': '저장하지 않은 변경을 되살릴지 앱이 묻고 있습니다. 사용자가 앱의 그 탭에서 고른 뒤 다시 읽으세요',
  '열 수 없음': '앱이 이 문서를 열지 못했습니다. 파일이 손상되었거나 읽을 수 없는 PDF입니다',
};
export const whyNoPages = (sub: string | null | undefined): string => NO_PAGES[sub ?? ''] ?? OPENING;
