// What the user is told before the code of a Slidev deck runs: of a deck in a
// tab (src/html/entry.ts) and of one in a lecture (src/lesson/load.ts), whose
// leaves are apart (src-tauri/src/slidev.rs, src-tauri/src/lesson/stage.rs).

/** The app's error of a deck whose code the user has not let run. */
export const ASKS = 'asks:run';

/** What runs with the deck `within` something, and what it may do. */
export const runsWith = (within: string) =>
  `${within} 든 코드(vite 설정, setup, 컴포넌트, node_modules)가 이 컴퓨터에서 실행됩니다. 실행된 코드는 내 파일을 읽고 쓰고 인터넷에 연결할 수 있으며, 앱이 막지 못합니다. 만든 사람을 믿을 때만 허락하세요.`;
