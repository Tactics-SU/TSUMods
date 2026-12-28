# TSU Geology — mod 0.8.0 / simulator 0.6.1

Finite mineral deposits in newly generated chunks, field sampling and a resource map. The mod and standalone simulator share `core/` and the playable profiles. The simulator is not a mod: do not put it in Minecraft's mods folder.

Месторождения в новых чанках, полевые пробы и карта ресурсов. Мод и симулятор используют общее ядро. Сначала пробуй на новом мире: удаление мода не откатывает уже созданные чанки. Симулятор запускается отдельно от Minecraft.

## Build / Сборка

Linux or WSL, JDK 25 (java, javac and jar on PATH), Python 3.11+ for the mod. Run from this directory. Use a fresh checkout for a clean build.

**Mod / Мод.** Minecraft 1.21.1, NeoForge [21.1.249,21.2), install the same version on both sides. Prepare Prism Launcher with NeoForge 21.1.269 and Minecraft 1.21.1 to obtain the named libraries. Pass the launcher's libraries directory, not the instance. Для сборки подготовь клиент Prism с NeoForge 21.1.269. Укажи каталог библиотек, а не папку экземпляра.

```sh
python3 mod/build.py /path/to/PrismLauncher/libraries
```

Output / Результат: `build/tsugeology-0.8.0.jar`. Runs map and probe checks. On a fresh test world as an operator run `/tsugeo debug`, then `/tsugeo hammer` with a free inventory slot. Right-click a block with the hammer, then press F8 with the hammer in hand. Для проверки включи диагностику, получи молоток указанными командами, возьми пробу по ПКМ и открой срез через F8.

**Simulator / Симулятор.** No Minecraft or mod dependencies. Build and run the headless checks, then start the GUI on a desktop. Для запуска графического интерфейса нужна рабочая среда с дисплеем.

```sh
bash build.sh
java -jar TSUGeology-0.6.1.jar
```

[MITNC-1.0](LICENSE).
