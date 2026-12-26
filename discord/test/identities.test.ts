import test from "node:test";
import assert from "node:assert/strict";
import { IdentityPool, loadBotSlots } from "../src/identities.ts";

const steve = { uuid: "00000000-0000-0000-0000-000000000001", username: "Steve" };
const alex = { uuid: "00000000-0000-0000-0000-000000000002", username: "Alex" };
test("capacity limits leases, not stored tokens or group membership", () => {
  const players = Array.from({length: 40}, (_, i) => ({ uuid: String(i), username: `player${i}` }));
  const slots = loadBotSlots(players.map(p => `test-${p.uuid}`).join(","));
  assert.equal(new IdentityPool(slots).reconcile(players).length, 30);
  assert.equal(new IdentityPool(slots, 35).reconcile(players).length, 35);
  assert.equal(new IdentityPool(slots, 50).reconcile(players).length, 40);
  assert.throws(() => new IdentityPool(slots, 0), /positive/);
});
test("stable leases, reuse and exhaustion", () => {
  const pool = new IdentityPool([{id:"a",token:"secret-a"},{id:"b",token:"secret-b"}]);
  assert.equal(pool.assign(steve)?.slotId, "a");
  assert.equal(pool.assign(steve)?.slotId, "a");
  assert.equal(pool.assign(alex)?.slotId, "b");
  assert.equal(pool.assign({uuid:"other",username:"Other"}), null);
  pool.release(steve.uuid);
  assert.equal(pool.assign({uuid:"other",username:"Other"})?.slotId, "a");
  assert.equal(pool.view().length, 2);
});
test("reconcile removes departed players", () => {
  const pool = new IdentityPool([{id:"a",token:"secret-a"}]);
  pool.assign(steve);
  assert.deepEqual(pool.reconcile([alex]).map(l => l.player.username), ["Alex"]);
});
test("rejects duplicate tokens and duplicate UUIDs", () => {
  assert.throws(() => loadBotSlots("x,x"), /Duplicate/);
  const pool = new IdentityPool([{id:"a",token:"secret"}]);
  assert.throws(() => pool.reconcile([steve,steve]), /Duplicate/);
});
