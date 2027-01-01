# TSUUnifiedFluids

NeoForge 1.21.1 mod that merges duplicate fluids from different mods (oxygen, steam, diesel, oil, honey, …)
into one canonical fluid.

## Upgrading from Unified Fluids 0.2.1 to 0.3.0

Replace `unifiedfluids-0.2.1.jar` with `tsuunifiedfluids-0.3.0.jar` **on both sides together**. Do not install both. The new mod ID and configuration channels use `tsuunifiedfluids`; old clients cannot join. The alias fingerprint domain changed too: compare actual mappings, not digest strings across versions. No fluid IDs are renamed by this upgrade.

Move the pack-managed rules from `config/unifiedfluids/pack.d/` to `config/tsuunifiedfluids/pack.d/` on both sides. Do not mix migration with changes to the mappings. If an old pack JSON has no new counterpart, startup stops rather than silently dropping a rule. Remove obsolete managed copies during the pack update.

Before the first startup rule snapshot the mod copies `config/unifiedfluids.json` byte-for-byte to `config/tsuunifiedfluids.json` **only if the latter is absent**. The original stays untouched. If both exist, only the new one is read. Deleting the new file while the old one exists triggers another import. Never put either personal file into Packwiz.

## How it works

For every rule `canon <= merged…`:

1. The merged mod's fluid, flowing fluid, liquid block, bucket and fluid type are **not registered**.
2. Their ids become **registry aliases** of the canonical entries (NeoForge `Registry#addAlias`).

Everything that looks a fluid up by id, such as recipes, tags, data maps, KubeJS scripts, quests, saved tanks and
chunks, or the merged mod's own `DeferredHolder`s, gets the canonical fluid instead. No recipe rewriting is needed.
Code inside the merged mod that compares against its own fluid constant (for example
`fluid == MIFluids.STEAM.asFluid()`) keeps working, because the constant now resolves to the canonical fluid.

Since 0.2.0 the server checks the client's locally installed registry aliases before world entry. Files can have different names, order or formatting; the **effective mappings** must match. This is a compatibility check, not remote configuration or player authentication. Restart Minecraft when changing rules; `/reload` cannot rebuild registries. A missing optional mod is not an error: without a canonical mod its group is inactive, and absent source mods contribute no aliases. TSUUnifiedFluids also runs by itself with zero active rules.

## Built-in rules

Priority: a fluid that is generated in the world or placeable wins, then Mekanism > Modern Industrialization >
PneumaticCraft > others. A rule is active only when the canonical mod is loaded.

| Canonical | Merged |
|---|---|
| `mekanism:steam` | MI, XyCraft |
| `mekanism:oxygen`, `mekanism:hydrogen` (fluid registry, not chemicals) | MI and Creating Space liquid oxygen/hydrogen if present (since 0.1.1) |
| `mekanism:heavy_water`, `mekanism:chlorine` | MI |
| `mekanism:sulfuric_acid` | MI, XyCraft |
| `mekanism:hydrogen_chloride` | MI `hydrochloric_acid` |
| `mekanism:ethene` | MI `ethylene` |
| `mekanismgenerators:bioethanol` | MI / PneumaticCraft `ethanol`, Create Crafts & Additions `bioethanol` |
| `mekanismgenerators:deuterium`, `tritium` | MI |
| `modern_industrialization:diesel`, `biodiesel`, `lubricant` | PneumaticCraft |
| `modern_industrialization:plant_oil` | PneumaticCraft `vegetable_oil`, Create Crafts & Additions `seed_oil` |
| `modern_industrialization:nitrogen` | XyCraft |
| `pneumaticcraft:oil` (world-generated) | MI `crude_oil`, XyCraft `crude_oil` |
| `the_bumblezone:honey_fluid_still` (world-generated) | Create, Extended Industrialization `honey` |

### Creating Space compatibility

Stock Creating Space **1.7.23** (`MU9ngpM5`) casts its liquid oxygen and hydrogen to Create's `VirtualFluid` when registering fluid interactions. When either CS source is actively merged, TSUUnifiedFluids widens the four affected casts and their `getFluidType()` calls to Minecraft's `Fluid`. The original interactions still register; methane, oxygen effects and other handlers are unchanged. This works without Modern Industrialization. Neither Creating Space nor MI is required.

0.3.0 checks the live `FluidInit.registerFluidInteractions()V` instructions, not a version or class hash. Exactly two sites per fluid must use matching casts and calls. Four `VirtualFluid` pairs are widened together; four `Fluid` pairs are left untouched. With either merge active, an unexpected or partially patched method fails before mutation. No CS rules active means no CS transformation. The adapter does not supply fork-specific data or backtank changes.

## Config

**Three layers:** built-in catalogue → pack-owned `config/tsuunifiedfluids/pack.d/*.json` → private `config/tsuunifiedfluids.json`. Install pack files on both sides; do not distribute or overwrite the last file via a pack updater. No pack directory is required. Pack files use `format: 1` and an explicit operation per rule:

```json
{
  "format": 1,
  "rules": [
    { "op": "extend", "canon": "mekanism:oxygen", "merge": ["example:liquid_oxygen"] }
  ]
}
```

`extend` adds to an existing group without copying the built-in list. An identical extension is idempotent. `set` defines/replaces a whole group; `disable` takes just `canon`. One set/disable per canon per pack layer. Independent extensions are combined, not ordered by filename. A conflicting claim (including a bucket, block, fluid type or flowing id) is rejected with the originating positions. Checking definitions precedes optional-mod filtering: absence is fine, malformed or ambiguous rules are not. An extension cannot silently re-enable a disabled built-in.

`config/tsuunifiedfluids.json` is created only if missing. Existing explicit `rules` win, `disabled_builtin_rules` concerns built-ins, and the local `disabled_rules` list disables a whole group including pack contributions. `set` and local disable for the same group are contradictory. Example local config (use lowercase namespaced IDs):

```json
{
  "use_builtin_rules": true,
  "disabled_builtin_rules": ["mekanism:steam"],
  "rules": [
    { "canon": "moda:acid", "merge": ["modb:acid", { "fluid": "modc:acid_still", "flowing": "modc:acid_flowing", "block": "modc:acid_block", "bucket": null }] }
  ]
}
```

* A plain merge id `ns:x` also suppresses `ns:flowing_x`, `ns:x_flowing`, block `ns:x`, bucket `ns:x_bucket` and fluid type `ns:x`.
  Use the object form when a mod names them differently; `null` disables one.
* Canonical block, bucket and fluid type are read from the registered canonical fluid; override them in an object if needed.
* A user rule with the same canon replaces the built-in rule, and a fluid merged by a user rule is removed from every built-in rule.
* If a canonical fluid turns out to be missing, the game refuses to start instead of silently losing the merged fluids.

## Caveats

* **Back up your world** before adding the mod or changing rules. Merged fluids are converted on load for good.
  Fluid blocks placed in the world become the canonical block, or air if the canonical fluid has no placeable block.
* Some mods cast their own fluid objects to a specific class. Those need a small compat mixin (Create honey ships
  one). Look for `ClassCastException` in the log when you add new rules.
* After merging, recipes that only converted one duplicate into another become no-ops and can be removed.

## Verification

This is the historical 0.3.0 source snapshot, **not a new release**. Use [Gradle 9.2.1](https://gradle.org/releases/) from a verified distribution on PATH, with JAVA_HOME set to JDK 21 (reference: 21.0.6). No wrapper is included. The build downloads plugins, mappings and NeoForge 21.1.249 for Minecraft 1.21.1 on first use. Both the client and the server need the mod. Back up worlds before testing a change in mappings.

From this directory, `gradle --no-configuration-cache build` runs the rule-set regression without optional mods. Expect `RuleSet regression checks passed` and `build/libs/tsuunifiedfluids-0.3.0.jar`. Use `--offline` only with a populated Gradle cache. To check the actual compatibility transform, supply the stock [Creating Space 1.7.23](https://modrinth.com/mod/creating-space/version/MU9ngpM5) JAR (SHA-256 `ba40b9bc2e74d595ed07788e7f9d3ca34822eccc8fe37d0315e849547facf882`):

```bat
gradle --no-configuration-cache creatingSpaceRegression --args="C:/fixtures/creatingspace-1.21.1-1.7.23.jar"
```

The check compares the **entire transformed class** to the four-site reference patch and verifies activation by rules, tolerance of unrelated class changes, idempotence, and rejection of mixed or incompatible instructions without partial edits. A second JAR path optionally checks the historical patched class. Neither fixture is loaded as a mod or bundled. Use absolute paths; the task runs in `build/`.

[Changes and migration](CHANGELOG.md)

## License

MIT © 2026 TSU (Tactics Su Universe). Free to use, modify and redistribute, including commercially; keep the copyright notice.
