import { readFileSync } from 'node:fs';

const at = (name) => new URL(`../../main/assets/web/${name}`, import.meta.url);

/** `assets/web`의 파일 */
export const read = (name) => readFileSync(at(name), 'utf8');
export const load = (name) => import(at(name));
