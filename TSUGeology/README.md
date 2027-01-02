# TSU Geology — mod 0.25.0 / Survey 0.23.0 / Industrial 0.14.0

[Survey 0.23.0](SURVEY.md) — автономная экспериментальная разведка DEEP. `bash build-survey.sh`, затем `java -jar build/survey/Survey-0.23.0.jar`. No Minecraft installation needed. The historical Industrial simulator is unchanged.

Finite deposits in new Overworld chunks, field instruments, core drilling and physical excavation. The standalone industrial simulator shares the core but experiments with different ore bodies and depths. **Do not install the simulator as a mod.** This is a source snapshot, not a binary release. [MITNC-1.0](LICENSE) · [Changelog](CHANGELOG.md).

Мод для разведки и промышленной добычи. В игре остаётся профиль `playable` с железом, медью, углём и стартовыми полями. [Игровой DEEP](DEEP.md) — отключённый по умолчанию опыт для нового тестового мира с набором руд Craftoria. Не устанавливать в действующий мир.

## Build / Сборка

[Build inputs, commands and checks / Подробная инструкция](BUILD.md). Linux or WSL, JDK 25. For the standalone simulator, run `bash build.sh`, then `java -jar build/TSUGeology-Industrial-0.14.0.jar` on a desktop. It needs no game installation. Simulator UI and field guide are in Russian.

**Mod:** install matching versions on client and server: Minecraft 1.21.1, NeoForge `[21.1.249,21.2)`, Java 25, `tsugeology` 0.25.0. [Read the migration notes first](CHANGELOG.md). TSUCreative is embedded; do not install another copy. Jade, EMI and Xaero's World Map are optional. Start with a new test world. Back up the entire save before upgrading: removing the mod does not undo terrain changes or excavation. Old chunks are not repopulated. Do not change the generation profile partway through a world.

## Field test / Проверка

In creative, find the field guide on the Tactics SU tab. Right-click a block with the hammer to sample it. Use a powered survey station for a forecast, then a portable detector or vertical bore to check actual blocks. A negative core excludes only the sampled line. Operators can use `/tsugeo debug` in the Overworld for engineering diagnostics. Do not use the debug map for a blind trial.

В творческом режиме возьми полевой справочник на вкладке Tactics SU и открой ПКМ. Начни с молотка. Поставь готовую станцию MAG, EM, GR или (в DEEP) SEIS, запусти съёмку и скопируй измерения на ГП-1. Выбери курс, уточни максимум, пробури скважину РБ-1 и изучи ящик керна. Прогноз, фактическое измерение и историческая запись — разные данные.

**Excavation is destructive.** New EK-1 and RK-1 sites clear the front semicircle from 12 blocks above the console through console height before digging down. Ordinary buildings can be mined. Use the preview and an empty test site. ЭК-1 и РК-1 расчищают также деревья и обычные постройки перед машиной. Проверь контур и поставь отвод смешанного потока; полного буфера достаточно для остановки.

## Integration / API

DEEP grids are available on GP-1 and Xaero's World Map. Priority-1 ExcavationPlan candidates still use legacy sheets only. Cores are shared. Use [the public API](mod/api) only. [GroundPulse listener](tests/mod/Receiver.java) runs synchronously on the server game bus. Do not retain levels or request distant chunks. [Core reader](tests/mod/CoreReader.java) reads a sample, not the current world. For mining routes use [ExcavationPlan](mod/api/ExcavationPlan.java) with explicitly presented items on the server thread in the Overworld. [Independent consumer](tests/consumer/ExcavationClient.java) compiles against the built JAR. `OK` gives inclusive boxes, overlapping priorities use the maximum (3: observed, 2: interpolated, 1: candidate). `EMPTY` and `UNAVAILABLE` must not replace an existing plan. These are survey estimates, not permission to mine. [GeologyMap](mod/api/GeologyMap.java) exposes the last client map only.
