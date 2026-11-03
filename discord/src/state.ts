import type { BridgeMessage } from "./protocol.js";

type Group = Extract<BridgeMessage, { type: "group.upsert" }>["group"];
type Player = Extract<BridgeMessage, { type: "member.upsert" }>["player"];
export type Membership = { groupId: string; player: Player };
export type StateView = { serverId: string | null; groups: Group[]; members: Membership[] };

/** Authoritative in-memory control state. Audio and Discord side effects are intentionally absent. */
export class BridgeState {
  private serverId: string | null = null;
  private groups = new Map<string, Group>();
  private members = new Map<string, Membership>();
  private lastSeq = -1;
  private helloReceived = false;

  reset(): void {
    this.serverId = null;
    this.groups.clear();
    this.members.clear();
    this.lastSeq = -1;
    this.helloReceived = false;
  }

  apply(message: BridgeMessage): void {
    if (message.type === "ack" || message.type === "error") throw new Error("Response message is not a state update");
    if (message.seq <= this.lastSeq) throw new Error("Sequence must increase within a connection");
    if (message.type !== "hello" && !this.helloReceived) throw new Error("hello must be first");
    switch (message.type) {
      case "hello":
        if (this.helloReceived) throw new Error("Duplicate hello");
        this.serverId = message.serverId;
        this.helloReceived = true;
        break;
      case "snapshot": {
        const groups = new Map(message.groups.map(group => [group.id, group]));
        if (groups.size !== message.groups.length) throw new Error("Duplicate group ID");
        const members = new Map<string, Membership>();
        for (const member of message.members) {
          if (!groups.has(member.groupId)) throw new Error("Member references missing group");
          if (members.has(member.player.uuid)) throw new Error("Player appears in multiple groups");
          members.set(member.player.uuid, member);
        }
        if (members.size > 30) throw new Error("30-player limit exceeded");
        this.groups = groups;
        this.members = members;
        break;
      }
      case "group.upsert":
        this.groups.set(message.group.id, message.group);
        break;
      case "group.remove":
        this.groups.delete(message.groupId);
        for (const [uuid, member] of this.members) {
          if (member.groupId === message.groupId) this.members.delete(uuid);
        }
        break;
      case "member.upsert":
        if (!this.groups.has(message.groupId)) throw new Error("Member references missing group");
        if (!this.members.has(message.player.uuid) && this.members.size >= 30) throw new Error("30-player limit exceeded");
        this.members.set(message.player.uuid, { groupId: message.groupId, player: message.player });
        break;
      case "member.remove":
        if (this.members.get(message.playerUuid)?.groupId === message.groupId) this.members.delete(message.playerUuid);
        break;
    }
    this.lastSeq = message.seq;
  }

  view(): StateView {
    return {
      serverId: this.serverId,
      groups: [...this.groups.values()].map(g => ({ ...g })),
      members: [...this.members.values()].map(m => ({ groupId: m.groupId, player: { ...m.player } })),
    };
  }
}
