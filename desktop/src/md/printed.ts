// Windows: WebView2 tells the page of 「PDF로 내보내기」 (export.ts) that it is
// printed once all of it is laid out, when the viewer would put on the look of
// its own PDF, its letters smaller, and the lines drawn would be on others.
// In a module of its own, imported before the viewer: a window hears its
// events in the order they were asked for, whether they capture or not.
addEventListener('beforeprint', (e) => e.stopImmediatePropagation());
