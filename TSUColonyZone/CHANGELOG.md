# TSU Colony Zone

## 0.3.0

- Move marker and sign from the standalone Colony Zone tab to Tactics SU via embedded TSUCreative 0.1.0. No changes to saved zones, route filtering or protocol 3.

### Breaking Changes

- Removed the Pickup API v1 listener and SDK build/test arguments. Wrench 0.5.4 can still pick up the tagged marker, but not the signs. For sign pickup, update both sides to a Wrench with native Colony Zone dismantling before or alongside this update. Native breaking follows normal loot rules (no creative drop). Wrench remains optional.
- To restore legacy sign pickup with Wrench 0.5.4, use Colony Zone 0.2.2 on both sides. No world conversion required.

## 0.2.2

- Build with JDK 25 for Minecraft 1.21.1 and NeoForge 21.1.x starting at 21.1.249. MineColonies is required on both sides; Wrench remains optional.
