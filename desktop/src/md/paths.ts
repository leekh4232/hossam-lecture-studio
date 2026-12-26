// File URLs of paths and back, as the md viewer takes a document's place
// (?file=) and the window's page gives it; no side effects.
import { mac } from '../platform/os.ts';

/** The \\?\ of a Windows path as the app keeps it (files.rs real): \\?\C:\… and \\?\UNC\server\…. */
const VERBATIM = /^\\\\\?\\(UNC\\)?/i;

/** A path without the \\?\ of Windows, as the user knows it. */
export const plainPath = (path: string) => (mac ? path : path.replace(VERBATIM, (_, unc) => (unc ? '\\\\' : '')));

/** The paths of `files` so, each by what it is; null for one that is not there. */
export const plainPaths = (files: Record<string, string | null>) => Object.fromEntries(Object.entries(files).map(([what, path]) => [what, path && plainPath(path)]));

/**
 * The file URL of a path, as the viewer takes a document's place: file:///C:/…
 * on Windows, file://server/share/… for a shared folder. The \\?\ of the
 * app's paths stays out: WebView2 takes a file URL whose slashes are not three
 * for one with a server's name, which makes file://///%3F/C:/… no URL.
 */
export function fileUrl(path: string): string {
  const plain = plainPath(path).replace(/\\/g, '/');
  const head = mac ? 'file://' : plain.startsWith('//') ? 'file:' : 'file:///';
  return head + plain.split('/').map((part) => (/^[A-Za-z]:$/.test(part) ? part : encodeURIComponent(part))).join('/');
}

/** The path of a file URL, with the separators of the system: \\server\… for one with a server's name. */
export function pathOf(url: string): string {
  const { host, pathname } = new URL(url);
  // a % that stands for itself (100%.png) stays
  const path = pathname.replace(/(?:%[0-9a-f]{2})+/gi, (codes) => {
    try {
      return decodeURIComponent(codes);
    } catch {
      return codes;
    }
  });
  if (mac) return path;
  return host ? `\\\\${host}${path.replace(/\//g, '\\')}` : path.slice(1).replace(/\//g, '\\');
}

/** Where a link of a document the md viewer shows goes, as the viewer writes it (viewer.js fixLinks): a web address, or the path of a file; neither for what is no address of these. */
export function linkOf(href: string): { web?: string; path?: string } {
  const own = /^viewer\.html\?/.test(href) && new URLSearchParams(href.slice(href.indexOf('?'))).get('file');
  if (own) return linkOf(own);
  if (/^(https?|mailto):/i.test(href)) return { web: href };
  return /^file:/i.test(href) && URL.canParse(href) ? { path: pathOf(href) } : {};
}
