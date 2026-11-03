import test from "node:test";
import assert from "node:assert/strict";
import { BridgeState } from "../src/state.ts";

const player = { uuid: "00000000-0000-0000-0000-000000000001", name: "Steve" };
const group = { id: "group-a", name: "Mining", private: true };
test("hello, snapshot, group lifecycle and reset", () => {
  const state = new BridgeState();
  assert.throws(() => state.apply({ v: 1, seq: 1, type: "group.upsert", group }), /hello/);
  state.apply({ v: 1, seq: 1, type: "hello", serverId: "createvc", capabilities: ["groups"] });
  state.apply({ v: 1, seq: 2, type: "snapshot", groups: [group], members: [{ groupId: group.id, player }] });
  assert.equal(state.view().members.length, 1);
  assert.throws(() => state.apply({ v: 1, seq: 2, type: "group.remove", groupId: group.id }), /Sequence/);
  state.apply({ v: 1, seq: 3, type: "group.remove", groupId: group.id });
  assert.deepEqual(state.view().members, []);
  state.reset();
  assert.equal(state.view().serverId, null);
});
test("snapshot validation is atomic", () => {
  const state = new BridgeState();
  state.apply({ v: 1, seq: 0, type: "hello", serverId: "createvc", capabilities: [] });
  assert.throws(() => state.apply({ v: 1, seq: 1, type: "snapshot", groups: [], members: [{ groupId: "missing", player }] }), /missing group/);
  assert.deepEqual(state.view().groups, []);
  state.apply({ v: 1, seq: 1, type: "snapshot", groups: [group], members: [] });
  assert.equal(state.view().groups.length, 1);
});
