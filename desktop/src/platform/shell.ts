// The window's page holding this frame (src/shell/), as the viewer and the
// settings page reach it.
import type { Shell } from '../shell/api.ts';

export const shell: Shell = top!.hvShell!;
