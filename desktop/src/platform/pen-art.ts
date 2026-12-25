// The pens of 필통 (look.css), from the owner's mockup: the tip up, tip and body
// in the color picked (--ink), a face on a white label so that it shows on
// every color.
const face = (y: number, eyes: string, mouth: string) => `<g transform="translate(0 ${y})"><rect x="19" width="28" height="25" rx="10" fill="#fff"/><g fill="none" stroke="#43375c" stroke-width="2" stroke-linecap="round">${eyes}${mouth}</g><ellipse cx="23.5" cy="15" rx="2.6" ry="1.8" fill="#ffb3c9"/><ellipse cx="42.5" cy="15" rx="2.6" ry="1.8" fill="#ffb3c9"/></g>`;
const PENS = {
  pen: `<path d="M22 28L33 4l11 24z" fill="#f7d9ae"/><path d="M28.4 14L33 4l4.6 10q-4.6 3-9.2 0z" fill="var(--ink)"/><path d="M16 34q0-7 6-7 3 5 5.5 0 5.5 5 11 0 2.5 5 5.5 0 6 0 6 7v114H16z" fill="var(--ink)"/>${face(46, '<path d="M28 9v2M38 9v2"/>', '<path d="M30 15.5q3 3.5 6 0"/>')}`,
  marker: `<path d="M24 14q9-11 18 0v14H24z" fill="var(--ink)"/><rect x="19" y="24" width="28" height="13" rx="5" fill="#fff"/><rect x="13" y="34" width="40" height="126" rx="13" fill="var(--ink)"/>${face(48, '<path d="M26 10q2-2.5 4 0M38 9v2"/>', '<path d="M30 15q3 4.5 6 0z" fill="#ff8fab"/>')}`,
  eraser: `<rect x="13" y="14" width="40" height="70" rx="14" fill="#ffc2d3"/>${face(27, '<path d="M26 10q2 2 4 0M36 10q2 2 4 0"/>', '<path d="M31.5 16h3"/>')}<path d="M11 62h44v98H11z" fill="#8ed6c8"/><path d="M11 70h44v8H11z" fill="#fff"/>`,
};

/** The picture in each pen's button. */
export const ART = Object.fromEntries(Object.entries(PENS).map(([tool, art]) => [tool, `<svg class="art" viewBox="0 0 66 148" aria-hidden="true">${art}</svg>`]));
