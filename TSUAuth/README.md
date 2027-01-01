# TSUAuth — Key-Based Login

0.3.0 source snapshot · [Русский](README.ru.md) · Minecraft **1.21.1**, NeoForge **21.1.249 ≤ version < 21.2**, Java **25** · [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)

TSUAuth protects exact, case-sensitive player names on a **dedicated offline-mode server with the whitelist enabled**. It keeps vanilla offline UUIDs, player data and permissions. The server gate is inactive in single-player and on online-mode servers. Players do not enter a password: the mod generates Ed25519 keys locally using Java's crypto provider. It does not use `~/.ssh`, `ssh-keygen`, an SSH agent or an external account. There is no extra network port or database service.

## Player: choose a key scope before connecting

Install `tsuauth-0.3.0.jar` in `<client-game-dir>/mods/`. Use your own launcher instance, profile and exact whitelisted name. In **Mods → TSUAuth → Config**, choose the scope for **new** logins; select **Done** to save.

| Client setting | What the choice means |
| --- | --- |
| **One for all servers** (default) | New names and addresses normally use one profile key. Even different player names can present the same public key to unrelated servers. |
| **One per server** | New addresses get separate keys; new names at the same address can still share a key. Use this before joining unrelated servers. Existing key choices are preserved, not rotated. |

In per-server mode, **Server address aliases…** accepts one `alternate = primary` per line, e.g. `lan.example = play.example:25565`. Put the address whose key you want to use on the **right**; an omitted port means `25565`. Use only alternate addresses of the **same trusted server**. No duplicate alternate, chain, cycle or override of a configured realm address. Delete a line to remove a custom alias. Choose **Done** in both screens. Aliases come from your profile, not from a server; changing one does not replace an already-used name/address key.

### Upgrading to 0.3.0: grouping addresses into key realms

There are no built-in endpoints anymore. Ordinary profiles need no file. If your previous distribution grouped addresses, install its `<client-game-dir>/config/tsuauth-realms.properties` with the update **before the first login**. Back it up alongside `.tsuauth/` when moving profiles. Without the original realm ID the client may select a different key and the server may reject the login. Restore the correct mapping instead of resetting the binding.

Example for pack authors (client only):

```properties
main = example:classic play.example lan.example:25565
```

The left side is a unique row name. The right side contains a stable realm ID and space-separated addresses of the **same trusted server**. Preserve the exact old ID and all addresses when migrating. Both key modes use these mappings, including for legacy lookups. A mapped address can be the target of an alias. The alias editor never writes this file.

Strict UTF-8 subset, up to 64 KiB: one group per line, no escapes or continuations, whole-line `#` comments. Row names and each half of a realm ID use 1–64 characters from `a-z`, `0-9`, `_`, `-`; the part after the colon starts with a letter. Default port: 25565. An empty file, duplicate address or conflict with a saved alias prevents key selection until corrected. A missing file means no realm mappings.

### Server verification

Upgrade **both ends together**. Protocol v2 does not fall back to v1. Existing player keys and world bindings are retained.

The client remembers the first proven server key fingerprint in `.tsuauth/known_hosts`, separately for each address and port, even for aliases. A key change stops login **before the player signs**. Compare the new SHA-256 fingerprint with the administrator over a separate trusted channel (`tsuauth info`), then accept and reconnect. Cancel keeps the old entry. Missing proof at a remembered address stops login too.

**Mods → TSUAuth → Config → Remember and check server keys** defaults to ON. OFF applies to the whole profile. It neither writes nor removes pins, does not permit v1 and never disables server-side player checks.

The two roles sign distinct messages covering the exact name, server key and fresh nonces from both sides. Private keys stay local. This is trust on first use, not SSH or transport encryption. It cannot protect first contact or prevent real-time relaying of the entire exchange. Shared public keys can link names. Player key selection stays local; the remote peer cannot name a key realm.

## Admin: choose how the first key is bound

1. Install the same JAR in `<server-dir>/mods/`. On the dedicated server, set `online-mode=false` and `white-list=true` in `<server-dir>/server.properties`. Run `whitelist add Nick` with the player's exact spelling. OP is not an exemption: disabling the whitelist denies protected logins rather than opening the server.
2. Set **one** `mode` entry in `<server-dir>/config/tsuauth-server.properties`. If the file is absent at protected startup it is created with `mode=automatic`. To require approval from the outset, set `mode=approval` **before accepting players**. Restart after editing; malformed existing settings stop protected startup. Changing mode affects unbound names only.

| Server setting | First valid proof for an unbound whitelisted name |
| --- | --- |
| `mode=automatic` (default) | The first key wins and is saved immediately. Anyone who gets there first can claim the name, **including an OP name**. Add names only when ready, or use approval. |
| `mode=approval` | The login is disconnected with a request ID. No key is bound until the admin approves that exact request. |

**Approval workflow:** The player sends their exact `Nick` and full `requestId` from the disconnect screen to the admin over a **separate trusted channel**. Verify who is contacting you and which request is theirs; never approve a name alone. From the **local server console or RCON**, run `tsuauth approve Nick requestId` with those two values. The server rechecks the whitelist. After approval the player must reconnect with the **same key**. For a bound name, either mode accepts only its existing key; a different key cannot open a replacement request.

Requests live in memory for **10 minutes from creation** and do not survive restart. Retrying with the same name/key returns the same live ID without extending it. Different keys can have concurrent requests: at most **4 per exact name, 128 server-wide**. At capacity a new request is rejected; it does not evict an existing one. Approving one clears all requests for that name. After expiry or restart, reconnect for a fresh ID.

### Commands (local console or RCON only, not in-game OP chat)

| Command | Result |
| --- | --- |
| `tsuauth info` | Active protocol, signature, mode, whitelist state and total binding/pending counts, or inactive status. |
| `tsuauth status Nick` | Whitelist and binding state, pending count for that exact name. It does not list request IDs. |
| `tsuauth approve Nick requestId` | Bind the key for the confirmed, unexpired request in approval mode. |
| `tsuauth reset Nick` | After saving, remove the binding and pending requests for that name, disconnect its admitted session and invalidate in-flight proofs. Does not change whitelist, UUID, inventory or OP rights. |

Use `reset` only after checking the owner's identity, e.g. if the private key was lost. Coordinate the next login: **automatic** makes the name first-come again; **approval** requires a new confirmed request. TSUAuth checks proof before vanilla's duplicate-login displacement and checks admission again at player placement.

## Backups, upgrades and another PC

- **Player:** Close the game and privately back up the whole `<client-game-dir>/.tsuauth/` (e.g. `<Prism-instance>/minecraft/.tsuauth/`). It is outside `mods/` and `config/`. `*.key` contains private material; `*.use`, `profile.ref` and `realm-*.ref` record key choices. Scope and aliases live in `.tsuauth/client-settings-v1.txt` under the game directory. Restore the **whole directory** to the new personal profile before connecting. Anyone with a copy can use its keys: never send it to an admin, post it, or include it in a shared instance, modpack or support archive.
- **From 0.1:** Keep the existing per-name key files and exact player name/address. The client prefers an existing choice or legacy key over a new scope key; a legacy key may seed that scope. Different existing bindings do **not** merge just because the default is now one profile key. Changing scope/aliases neither revokes old shared keys nor resets server records. A clean profile without a backup cannot reclaim a bound name by changing settings.
- **Server identity:** Back up `<server-dir>/.tsuauth-server/host.key` privately, separately from the world. Migrate it with the server; never distribute it. An absent directory initializes a new key pair. Restore a missing or damaged file inside an existing directory before startup.
- **Admin:** With the server stopped, back up `<world-dir>/tsuauth/bindings-v1.tsv` with the world, plus `<server-dir>/config/tsuauth-server.properties` for enrollment policy. The v1 registry retains exact names and **public** keys, not private keys or pending requests. Restrict write access and keep backups private. If the registry file is missing from an existing `tsuauth/` world directory or is malformed, protected startup stops. Restore a known-good backup; do **not** delete the directory as a repair: its absence initializes an empty registry.

## Build and standalone checks

In Prism Launcher, create a clean Minecraft 1.21.1 instance with NeoForge 21.1.249 and launch to the menu to prepare the libraries. Use the launcher’s shared `libraries` directory, not the instance game directory. No modpack is required.

From the project root, with Python 3, a JDK 25 and local **named** Prism libraries for NeoForge 21.1.249 and Minecraft 1.21.1 (POSIX shell):

```sh
JDK=/path/to/jdk25
python3 build.py "$JDK" /path/to/prism/libraries
jar=build/tsuauth-0.3.0.jar
"$JDK/bin/java" --class-path "$jar" test/MigrationTest.java
"$JDK/bin/java" --class-path "$jar" test/ExchangeTest.java
"$JDK/bin/java" --class-path "$jar" test/AdminTest.java
"$JDK/bin/java" --class-path "$jar" test/AuthTest.java "$(mktemp -d)"
```

The build output is `build/tsuauth-0.3.0.jar` (compiled classes, `src/main/resources/` and `LICENSE`). Use disposable test directories, never a real profile or world. These source-file checks do not exercise Minecraft networking, the GUI or RCON; verify those separately on an isolated server with independent profiles before deployment.
