# TSU Multiblocks 0.7.0

[0.7.0](CHANGELOG.md) · [Cuboids API](API.md#cuboids)

[Optional slots](API.md#optional-slots) — yellow frames show alternative positions, not mandatory blocks. In EMI left/right click the name for type or the ± number for quantity; ↻ switches groups.

[ExactBlueprint](API.md#exactblueprint) — full EMI layout snapshots for developers. Gadget import is not connected yet.

**Test chamber.** In a disposable world with `mbexample-0.7.0.jar` on both sides, use `/give @s mbexample:chamber`. Place it facing you one block above floor height. Build all twelve edges (including corners) from iron blocks. Fill faces with glass except for the controller and exactly one **waxed copper block**. Leave the inside empty. Outer width, height and depth each range from 4 to 16. The controller goes anywhere off the edges of a vertical face. It lights up on successful server inspection (every 10 ticking game ticks; unknown preserves the indicator). Aim at it and hold a part to keep the guide. Move the roof or a wall outwards, removing the old partition. No manual target or auto-building. In EMI left/right click X/Y/Z to increase/decrease preview dimensions only. Remove the controller before downgrading the demo; don't put this test mod in a live world.

[0.4.1](CHANGELOG.md): fixed Jade plugin loading on dedicated servers.

[0.4.0](CHANGELOG.md): reversed vertical rotation when left-dragging the EMI model.

[Roadmap](ROADMAP.md)

**0.3.1.** Machine authors can opt into a metallic click and sparks on assembly, shutdown sound and smoke on disassembly. Updating the library alone does not enable effects. The lamp example has no controller BE. See [contract](API.md).

[Русский](README.ru.md) · [API (English / русский)](API.md) · [Example mod](example/src/Example.java) · [License](LICENSE)

Shared structure validation and assembly guides for Minecraft 1.21.1, NeoForge [21.1.249,21.2), Java 25. Install **one** `tsumultiblocks-0.7.0.jar` on both sides alongside the consuming mods. No embedded copies, Create or Mekanism required. EMI and Jade are optional. No machines or persistent data of its own.

**Try it:** add the separate example JAR on both sides. Place a lodestone on a solid floor. Hold a fence, lantern or wrench nearby. On an empty anchor select Short lamp in the guide and press Esc. Place an oak or birch fence on the lodestone and a lantern above it. Wrong occupied cells are red. Aim at a ghost for the remaining count in Jade (HUD without Jade); use your Pick Block binding to select the material. Survival only selects existing items. Blocks are never placed automatically.

**EMI:** look up the anchor recipe. Drag with the left mouse button to rotate. Scroll over the 3D view to zoom in or out (50–400%). Right-click the view to reset rotation and zoom. Outside the view, the wheel keeps its normal EMI behavior. Click the bottom arrows for layers (* = all). Click the material name to cycle choices, ↻ or right-click the name to switch groups. The right column counts the entire selected arrangement; click it for the next page. It is an example, not a requirement to use that exact arrangement.

**Guide:** bind “Multiblock guide” under Miscellaneous (unbound by default). Aim at an anchor, open the panel and pin it to keep it selected in this world (visible within 24 blocks). Cycle filters, opacity and individual or cumulative layers. Esc saves display settings in config/tsumultiblocks-client.properties; pin and layer number are temporary. The bill is a full-layout snapshot at opening, counting main inventory and offhand only. It budgets a suggested arrangement, not the cheapest combination. If the shell has no free space for a required port, one replacement is budgeted; yellow marks possible sites. Orange arrows indicate rotation without buying another part. Red indicates an obstruction or invalid part.

**More EMI controls:** middle-drag to pan, F/S/T for front, side and top. Right-click the layer row for cumulative layers (+). Hover over a cell or material for linked highlighting. Green/red marks indicate inventory coverage of the entire example. ✓ toggles a completed model if provided by the author.

**0.3:** Tall lamp requires two matching fences instead of one. Auto detects a unique completed layout. Select ambiguous layouts in the guide; EMI lists separate tabs. Enable ports to see flow arrows and aim for label and side. Power the lodestone to test panel/Jade status independently of geometry.

**Upgrading:** manifests ending in `,0.4)` exclude 0.7.0. Get compatible consumers first. Update both sides together; never install two library JARs. See [API](API.md).

**[Build and dependencies](BUILD.md):** Python 3.11+, JDK 25, Prism libraries for NeoForge 21.1.269 and the pinned EMI 1.1.24 and Jade 15.10.6 JARs. Run from this directory:

```sh
python3 -B build.py /path/to/PrismLauncher/libraries --mods /path/to/minecraft/mods
```

The example compiles against the built library, not its sources. Offline tests exercise geometry, synthetic world observations, diagnosis and camera controls, not live game rendering or the mod loader. Output in `build/`. Do not distribute the example as part of the library.

Source available under LicenseRef-MITNC-1.0; see [LICENSE](LICENSE).
