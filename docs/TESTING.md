# First live integration test

The current build is a **control-plane prototype**, not a voice bridge.

## 1. Install and run the Discord-side service

On a trusted machine with Node.js 22+:

```bash
git clone -b dev https://github.com/Jammersmurph/SVC-DVC-Link.git
cd SVC-DVC-Link/discord
npm install
npm run check
npm test
npm run build
export BRIDGE_TOKEN="$(openssl rand -hex 32)"
npm start
```

Do not share or commit the token. Listener defaults to localhost on port 8765. The Minecraft mod does **not** yet connect to this listener.

## 2. Expected behavior

The bridge should log that its WebSocket control listener started. Unauthorized WebSocket upgrades are rejected. Authenticated clients must send `hello` followed by a complete `snapshot`; valid messages receive acknowledgements.

## 3. Remaining implementation

- Implement the Minecraft Java WebSocket client and reconnection handling.
- Resolve the installed Simple Voice Chat API and register group lifecycle listeners.
- Implement Discord channel provisioning only after group privacy semantics are confirmed.
- Validate Discord voice receive and SVC audio injection before enabling audio.

## Security

Keep the listener bound to `127.0.0.1` when both components run on one host. If remote, put the endpoint behind TLS and private access controls; do not expose the raw listener to the Internet.
