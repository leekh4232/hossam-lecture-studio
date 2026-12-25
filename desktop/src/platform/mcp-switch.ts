// The switch of the app's MCP server (src-tauri/src/mcp.rs) in 환경 설정
// (DESIGN 「AI 연결(MCP)」), which 「AI와 대화」 turns on too (src/shell/ai.ts).
// The pages are frames of one origin: a page that turns it tells the others
// by a channel, and each reads the state again from the app.
import { invoke } from '@tauri-apps/api/core';

/** The server as 환경 설정 shows it: whether it runs, and how an AI connects. */
export type McpState = { on: boolean; url: string; key: string; program: string; error: string | null };

const channel = new BroadcastChannel('hv-mcp');

/** Turns the server on or off, and tells the other pages. */
export async function setMcp(on: boolean): Promise<McpState> {
  const state = await invoke<McpState>('mcp_set', { on });
  channel.postMessage('changed');
  return state;
}

/** Calls `show` with the server's state now, and again whenever another page turns it. */
export function followMcp(show: (state: McpState) => void): void {
  const read = () => void invoke<McpState>('mcp_state').then(show);
  channel.addEventListener('message', read);
  read();
}
