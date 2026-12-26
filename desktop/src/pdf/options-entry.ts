// 환경 설정: the stand-ins for Chrome's APIs and the app's additions first,
// as the extension's options page uses them from its first line, then that
// page. Its IndexedDB module is the app's store (scripts/build.mjs).
import '../platform/files.ts';
import '../platform/options.ts';
import '../../upstream/pdf-viewer/src/options.ts';

// the section it was opened for (Shell.openSettings), now that the page shows one at a time
if (location.hash) document.querySelector<HTMLElement>(`[aria-controls=${location.hash.slice(1)}]`)?.click();
