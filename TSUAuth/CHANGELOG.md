# TSUAuth

## 0.3.0

- Remember server keys by address, warn on changes and allow explicit replacement or optional client-side opt-out. The server fingerprint is available via `tsuauth info`.
- Retain player keys, aliases, optional realm configuration and world bindings. Back up the new server identity separately.

### Breaking Changes

Upgrade both ends together. Login protocol v2 requires fresh server and client proofs. There is no v1 network fallback. For rollback to 0.2.2, re-enable host checks and save settings before downgrading both sides (older clients cannot read the OFF marker). Keep the player keys, optional realm table, world bindings and server identity; do not restore an older world. See [migration and backups](README.md#backups-upgrades-and-another-pc).
