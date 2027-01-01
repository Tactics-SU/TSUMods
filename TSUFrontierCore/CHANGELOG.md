# TSUFrontierCore

## 0.1.3 · 2027-01-01

- Optional `north-bank-gs-200-v1` preset: arm one order of 200 at startup. The first valid pulse from any of three fixed stations selects the target. Without the preset the controller still starts OFF. Manual arming and disarming are unchanged.

## 0.1.2 · 2026-12-31

- Allow mixed groups of 150.

## 0.1.1 · 2026-12-30

- Allow mixed groups of 75 in addition to 50, 100 and 200. No change to world format, client or protocol.

## 0.1.0 · 2026-12-30

- Call `Assault.start` once on the first valid `GroundPulse` from an explicitly armed station. No automatic retries.
