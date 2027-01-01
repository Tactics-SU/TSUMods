# TSU Claims Map 0.2.2

Server-only NeoForge mod for Minecraft 1.21.1. Renders shared FTB Chunks claim boundaries as one squaremap layer per world. Adjacent claims of the same owner merge; diagonal claims and holes remain separate. Clicking shows the escaped team or player display name.

**Privacy:** coordinates and names are public in `markers.json` even when the layer is hidden. Removing the mod does not revoke cached copies. Test on a private map first: claim two adjacent chunks, check that the inner edge disappears, rename the team and check the popup again after refresh. The bridge does not force-load chunks.

Только для выделенного сервера. Слой «Приваты FTB Chunks» объединяет соседние участки команды. Имена и координаты доступны через `markers.json` даже при выключенном слое. Перед установкой реши, допустима ли такая публикация. Проверь на тестовой карте два соседних чанка: граница между ними должна исчезнуть. После переименования команды дождись обновления и снова открой подсказку.

## Dependencies / Зависимости

Java 25, Minecraft 1.21.1, NeoForge [21.1.249,21.2). Use [FTB Chunks](https://www.curseforge.com/minecraft/mc-mods/ftb-chunks-forge) 2101.1.24 or newer, [FTB Teams](https://www.curseforge.com/minecraft/mc-mods/ftb-teams-forge) 2101.1.11 or newer and [squaremap](https://modrinth.com/plugin/squaremap) 1.3.2. The marker cache mixin targets this exact squaremap version. Build inputs also include [FTB Library](https://www.curseforge.com/minecraft/mc-mods/ftb-library-forge) 2101.1.40 and [Architectury](https://modrinth.com/mod/architectury-api) 13.0.11. Install runtime dependencies as required by those projects.

## Build / Сборка

Use a complete clone of TSUMods (including [tools](../tools/neo262.py)), Linux or WSL, Python 3.11+ and JDK 25 on PATH. Prepare a clean Prism Launcher client for Minecraft 1.21.1 / NeoForge 21.1.262 first so its named client and SRG libraries exist. Point the first argument at Prism's **libraries** directory, not the instance. Obtain the files listed in [dependencies.sha256](dependencies.sha256) from their publishers, with the exact filenames, in a separate directory. Do not copy them into the source tree.

Из папки мода в полном клоне с каталогом `tools` укажи пути к библиотекам Prism (после подготовки клиента 1.21.1 с NeoForge 21.1.262) и к отдельной папке с модами из ведомости. Нужны Linux или WSL, Python 3.11+ и JDK 25. Сборка проверяет SHA-256 [библиотек](../tools/neoforge-21.1.262.sha256) и [модов](dependencies.sha256), ничего не скачивает и не запускает игру.

```sh
java -version
javac -version
python3 -B build.py /path/to/PrismLauncher/libraries /path/to/dependencies
```

Output / Результат: `build/tsuclaimsmap-0.2.2.jar`. Runs DeveloperCheck (geometry, scheduling, snapshots and squaremap serialization), not a live web or server test. [MITNC-1.0](LICENSE).
