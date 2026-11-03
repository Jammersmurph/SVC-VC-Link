# Discord identity pool — preparation

The bridge now supports deterministic **in-memory identity leasing**. It does **not** log in to Discord, change guild profiles, create channels, or transmit voice yet.

## Configuration
`DISCORD_BOT_TOKENS` is an optional comma-separated list of **1–30** bot tokens. Never commit real tokens to GitHub or paste them into issue logs. Use a protected environment or secrets manager. Tokens are assigned stable internal slot IDs `bot-01` through `bot-30`.

Each active Minecraft player receives one available slot. Repeated updates retain the same slot. Slots return to the pool when players depart. When the pool is exhausted, the remaining players are unassigned; do not silently merge their audio.

## Server-specific profiles
When the Discord API integration is added, prefer changing the guild-specific nickname and avatar rather than global bot profiles. Verify the API permissions, supported avatar payloads and rate limits first. Do not use self-bots or automate application creation.

## Next implementation
1. Authenticate and connect one test Discord bot.
2. Implement channel lifecycle with explicit private-group access checks.
3. Add per-guild nickname/avatar updates with rate limiting.
4. Validate Discord voice receive/transmit and Minecraft SVC audio APIs.
5. Scale gradually from 2 to 30 bots.

**Do not provision 30 bot applications yet.** Two test applications are sufficient for the first live voice proof of concept.
