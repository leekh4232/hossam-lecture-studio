// Files dropped from the system on a tab's page (Windows, where the web view
// has the drop; on macOS the app takes it first, docs.rs open_dropped): they
// open as 열기 opens them (DESIGN 「끌어 놓기」), never in the page itself.
// `except` keeps the drops a page takes itself (the PDF viewer's 「쪽」 grid).
// The window's page (src/shell/) is reached when a drop comes, not at
// import, so that page uses `handDrop` too.
type Item = DataTransferItem & { getAsFileSystemHandle?(): Promise<FileSystemHandle | null> };

/** Hands the files of a drop to `open`, with their handles, asked for while its event runs. */
export function handDrop(event: DragEvent, open: (files: File[], handles: Promise<FileSystemFileHandle[]>) => void): void {
  const asked = [...(event.dataTransfer?.items ?? [])].filter((item) => item.kind === 'file').map((item) => (item as Item).getAsFileSystemHandle?.() ?? null);
  const handles = Promise.all(asked).then((all) => all.filter((handle): handle is FileSystemFileHandle => handle?.kind === 'file'));
  open([...(event.dataTransfer?.files ?? [])], handles);
}

const files = (event: DragEvent) => [...(event.dataTransfer?.types ?? [])].includes('Files');

export function takeDrops(except?: (target: Element) => boolean): void {
  const ours = (event: DragEvent) => files(event) && !except?.(event.target as Element);
  addEventListener('dragover', (event) => {
    if (ours(event)) event.preventDefault();
  }, true);
  addEventListener('drop', (event) => {
    if (!ours(event)) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    // what the page's own drop would undo: the drop zone's look while a file is over it (the PDF and md viewers')
    document.getElementById('dropzone')?.classList.remove('over');
    document.getElementById('v-drop')?.classList.remove('is-over');
    handDrop(event, (files, handles) => top!.hvShell!.openDropped(files, handles));
  }, true);
}
