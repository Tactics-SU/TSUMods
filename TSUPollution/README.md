# TSU Pollution 0.10.1

Minecraft 1.21.1, NeoForge [21.1.249,21.2), Java 25. Install on **both** server and clients. Models machine emissions, ventilation and smog. On a disposable world use `/tsupollution stats` as an operator to see the last update and totals. [API consumer example](observe/addon/Example.java).

Мод моделирует выбросы машин, вентиляцию и смог. Устанавливай одну версию на клиент и сервер. Для первой проверки в новом мире выполни от оператора `/tsupollution stats`: появятся показатели последнего обновления и суммарная статистика. В `core` — модель загрязнения, в `observe` — игровой мод и пример API.

## Display / Отображение

Mods → TSUPollution → Config: choose full smog, haze only or off. Ecology is **off by default**. With ecology enabled, polluted water turns green; grass and leaves fade to ash grey as the land loses capacity. Clean air restores water colour, not land health. Toggle both tints independently. No blocks are replaced.

Моды → TSUPollution → Настройки → Экология → Готово. В Xaero’s World Map нажми `H` для видимости и `Shift+H` для смены слоя: воздух → истощение → поглощающая способность. Серый на экологической карте означает отсутствие обследования. Для одной карты отключи обе окраски. Без растительности и открытого экологического слоя нет новых запросов почвы. Обновление вида после отключения постепенное.

## Addons / Аддоны

[API](observe/src/su/tactics/tsupollution/api/PollutionAPI.java) · [Example](observe/addon/Example.java) · [Changes](CHANGELOG.md). Use chunk X/Z and the server thread. Optional integrations must guard calls when the mod is absent.

- Since 0.9.0 (`[0.9.0,)`), listen for `PollutionAPI.DemandEvent` on `NeoForge.EVENT_BUS`. Use a unique namespaced ID per consumer. `Request.submit` in the example asks for 4 mass units per 1200 ticks, not 4 per step. Duplicate and unloaded requests are rejected. Keep accepted requests only until the same level’s `LevelTickEvent.Post` at LOW priority. Read the matching step after transport, credit `dose()` once and discard the request. Zero is a valid allocation; missing is not zero. Receipts expire at the next transport step and do not survive restart.
- `hotspots` returns recent release cells (4×4×4), not machines. Check age, intensity and `truncated`; entries are not sorted by intensity. `exhausts` reports vent signals, not the local remainder.
- Since 0.10.0 (`[0.10.0,)`), `land` reports damage (0–1) and healthy/effective capacity in mass per 1200 ticks, not actual uptake. `estimated` marks fallback data. The example skips this estimate.

## Build / Сборка

Use a complete clone of TSUMods (including [tools](../tools/neo262.py)), Linux or WSL, Python 3.11+ and JDK 25 on PATH. Prepare a clean Prism Launcher client for Minecraft 1.21.1 / NeoForge 21.1.262 first so its named client and SRG libraries exist. Point the first argument at Prism's **libraries** directory, not the instance. Obtain the files listed in [dependencies.sha256](dependencies.sha256) from their publishers, with the exact filenames, in a separate directory. Do not copy them into the source tree.

Из папки мода в полном клоне с каталогом `tools` укажи пути к библиотекам Prism (после подготовки клиента 1.21.1 с NeoForge 21.1.262) и к отдельной папке с модами из ведомости. Нужны Linux или WSL, Python 3.11+ и JDK 25. Сборка проверяет SHA-256 [библиотек](../tools/neoforge-21.1.262.sha256) и [модов](dependencies.sha256), ничего не скачивает и не запускает игру.

```sh
java -version
javac -version
python3 -B build.py /path/to/PrismLauncher/libraries /path/to/dependencies
```

Compile inputs / Для компиляции: use these **NeoForge** files (not bundled):

| Mod | Modrinth version / Версия |
| --- | --- |
| Xaero’s World Map | [1.47.0](https://modrinth.com/mod/NcUtCpym/version/SnQ4SoDe) |
| Mekanism | [10.7.19.85](https://modrinth.com/mod/Ce6I4WUE/version/5KzzycBT) |
| Modern Industrialization | [2.5.13](https://modrinth.com/mod/Gov5Dboq/version/MGepoMKK) |
| Tesseract API | [1.12.21](https://modrinth.com/mod/pHNT1iyc/version/oUfaQvnu) |
| Extended Industrialization | [1.16.5](https://modrinth.com/mod/CCM0U9YU/version/5yzbZ1iI) |
| Sable | [2.0.6](https://modrinth.com/mod/T9PomCSv/version/fg9dTRz9) |

Use the exact filenames in the manifest. These optional integrations are not required together at runtime. The script extracts the pinned libraries' nested compile inputs in a temporary directory. See [runtime metadata](observe/resources/META-INF/neoforge.mods.toml).

Output / Результат: `build/tsupollution-0.10.1.jar`. Expect PASS lines for the API example, ventilation, generator, combustion, air, ecology, demand, display and land checks, then the output path. These are offline checks, not a game launch. Test classes are not packaged. [MITNC-1.0](LICENSE).
