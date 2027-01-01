# TSU Frontier Core 0.1.3

A dedicated-server mod for a disposable combat scenario. Arm a GS-1 station, then start a survey. The first matching ground pulse requests one mixed assault against that station. Core neither spawns the attackers itself nor restores damaged blocks. **Do not test this on a persistent world.**

[Build and offline tests](BUILD.md) · [Русский](#русский) · [Changelog](CHANGELOG.md) · [MITNC-1.0](LICENSE)

## Requirements

- Minecraft 1.21.1, Java 25, NeoForge `[21.1.249,21.2)` (tested on 21.1.269). Install `tsufrontiercore` on the dedicated server only.
- The server also needs TSUGeology with `GroundPulse` (minimum 0.11.0) and TSUBiters with `Assault.start` (minimum `0.5.0-horde-waves.dev.n20.8.preview1`). Follow each mod's own client and library requirements.
- The reference combination is TSUGeology 0.18.0 and TSUBiters `0.5.0-horde-waves.dev.n22.scent4`. **The archived Biters RC1 does not provide this API.** A version number alone is not sufficient. At the time of this import the complete reference runtime is not publicly available. You can build and test Core without those mods, but cannot run the scenario with just this repository.

## Try the controller

Use a disposable Overworld with Normal difficulty and a loaded, assembled GS-1. Include `tsugeology:gs_console` in the Biters `raidMachineBlocks` list. Choose passable ground at the origin and deployment positions, with the console inside the deployment radius. For example, with a console at `(0, 72, 0)`, its shaker below and a clear approach from the south, run as operator (level 2):

```text
/tsufrontier status
/tsufrontier arm 0 72 80 0 72 4 0 72 0 50
/tsufrontier status
```

Without a preset, expect `OFF` and then `ARMED`. The arguments are origin, deployment, console and size (50, 75, 100, 150 or 200). Start scanning **after** arming. A matching pulse on the server thread in the current tick consumes the order before calling Biters. The console must still be loaded and active. Repeated pulses do not submit another order.

`ACCEPTED` means scheduled, not spawned. `REFUSED` may still have a series ID. If the result is `UNKNOWN`, check `/tsubiters waves status` and server logs before doing anything else. Core never retries. `/tsufrontier disarm` clears the order or receipt, not the attackers. The attempts counter lasts until server shutdown. A new manual order requires `OFF`.

The optional `config/tsufrontier-playground.txt` file containing exactly `north-bank-gs-200-v1` after trimming whitespace arms one order of 200 on server start. This is specific to the three fixed positions in [Frontier.java](src/Frontier.java), **not** the example above. The first valid station wins. Leave the file absent in other worlds. The mod does not include a map, a server reset service or a client.

## Русский

Серверный мод для одноразового боевого сценария. [Сборка и тесты](BUILD.md) не требуют других модов TSU. **Для игры** нужны совместимые TSUGeology и TSUBiters: проверены 0.18.0 и N22 scent4. Архивный RC1 не подходит. На момент переноса полный игровой комплект не опубликован. В репозитории нет готового мира и механизма его восстановления.

В отдельном тестовом мире без файла пресета `/tsufrontier status` покажет `OFF`. Укажи в `/tsufrontier arm` три позиции — старт, развёртывание и пульт ГС-1 — и размер группы. Пример выше предполагает собранную станцию в обычном мире, доступный подход с юга и `tsugeology:gs_console` в целях роя. После `ARMED` запусти сканирование. Первый подходящий импульс отправит один приказ. Принятый приказ ещё не означает рождение волны. При неизвестном результате сначала проверь `/tsubiters waves status` и журнал. `/tsufrontier disarm` не останавливает рой и не восстанавливает разрушения. Пресет трёх станций предназначен только для специальной сцены, не для постоянной игры.
