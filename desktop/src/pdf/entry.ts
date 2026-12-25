// The PDF viewer of a tab: the stand-ins for Chrome's APIs first, as the
// viewer uses them from its first line, then the viewer of the extension. Its
// IndexedDB module is swapped for platform/db.ts by the build
// (scripts/build.mjs). The window's page hears when it has started.
import '../platform/files.ts';
import '../platform/fonts.ts';
import '../platform/window.ts';
import { shell } from '../platform/shell.ts';
import '../platform/menu.ts';
import './panel.ts';
import '../../upstream/pdf-viewer/src/viewer/main.ts';
import './board.ts';
import './class.ts';
import { aiButton } from '../platform/ai-button.ts';
import { recordButtons } from '../platform/record-buttons.ts';
import { castButton } from '../platform/broadcast-button.ts';
import { follow } from '../platform/look.ts';

aiButton(document.querySelector('header.tb')!);
recordButtons(document.querySelector('header.tb')!);
castButton(document.querySelector('header.tb')!);
// the pen first, as the strip shows in 보기 too; the viewer itself starts with 강조, which is in 더 보기
document.querySelector<HTMLElement>('#strip [data-tool=pen]')!.click();
document.body.toggleAttribute('data-turns', true);
follow(document.body);

shell.ready(window);
