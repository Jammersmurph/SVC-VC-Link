import { z } from "zod";

export const Group = z.object({
  id: z.string().min(1).max(128),
  name: z.string().min(1).max(100),
  private: z.boolean(),
}).strict();
export const Player = z.object({
  uuid: z.string().uuid(),
  name: z.string().min(1).max(16),
}).strict();
const Base = { v: z.literal(1), seq: z.number().int().nonnegative() };
export const Message = z.discriminatedUnion("type", [
  z.object({ ...Base, type: z.literal("hello"), serverId: z.string().min(1).max(128), capabilities: z.array(z.string()) }).strict(),
  z.object({ ...Base, type: z.literal("snapshot"), groups: z.array(Group), members: z.array(z.object({ groupId: z.string(), player: Player }).strict()) }).strict(),
  z.object({ ...Base, type: z.literal("group.upsert"), group: Group }).strict(),
  z.object({ ...Base, type: z.literal("group.remove"), groupId: z.string().min(1) }).strict(),
  z.object({ ...Base, type: z.literal("member.upsert"), groupId: z.string().min(1), player: Player }).strict(),
  z.object({ ...Base, type: z.literal("member.remove"), groupId: z.string().min(1), playerUuid: z.string().uuid() }).strict(),
  z.object({ ...Base, type: z.literal("ack"), acknowledgedSeq: z.number().int().nonnegative() }).strict(),
  z.object({ ...Base, type: z.literal("error"), message: z.string().max(500) }).strict(),
]);
export type BridgeMessage = z.infer<typeof Message>;
