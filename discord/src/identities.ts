/** Deterministic identity leases; this module does not log bots in or change Discord profiles. */
export type PlayerIdentity = { uuid: string; username: string };
export type BotSlot = { id: string; token: string };
export type Lease = { slotId: string; player: PlayerIdentity };

export class IdentityPool {
  private readonly slots: BotSlot[];
  private readonly leases = new Map<string, Lease>();
  constructor(slots: BotSlot[], maxIdentities = 30) {
    if (!Number.isSafeInteger(maxIdentities) || maxIdentities < 1) throw new Error("Expected a positive bot capacity");
    if (new Set(slots.map(s => s.id)).size !== slots.length) throw new Error("Duplicate slot ID");
    if (slots.some(s => !s.id || !s.token)) throw new Error("Invalid slot configuration");
    this.slots = slots.slice(0, maxIdentities).map(s => ({ ...s }));
  }
  assign(player: PlayerIdentity): Lease | null {
    const current = this.leases.get(player.uuid);
    if (current) {
      const updated = { slotId: current.slotId, player: { ...player } };
      this.leases.set(player.uuid, updated);
      return updated;
    }
    const occupied = new Set([...this.leases.values()].map(lease => lease.slotId));
    const slot = this.slots.find(s => !occupied.has(s.id));
    if (!slot) return null;
    const lease = { slotId: slot.id, player: { ...player } };
    this.leases.set(player.uuid, lease);
    return lease;
  }
  release(uuid: string): void { this.leases.delete(uuid); }
  reconcile(players: PlayerIdentity[]): Lease[] {
    if (new Set(players.map(p => p.uuid)).size !== players.length) throw new Error("Duplicate player UUID");
    const present = new Set(players.map(p => p.uuid));
    for (const uuid of this.leases.keys()) if (!present.has(uuid)) this.release(uuid);
    const assigned: Lease[] = [];
    for (const player of players) {
      const lease = this.assign(player);
      if (lease) assigned.push(lease);
    }
    return assigned;
  }
  view(): Lease[] { return [...this.leases.values()].map(l => ({ slotId: l.slotId, player: { ...l.player } })); }
  getToken(slotId: string): string | undefined { return this.slots.find(s => s.id === slotId)?.token; }
}

export function loadBotSlots(envValue: string | undefined): BotSlot[] {
  if (!envValue?.trim()) return [];
  const tokens = envValue.split(",").map(s => s.trim());
  if (tokens.some(s => !s)) throw new Error("Expected nonempty comma-separated bot tokens");
  if (new Set(tokens).size !== tokens.length) throw new Error("Duplicate bot token");
  return tokens.map((token, i) => ({ id: `bot-${String(i + 1).padStart(2, "0")}`, token }));
}
