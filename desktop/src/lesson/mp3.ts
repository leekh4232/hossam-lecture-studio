// An encoder pads an mp3 with silence, and notes how much in its first frame.
// WebKit takes that off only where the note says LAME wrote it; ffmpeg writes
// the same note under its own name (Lavc, Lavf), and its silence stayed in.

/** From the start of the note to the name of what wrote it. */
const NAME = 120;
/** Past this there is no first frame, even after a picture of the album. */
const HEAD = 1 << 20;

/** Has the note of an mp3 by ffmpeg in `bytes` say LAME, in place. Leaves all else as it is. */
export function asLame(bytes: ArrayBuffer): ArrayBuffer {
  const head = new Uint8Array(bytes, 0, Math.min(HEAD, bytes.byteLength));
  // one character to a byte
  const at = new TextDecoder('latin1').decode(head).search(/(?:Info|Xing)[^]{116}Lav[cf]/);
  if (at >= 0) head.set(new TextEncoder().encode('LAME'), at + NAME);
  return bytes;
}
