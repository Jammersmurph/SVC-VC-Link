import test from "node:test";
import assert from "node:assert/strict";
import { IdentityPool, loadBotSlots } from "../src/identities.ts";

const steve = { uuid: "00000000-0000-0000-0000-000000000001", username: "Steve" };
const alex = { uuid: "00000000-0000-0000-0000-000000000002", username: "Alex" };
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
