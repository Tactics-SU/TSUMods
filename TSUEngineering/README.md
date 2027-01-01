# TSUEngineering 0.8.0

Machine parts and a server-side API for other mods. Provides item inlets, Create shaft
and electric drives, FE inputs and suspended data cables. The consuming mod supplies
controllers, modules, access checks, recipes and progress. This source snapshot is not a release.

**Both sides:** Minecraft 1.21.1, Java 25, NeoForge [21.1.249,21.2), Create
(tested with 6.0.10) and [TSUMultiblocks](../TSUMultiblocks/README.md) 0.7.0+.
TSUCreative 0.1.0 is embedded via JarJar; don't install a separate copy.
Optional: Jade on both sides for drive diagnostics, FTB Chunks for claim checks
and TSUWrench for pickup. Do not install the pickup SDK as a mod.

[Build and tests](BUILD.md) · [Changes and downgrade notes](CHANGELOG.md) · [MITNC-1.0](LICENSE)

## Try a cable

In a disposable creative world place two junctions five blocks apart with a clear
path. Right-click each with the data cable to make one suspended span. Select
the first endpoint again to cancel a pending connection. A solid obstruction
interrupts transmission without deleting the span. Crossings are not junctions.
Creative spans do not refund cable.

## Integration / Подключение

Use [Engineering](src/Engineering.java) from `su.tactics.engineering.api`.
Register designs during common setup on both sides; do not generate IDs per placed
block. Runtime calls below belong on the server thread.

* **ИК-1, 4×4×4.** Implement [MachineController](src/MachineController.java).
  Use `registerModular` for each supported origin, with the layout's module first
  in the list. Install 1–8 modules of the same type, 1–4 item inlets and one
  outward-facing drive. The optional data port fits in the roof.
  Call `operate(controller, demand)` once per tick **instead of** `tick`, even
  when idle. Credit only `result().work()`. The caller consumes items; do not
  cache the borrowed input container. Use `modules` for passive inspection.
* **ИК-2, 6×4×6 (X,Y,Z).** Implement [NetworkController](src/NetworkController.java).
  Register each `centerBlueprint` with its Features profile and a count rule for
  1–8 sections. Use the same blueprint instance for inspection. One data port
  and one FE input, no drive. See the [compilable consumer](tests/CenterConsumer.java).

```java
// After checking permissions and demand; priceFE is positive for the whole tick.
PowerPayment payment = Engineering.pay(terminal, priceFE);
boolean served = payment == PowerPayment.PAID;
```

A repeated call with the same live pair and price in a tick returns the first
outcome, even after a refill. Do not call pay when idle. Use `power` for displays.
`network` lists reachable controllers, not authorized users. PARTIAL is incomplete;
LIMIT returns no peers. Neither state justifies deleting registrations.

### Настройки и ограничения

Серверный конфиг `tsuengineering-server.toml`: `electric.fePerModuleTick=32`,
`electric.capacityFE=25600`, `electric.ticksPerWork=0` (период контроллера),
`energyInput.capacityFE=800`. Простой бесплатен. Для восьми модулей нужен
полный платёж 256 FE за рабочий тик при стандартной цене. Питание подаётся
с наружной стороны. Линии данных не передают энергию или предметы.

Кабель крепится двумя ПКМ, до 24 блоков по прямой за пролёт. Порт данных и
крепление принимают по две линии, разветвитель — четыре. Неполная сеть
не доказывает разрыв: соседние чанки могут быть выгружены. Перед откатом
сними новые входы FE и разбери центры, проверь совместимость потребителя.
