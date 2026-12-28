# TSU Pollution 0.8.1-smog.1

Minecraft 1.21.1, NeoForge [21.1.249,21.2), Java 25. Install on **both** server and clients. Models machine emissions, ventilation and smog. On a disposable world use `/tsupollution stats` as an operator to see the last update and totals. [API consumer example](observe/addon/Example.java).

Мод моделирует выбросы машин, вентиляцию и смог. Устанавливай одну версию на клиент и сервер. Для первой проверки в новом мире выполни от оператора `/tsupollution stats`: появятся показатели последнего обновления и суммарная статистика. В `core` — модель загрязнения, в `observe` — игровой мод и пример API.

## Build / Сборка

Use a complete clone of TSUMods (including [tools](../tools/neo262.py)), Linux or WSL, Python 3.11+ and JDK 25 on PATH. Prepare a clean Prism Launcher client for Minecraft 1.21.1 / NeoForge 21.1.262 first so its named client and SRG libraries exist. Point the first argument at Prism's **libraries** directory, not the instance. Obtain the files listed in [dependencies.sha256](dependencies.sha256) from their publishers, with the exact filenames, in a separate directory. Do not copy them into the source tree.

Из папки мода в полном клоне с каталогом `tools` укажи пути к библиотекам Prism (после подготовки клиента 1.21.1 с NeoForge 21.1.262) и к отдельной папке с модами из ведомости. Нужны Linux или WSL, Python 3.11+ и JDK 25. Сборка проверяет SHA-256 [библиотек](../tools/neoforge-21.1.262.sha256) и [модов](dependencies.sha256), ничего не скачивает и не запускает игру.

```sh
java -version
javac -version
python3 -B build.py /path/to/PrismLauncher/libraries /path/to/dependencies
```

Compile inputs / Для компиляции: Xaero’s World Map, Mekanism, Modern Industrialization, Tesseract API, Extended Industrialization and Sable (exact versions in the manifest, not bundled). These optional integrations are not required together at runtime. The script extracts the pinned libraries' nested compile inputs in a temporary directory. See [runtime metadata](observe/resources/META-INF/neoforge.mods.toml).

Output / Результат: `build/tsupollution-0.8.1-smog.1.jar`. The build runs API consumer, ventilation, generator, combustion and air checks. Test classes are not packaged. [MITNC-1.0](LICENSE).
