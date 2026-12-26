# SVC-VC Link control protocol v1

This protocol belongs to the optional TypeScript test harness. The NeoForge mod does not use a separate service.

JSON messages over a WebSocket authenticated using `Authorization: Bearer <BRIDGE_TOKEN>`. Every message contains `v: 1`, a nonnegative integer `seq`, and a `type`.

Supported types: `hello`, `snapshot`, `group.upsert`, `group.remove`, `member.upsert`, `member.remove`, `ack`, `error`.

```json
{"v":1,"seq":1,"type":"hello","serverId":"createvc","capabilities":["groups"]}
```
```json
{"v":1,"seq":2,"type":"group.upsert","group":{"id":"opaque-id","name":"Mining Crew","private":true}}
```
```json
{"v":1,"seq":3,"type":"member.upsert","groupId":"opaque-id","player":{"uuid":"00000000-0000-0000-0000-000000000001","name":"Steve"}}
```

`snapshot` carries `groups` and `members` arrays for future reconciliation. `ack` currently means only that the message passed validation, **not** that it was applied to Discord.

The first version is **control-plane only**. Future audio transport must carry speaker identity, Opus framing, timestamps, jitter buffering, and loop prevention. Do not derive identity from a display name.
