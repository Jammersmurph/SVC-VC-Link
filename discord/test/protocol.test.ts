import test from "node:test";
import assert from "node:assert/strict";
import { Message } from "../src/protocol.ts";

test("accepts a valid group event", () => {
  assert.equal(Message.safeParse({v:1,type:"group.upsert",seq:1,group:{id:"a",name:"Mining Crew",private:true}}).success,true);
});
test("rejects unsupported versions", () => {
  assert.equal(Message.safeParse({v:2,type:"group.remove",seq:2,groupId:"a"}).success,false);
});
test("rejects unknown message types", () => {
  assert.equal(Message.safeParse({v:1,type:"audio.frame",seq:2}).success,false);
});
