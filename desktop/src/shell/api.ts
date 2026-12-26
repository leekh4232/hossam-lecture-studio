// What the window's page (main.ts) does for the viewer in each tab's frame,
// as `top.hvShell`; the viewer's platform code calls it (src/platform/).
import type { Look } from '../platform/app-settings.ts';
import type { CastState } from '../platform/broadcast-state.ts';
import type { RecState } from '../platform/record-state.ts';
import type { PageView } from '../../upstream/pdf-viewer/src/viewer/pages.ts';
import type { PdfWorker } from '../../upstream/pdf-viewer/src/viewer/worker-client.ts';
import type { Script } from '../ink/drawing.ts';
import type { Drawn } from '../class/lines.ts';
import type { Written } from '../class/score.ts';
import type { OpenedDraft } from '../draft/load.ts';
import type { Opened } from '../lesson/load.ts';
import type { Stroke } from '../lesson/stroke.ts';
import type { Microphone, MicrophoneAsk } from './record.ts';
import type { Color } from '../../upstream/pdf-viewer/src/shared/protocol.ts';

/** What of a key Alt+숫자 is told by. */
export type TabKey = Pick<KeyboardEvent, 'code' | 'altKey' | 'ctrlKey' | 'metaKey' | 'shiftKey'>;
/** What of a key the recording's keys of 「단축키」 are told by. */
export type RecKey = TabKey & Pick<KeyboardEvent, 'key'> & { repeat?: boolean };

/** A tab as the viewers' top row shows it (platform/look.ts): its document's `name`, none for the first screen, and its file. */
export type TabInfo = { id: number; name: string | null; path: string | null; dirty: boolean; shown: boolean };

export interface Shell {
  /** 「화면 모양」, and whether 한 줄 정리's row of tools is folded; both the same in every tab (platform/look.ts). */
  readonly look: Look;
  setLook(look: Look): void;
  readonly folded: boolean;
  setFolded(on: boolean): void;
  /** The tabs in order, and what a press on one does: it shows, or closes as 문서 닫기. */
  tabs(): TabInfo[];
  showTab(id: number): void;
  closeTab(id: number): void;
  /** Whether the window is in full screen. */
  readonly full: boolean;
  setFull(on: boolean): Promise<void>;
  /** Prints what the viewer `frame` put in its #print-out (macOS), back once the print sheet closes. */
  print(frame: Window): Promise<void>;
  /** What the viewer `frame` shows now: the document `name` or none, whether it failed to open, and whether it has changes not saved. */
  report(frame: Window, state: { name: string | null; failed: boolean; dirty: boolean }): void;
  /** The document of `frame` is the file at `path` now, as after 다른 이름으로 저장. */
  moved(frame: Window, path: string): void;
  /** Opens a file dropped on a viewer that the app knows no path of (Windows) in a tab. */
  openHandle(handle: FileSystemFileHandle): void;
  /** Opens the files dropped on a tab's page (Windows) as 열기 does: by their paths, which WebView2 gives the app (drop_win.rs), else the PDFs only by their handles (`handles`, asked for as the drop came); tells of the files it does not open. */
  openDropped(files: File[], handles: Promise<FileSystemFileHandle[]>): void;
  /** Shows the Markdown of `frame` as Slidev slides or as text again, remembered for the document (DESIGN 「Slidev」 md 원본). */
  switchView(frame: Window, view: 'md' | 'slidev'): void;
  /** Whether the file at `path` is the document of another tab, which the user is then told of: 다른 이름으로 저장 does not write it. */
  inOtherTab(frame: Window, path: string): Promise<boolean>;
  /** Alt+숫자: shows the tab of that number, as for a key pressed in a page of its own (html/entry.ts); true when it is that key. */
  tabKey(event: TabKey): boolean;
  /** The keys of 「단축키」 for the recording, pressed in a page of its own (html/entry.ts); true when it is one. */
  recordKey(event: RecKey): boolean;
  /** 녹화 시작·끝, 일시 정지·다시 시작, and where the recording is (src/shell/record.ts). */
  recordToggle(): void;
  recordPause(): void;
  recordState(): RecState;
  /** The screen broadcast's toolbar button, as the menu's 「화면 방송」, and its state (src/shell/broadcast.ts). */
  castToggle(): void;
  castState(): CastState;
  /** The broadcast's key of `id` a page took on Windows (src/platform/os.ts); true when it is one. */
  castKey(id: string): boolean;
  /** 「AI와 대화」: opens an AI of this computer connected to the app's MCP (src/shell/ai.ts). */
  talkToAi(): void;
  /** 「영상 만들기」 of the lecture file at `path` (src/shell/lesson.ts). */
  makeLesson(path: string): void;
  /** Shows the video made of the lecture file at `path`, for the user to look at, in its tab. */
  finishLesson(path: string): void;
  /** Has the user give scene `id` of the draft at `path` another voice, in its tab. */
  voiceAgain(path: string, id: string): void;
  /** Asks for a microphone in a dialog of the window; null when there is none to be had (src/shell/record.ts). */
  askMicrophone(ask: MicrophoneAsk): Promise<Microphone | null>;
  /** Lets go of the microphone of the draft at `path` being read, whose tab is gone (src-tauri/src/lesson/voice.rs). */
  closeMicrophone(path: string): void;
  /** Ends the voice the computer makes for a draft whose tab is gone (src-tauri/src/lesson/speak.rs). */
  stopSpeaking(): void;
  /** Opens the file at `path`, which the app made, in a tab. */
  openFile(path: string): void;
  /** Reads the file at `path`, which the app made anew, again in its tab when there is one; false when it was left, as it has changes not saved. */
  reopen(path: string): boolean;
  /** The viewer `frame` has started. */
  ready(frame: Window): void;
  /** Shows 환경 설정 over the tabs: the app's, or `page`, as the md viewer's own (md/options.html). */
  openSettings(page?: string): void;
  /** Hides 환경 설정; the viewers take what changed. */
  closeSettings(): void;
}

/**
 * What the app's MCP reads of a viewer's document (src/shell/mcp.ts): the
 * page shown and how many (1 first; null where a document has none), the
 * text on screen, the text selected, and the whole text, of pages `from` to
 * `to` where it has pages; a viewer of Markdown has none, the app reads its file.
 * `pictures` are where the pictures on screen are, cut to what shows, in the
 * viewer's own pixels, of which the app reads the text (src-tauri/src/ocr.rs).
 */
export type Read = {
  where(): { page: number | null; pages: number | null; shownPages?: number[]; kind?: string };
  shown(): Promise<string>;
  selected(): Promise<string>;
  all?(from?: number, to?: number): Promise<string>;
  pictures?(): Promise<Picture[]>;
};

/** A picture on screen: left, top, width and height, and the page it is on where a document has pages. */
export type Picture = { rect: [number, number, number, number]; page?: number };

/** What the AI draws over a viewer's document, asked through the app's MCP (src/ink/drawing.ts). */
export type Draw = {
  play(script: Script): Promise<unknown>;
  erase(ids?: string[]): unknown;
  stop(): { drawn: string[]; cancelled: string[] };
  /** Everything the AI drew gone; whether there was anything. */
  clear(): boolean;
};

/** Where a document shows, and the lines on it, told in the lecture's units (docs/LESSON.md 「손으로 쓴 판서」), with the times of the viewer's own clock (`performance.now`). */
export type Telling = {
  place(page: number, click: number, at: number): void;
  /** False for a line that is not kept, as one written while paused. */
  line(line: Omit<Written, 't' | 'points'> & { points: Stroke['points'] }): boolean;
  gone(ids: number[], at: number): void;
};
/** What a viewer does for a class kept as a lecture (src/pdf/class.ts, src/html/class.ts). */
export type ClassView = {
  /** Tells of the class from now on: the bytes of the document, or none for one copied from its file. Fails with why it cannot. */
  begin(tell: Telling): Promise<Uint8Array<ArrayBuffer> | null>;
  /** Whether the document it began with still shows. */
  here(): boolean;
  /** Stops telling, once what changed so far is told. */
  end(): Promise<void>;
};

declare global {
  interface Window {
    /** Keeps a class of the document shown as a lecture; none for a document that cannot be one (src/shell/class.ts). */
    hvClass?: ClassView;
    /** PC판: what the PDF viewer tells while a class is kept (src/pdf/class.ts). */
    hvWatch?: {
      turned(): void;
      /** `paged` once pages came, went or moved. */
      edited(pages: number[], paged: boolean): void;
      /** A line was written on page `page`, 0 first; one that `fades` goes into no document. */
      wrote(page: number, line: Omit<Drawn, 'color'> & { color: Color }, fades: boolean): void;
      faded(): void;
    };
    hvShell?: Shell;
    /** PC판: the kinds of document the viewer's 「파일 열기」 lists (platform/files.ts). */
    hvDocTypes?: FilePickerTypes;
    /** PC판: opens a picked file as the app opens documents (platform/window.ts). */
    openApart?(handle: FileSystemFileHandle): Promise<unknown>;
    /** PC판: what each item of the menu bar does in the viewer (upstream main.ts). */
    viewerMenu?: Record<string, (arg?: string) => unknown>;
    /** PC판: opens a file handle in this viewer (upstream main.ts). */
    viewerOpen?(handle: FileSystemFileHandle): Promise<void>;
    /** PC판: 문서 닫기, asking about changes not saved first; true when it closed (upstream main.ts). `toOpen` when another takes its place. */
    viewerClose?(toOpen?: boolean): Promise<boolean>;
    /**
     * PC판: asks about changes not saved before the window closes, `asking`
     * running before the question shows (upstream main.ts). Null when the
     * document is kept open, else what to do once the window does close.
     */
    viewerLeave?(asking: () => void): Promise<(() => Promise<void>) | null>;
    /** PC판: writes a file into the downloads folder and gives it, named otherwise when there was one of that name; fails when it could not (platform/window.ts). */
    /** Hears when the viewer starts writing files, and when all are written: the app does not end meanwhile without asking. */
    hvWriting?(writing: boolean): void;
    saveDownload?(bytes: Uint8Array<ArrayBuffer>, name: string): Promise<FileSystemFileHandle>;
    /** PC판: whether no file is at `path` now (platform/window.ts). */
    fileGone?(path: string): Promise<boolean>;
    /** Does the menu bar's item `id` in this viewer (platform/menu.ts). */
    hvMenu?(id: string): void;
    /** Shows the look, the fold and the tabs as the window's page has them now (platform/look.ts). */
    hvLook?(): void;
    /** What the app's MCP reads of the document this viewer shows (src/shell/mcp.ts). */
    hvRead?: Read;
    /** What the AI draws over it (src/shell/mcp.ts). */
    hvDraw?: Draw;
    /** A lecture file in its tab (src/lesson/entry.ts), as the app's MCP and the window's page play it. */
    hvLesson?: {
      /** The lecture once it is checked and shows, or its errors do. */
      opened: Promise<Opened>;
      /** Plays from scene `scene` (0 first), with the subtitles on or off when that is said. */
      play(scene: number, captions?: boolean): void;
      /** Pauses it; where it was, or null when it was not playing. */
      pause(): { scene: string; at_ms: number } | null;
      /** Shows the video made of it (src/lesson/finish.ts). */
      finish(): Promise<void>;
      /** The path of the lecture while it has changes not saved, else null. */
      unsaved(): string | null;
      /** The scene whose question waits for the user's answer, or null. */
      asking(): string | null;
    };
    /** The draft of a lecture in its tab (src/draft/entry.ts), once it is checked and shows. */
    hvDraft?: Promise<OpenedDraft>;
    /** Shows where scene `id` of it is given another voice, or its script when it is not approved. */
    hvVoiceAgain?(id: string): Promise<void>;
    /** Whether the page takes a key itself now, ahead of the pens' and the recording's of 「단축키」: its voice being made, a question that waits. */
    hvTakes?(event: KeyboardEvent): boolean;
    /** The screen its voice is made on, as the app's MCP has it made. */
    hvSpeaking?: {
      /** Makes what has no voice in the one the user picked, and then the lecture when all are right. */
      start(): Promise<void>;
      /** Whether the user is being asked something, as whose voice it is, which opening it anew would take away. */
      asks(): boolean;
      /** Who gives it its voice, whether nothing goes on that has to end first, how far the computer is while it makes any, whether something waits for the user's answer, and what was last told of; null when it is not shown. */
      now(): { by: 'computer' | 'user'; idle: boolean; making: { done: number; of: number; left_ms: number } | null; waits_for_user: boolean; said: string } | null;
    };
    /** PC판: the PDF viewer's pages and worker, which the AI's drawing takes its places from (upstream main.ts, src/pdf/board.ts). */
    hvPages?: { view: PageView; worker: PdfWorker };
  }
}
