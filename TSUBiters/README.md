# TSU Biters 0.6.0-swarm-rc1

[English](#english) · [Русский](#русский) · [Build / Сборка](#build) · [Licenses](LICENSE) · [Credits](CREDITS.md)

## English

Four tiers each of biters and spitters, two hand-placed nests, spawn eggs and operator-controlled waves. No natural spawning or automatic pollution raids. This is a source snapshot of a release candidate, not a binary release.

Install one copy on **both** client and server: Minecraft 1.21.1, Java 25, NeoForge `[21.1.249,21.2)`. Compilation targets NeoForge 21.1.269. The range in metadata is not a test of every loader. Xaero's World Map is optional at runtime.

Try a disposable Creative world on Normal difficulty. With operator permission, run `/give @s tsubiters:biter_spawn_egg` and use the egg on the ground to spawn a big biter. Check `/tsubiters waves status` for the wave state without starting one. Wave commands require permission level 2. Start small: manual waves may temporarily keep chunks ticking outside player range. Large groups can stall on uneven terrain.

Classic is the default surface algorithm; Swarm Flow is experimental. See the [march API](src/main/java/su/tactics/tsubiters/api/MarchAlgorithm.java). Block breaking is **off in a fresh configuration**. Check `breakBlockingStructures` in existing server settings before testing. Back up saves before changing versions or removing the mod.

## Русский

Четыре тира кусак и плевунов, два вида устанавливаемых вручную гнёзд, яйца призыва и волны по команде оператора. Естественного появления мобов и автоматических рейдов от загрязнения нет. Опубликованы исходники кандидата, не игровой релиз.

Мод нужен **на клиенте и сервере**. Minecraft 1.21.1, Java 25, NeoForge `[21.1.249,21.2)`. Для сборки используется 21.1.269; весь диапазон не проверялся. Xaero’s World Map для игры необязателен.

В новом творческом мире на обычной сложности выполни `/give @s tsubiters:biter_spawn_egg` и нажми яйцом по земле — появится большой кусака. Команда `/tsubiters waves status` показывает состояние, не запуская волну. Нужен уровень прав 2. Ручные волны могут временно поддерживать активность чанков вдали от игроков. Большие группы иногда застревают на сложном рельефе.

По умолчанию выбран Classic, Swarm Flow экспериментальный. Пролом выключен в новой конфигурации, но на существующем сервере проверь `breakBlockingStructures`. Перед заменой или удалением мода сохрани копию мира.

## Build

Linux or WSL, Python 3.11+, JDK 25 on PATH. Start in this directory. No private modpack, model editor or generator is required.

1. Prepare a Prism Launcher installation of Minecraft 1.21.1 / NeoForge 21.1.269 so the named client, SRG and universal JARs exist. Use the launcher’s **libraries** directory, not the instance. The build checks the [pinned files](libraries.sha256).
2. Obtain [Xaero's World Map](https://www.curseforge.com/minecraft/mc-mods/xaeros-world-map) 1.47.0 for NeoForge 1.21.1 from its publisher. It is required for compilation only. MixinExtras is extracted from the verified NeoForge universal JAR. Neither dependency is bundled.
3. Replace both example paths. Use a Linux JDK in WSL.

Подготовь клиент Prism с Minecraft 1.21.1 и NeoForge 21.1.269, чтобы появились именованные библиотеки. В папке TSUBiters укажи каталог **libraries** лаунчера и путь к отдельному JAR Xaero’s World Map 1.47.0. Нужны Linux или WSL, JDK 25 и Python 3.11+. Скрипт проверяет SHA-256, не скачивает зависимости и не требует исходных моделей.

```sh
java -version
javac -version
python3 -B build.py /path/to/PrismLauncher/libraries /path/to/xaeroworldmap-neoforge-1.21.1-1.47.0.jar
```

Output / Результат: `build/tsubiters-0.6.0-swarm-rc1-public.jar`. Four offline checks cover breach costs, map state, network payloads and wave width without Xaero at runtime. They do not launch Minecraft or establish gameplay compatibility. Проверки не заменяют запуск игры. Не устанавливай одновременно две сборки TSUBiters.

## Licensing / Лицензии

[MITNC-1.0](LICENSE-CODE.txt) for software; [CC BY-NC 4.0](LICENSE-ART.txt) for TSU artwork, including the artistic geometry stored in Java. See [scope](LICENSE) and [attribution](CREDITS.md). The complete mod is not licensed for unrestricted commercial use.

Программная логика — MITNC-1.0. Художественные данные, включая геометрию в Java, — CC BY-NC 4.0 в пределах прав TSU. Разрешение на коммерческое использование всей сборки мода не предоставляется.
