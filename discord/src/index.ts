import { createServer } from "node:http";
import { timingSafeEqual } from "node:crypto";
import { WebSocketServer, WebSocket } from "ws";
import { Message } from "./protocol.js";
import { BridgeState } from "./state.js";
import { IdentityPool, loadBotSlots } from "./identities.js";

const token = process.env.BRIDGE_TOKEN;
if (!token || token.length < 32) throw new Error("BRIDGE_TOKEN must be at least 32 characters");
const host = process.env.BRIDGE_HOST ?? "127.0.0.1";
const port = Number(process.env.BRIDGE_PORT ?? "8765");
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error("Invalid BRIDGE_PORT");

const server = createServer((_req, res) => { res.writeHead(404).end(); });
const wss = new WebSocketServer({ noServer: true, maxPayload: 1024 * 1024 });
let active: WebSocket | undefined;
const state = new BridgeState();
const identities = new IdentityPool(loadBotSlots(process.env.DISCORD_BOT_TOKENS),
  process.env.DISCORD_MAX_IDENTITIES === undefined ? undefined : Number(process.env.DISCORD_MAX_IDENTITIES));
function reconcileIdentities(): void {
  const members = state.view().members;
  const leases = identities.reconcile(members.map(m => ({ uuid: m.player.uuid, username: m.player.name })));
  console.log(`Identity leases: ${leases.length}/${members.length} players assigned`);
}
function authorized(header: string | undefined): boolean {
  if (!header?.startsWith("Bearer ")) return false;
  const supplied = Buffer.from(header.slice(7));
  const expected = Buffer.from(token!);
  return supplied.length === expected.length && timingSafeEqual(supplied, expected);
}
server.on("upgrade", (req, socket, head) => {
  if (!authorized(req.headers.authorization)) {
    socket.end("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\n\r\n");
    return;
  }
  if (active?.readyState === WebSocket.OPEN) {
    socket.end("HTTP/1.1 409 Conflict\r\nConnection: close\r\n\r\n");
    return;
  }
  wss.handleUpgrade(req, socket, head, ws => wss.emit("connection", ws));
});
wss.on("connection", ws => {
  active = ws;
  state.reset();
  ws.on("message", (raw, binary) => {
    if (binary) { ws.close(1003, "JSON only"); return; }
    let parsed: unknown;
    try { parsed = JSON.parse(raw.toString()); } catch { ws.close(1007, "Invalid JSON"); return; }
    const result = Message.safeParse(parsed);
    if (!result.success) { ws.close(1008, "Invalid protocol message"); return; }
    const message = result.data;
    try {
      state.apply(message);
      ws.send(JSON.stringify({ v: 1, type: "ack", seq: message.seq, acknowledgedSeq: message.seq }));
      reconcileIdentities();
      console.log(`Applied ${message.type}; groups=${state.view().groups.length} members=${state.view().members.length}`);
    } catch (error) {
      ws.send(JSON.stringify({ v: 1, type: "error", seq: message.seq, message: error instanceof Error ? error.message : "Invalid state transition" }));
    }
  });
  ws.on("close", () => { if (active === ws) { active = undefined; state.reset(); identities.reconcile([]); } });
});
server.listen(port, host, () => console.log(`Control listener ws://${host}:${port} (foundation only)`));
