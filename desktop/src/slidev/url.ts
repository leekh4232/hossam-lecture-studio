/**
 * The address of slide `n` of the deck at `base`, its server's own started
 * again. One behind a # (`routerMode: hash`) has a query that is new each
 * time: a frame given only another # keeps its page, that of the server gone.
 */
export const slideUrl = (base: string, n: number | null, hashed: boolean) =>
  n === null ? base : hashed ? `${base}?again=${Date.now()}#/${n}` : base + n;
