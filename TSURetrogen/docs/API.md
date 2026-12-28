# TSURetrogen Java API — 0.3.1 (source snapshot)

Minecraft 1.21.1 · NeoForge 21.1.262 · Java 25. This API is server-side; it does not require the TSURetrogen JAR on players' clients.

Compile against the TSURetrogen JAR. For a required integration, declare a NeoForge dependency on `tsuretrogen` (version range `[0.3.0,0.4.0)`, side `SERVER`). If the integration is optional, check that `tsuretrogen` is loaded and keep references to its classes in a separate integration class. Do not copy or shade them.

```java
import su.tactics.retrogen.RetrogenApi;

// Inside your own validated server-side action:
var level = player.serverLevel();
var chunk = new net.minecraft.world.level.ChunkPos(targetBlockPos);
var result = RetrogenApi.apply(level.getServer(), level.dimension(),
        chunk.x, chunk.z, RetrogenApi.Mode.RESTORE);
if (result.status() == RetrogenApi.Status.APPLIED && result.blocksChanged() > 0) {
    // Settle the mana cost that your integration already checked or held.
}
```

[Compile-checked example with a mana hold](../examples/RestoreOnServerAction.java). Call on the Minecraft server thread after startup, not in chunk load/generation callbacks. An off-thread call is rejected; it does not enqueue work. If your event originates elsewhere, arrange a bounded callback on the server thread in your own mod and revalidate the action there. Do not call this method in a tick loop or automatically retry rejected events. Coordinates are *chunk* X/Z, each from −1,874,999 to 1,874,999; pass the actual server dimension key. TSURetrogen does not authenticate your player's event, check their mana, or provide a GUI.

## Administrator setup and modes

- **`NORMAL`** runs policy-allowed rules that have no entry in the ordinary per-rule ledger. It keeps existing ore/group vetoes and the normal durable `reserved` → `applied` protection; `empty` and `skipped_existing` can be recorded on a zero-block result. It never advances an `all`/`area` job. If every allowed rule already has an outcome, it does not replay them.
- **`RESTORE`** is **off by default**. Add the exact JVM option `-Dtsuretrogen.api.restoreEnabled=true` **before** `-jar` (or to the server's JVM options file), then restart. Remove it and restart to disable. The property is sampled when the server starts. No permission, event or argument from the calling mod can enable it. Only rules still allowed by current policy **and** recorded as `applied` in this chunk can be restored. `empty`, `skipped_existing` and legacy reservations are not proof of application. Presence of ore for an eligible rule does not veto its restoration, but an existing witness from a non-eligible member of a `skip_group_if_any` group still vetoes that group; an unresolved member refuses the plan. No ledger write, migration, job-progress update or marker change. This runs today's approved feature against today's block states, not a reconstruction of past changes. A mined-out air pocket stays air; restoration can only replace eligible stone already present.

Both modes require the dimension's existing policy, explicit review (coordinate or area), no policy exclusion and no current saved `all` exclusion at that coordinate, including while that job is paused or complete. They honor structure, Waystones and FTB Chunks safeguards where installed, including the policy's existing exact team exceptions. Neither mode accepts bypass flags. A job active or still draining anywhere on the server locks out the API; a persisted active manifest for the target dimension also refuses it. A selected `reserved` ledger entry is treated as an unresolved interruption and refuses either mode. A missing, invalid or unreadable safety input is never approval.

Only an already-loaded `FULL` chunk can be changed. No tickets, generation, neighbor reads or writes are requested by the API. Only the exact approved host palette intersected with dry non-ore stone (`c:stones`, stone, deepslate, netherrack or end stone) can be replaced; air, fluids, and block entities are excluded. The plan is checked against current chunk identity, snapshot, policy, protections, ledger and exclusions again before writes, and each host is checked immediately before its replacement.

Both modes share a server-wide budget: one admitted attempt per 10 server ticks, at most 32 approved rules, 512 blocks of world height, 1,024 proposed replacements, and bounded ore-shape computation. Over-budget plans are refused, not partially applied. Attempts are synchronous: these are work/throughput limits, not a guarantee of fixed wall-clock latency. `RESTORE` additionally has a **60-second** monotonic cooldown per server, dimension and chunk, starting when an attempt enters the work budget even if it writes nothing or is refused during validation. Off-thread, unloaded, disabled and other pre-admission refusals do not start it. The cooldown survives chunk unload/reload, not a server restart.

## Result and cost

`Result(Status status, int blocksChanged, long retryAfterMillis)` contains no internal paths or protection details. Only **`APPLIED` with a positive count** is success: commit your mana hold then, release it on everything else. `COOLDOWN` includes the remaining milliseconds rounded up; it is not an entitlement to mutate later. Other statuses have zero retry time.

| Status | Meaning |
| --- | --- |
| `APPLIED` | All writes and, in `NORMAL`, ledger finalization succeeded. |
| `NO_CHANGES`, `ALREADY_PROCESSED` | No block write; there were no applicable proposals or no pending normal rules. |
| `DISABLED`, `WRONG_THREAD`, `INVALID_TARGET`, `SERVER_UNAVAILABLE` | Restore disabled, wrong thread, invalid arguments/dimension, or the API is outside its usable server session. |
| `NOT_LOADED`, `BUSY`, `COOLDOWN`, `LIMIT` | Chunk is not loaded FULL, writer/job or throughput budget is busy, restore cooldown, or bounded plan was refused. |
| `PROTECTED`, `EXCLUDED`, `UNSUPPORTED`, `STALE`, `FAILED` | Guard/host/reservation refused, saved job exclusion, unsupported rule, changed inputs, or verification failed. No confirmed block writes; a normal reservation may already exist on an interrupted pre-write failure. |
| `INTERRUPTED` | A write was attempted but the attempt did not finish. The count is only the confirmed prefix; the last attempted write may be unconfirmed. The API locks out further calls until restart. Do not debit mana or retry automatically; have an operator inspect the chunk and ordinary ledger before restarting. No rollback is promised. |
