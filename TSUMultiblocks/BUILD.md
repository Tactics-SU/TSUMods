# Build / Сборка

Use Linux or WSL with Python 3.11+ and JDK 25 (`java` and `javac` on PATH). The script builds locally; it does not fetch dependencies. Use a short path to an isolated Prism library tree to avoid unrelated versions and command-line length limits. No other TSU mod or private modpack is needed.

1. Prepare [Prism Launcher](https://prismlauncher.org/) libraries for Minecraft 1.21.1 with NeoForge **21.1.269**. Finish loader installation first. The script expects the generated client and universal JARs under `net/neoforged/neoforge/21.1.269/`, the SRG client under `net/minecraft/client/1.21.1-20240808.144430/` and their libraries. This build pin does not narrow the runtime range.
2. Put the two NeoForge API inputs below in one directory. They are required to build the plugins and run tests but optional at runtime. SHA-256 checks in [build.py](build.py) apply to build inputs only.
3. From this directory run the commands below, substituting absolute paths. Use normal Python, not `-O`.

Для Linux или WSL нужны Python 3.11+, JDK 25, готовый каталог libraries из Prism с Minecraft 1.21.1 и NeoForge **21.1.269**, а также два файла ниже в отдельной папке. В игре EMI и Jade необязательны. Скрипт не скачивает зависимости и не требует других модов TSU. Из каталога мода выполни команды, подставив абсолютные пути. В WSL путь Windows вида `C:\Games` доступен как `/mnt/c/Games`.

- [EMI](https://modrinth.com/mod/emi/versions): `emi-1.1.24+1.21.1+neoforge.jar`
- [Jade](https://modrinth.com/mod/jade/versions): `Jade-1.21.1-NeoForge-15.10.6.jar`

```sh
java -version
javac -version
python3 -B build.py "/path/to/PrismLauncher/libraries" --mods "/path/to/api-jars"
```

Expected / Ожидается: offline checks pass, then SHA-256 for `build/tsumultiblocks-0.7.0.jar` and `build/mbexample-0.7.0.jar`. The latter is a separate test consumer only. Офлайн-тесты и вывод двух SHA-256 не заменяют проверку в игре. Второй JAR — только для демонстрации в тестовом мире.
