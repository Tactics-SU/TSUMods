# TSU Roxy Compat 0.1.3

Client-only NeoForge service for Roxy, Voxy and Acedium on Minecraft 1.21.1, Java 25. Install **only on the client** in place of any earlier TSU Roxy Compat. This is a loader service, not a regular mod with a neoforge.mods.toml. See the [notice](src/main/resources/META-INF/TSU-ROXY-COMPAT-NOTICE.md), [license](LICENSE) and [changes](CHANGELOG.md).

## Совместимость

- Проверки загрузчика NeoForge `21.1.262` / FML `4.0.45` сохранены. На входе reader обрабатывает только верхнеуровневый Fabric Voxy JAR из `mods/` и не подхватывает вложенные JAR.
- Вместо SHA четырёх модов проверяются интерфейсы Acedium и Sodium, три операции Roxy с framebuffer и ABI remapped Voxy: точки Mixin, поля резидентных/скрытых секций, `RoxyChunkBoundaryMask` и старый callback Voxy с несовместимой сигнатурой. Sodium проверяется и в обычном формате, и в Jar-in-Jar по идентификатору зависимости. Классы игры не загружаются на стадии проверки.
- Без Acedium или при отказе до remap discovery остаётся за Roxy. Если несовпадение обнаружено в результате remap, FML получает этот штатный результат без повторного вызова Roxy. Неизвестный callback не удаляется. То, что патч принят на этапе discovery, не доказывает применение Mixin или корректность кадров.
- Рабочие JAR не переписываются. Stock remap и локальный `tsu-roxy-voxy-*` временные и содержат чужие файлы; не прилагать их к релизу, диагностике для игроков или зеркалу.

## Build

Linux or WSL, Python 3.11+ and JDK 25. Use [Prism Launcher](https://prismlauncher.org/) to prepare Minecraft 1.21.1 with NeoForge 21.1.262 and 21.1.269 in separate instances with shared libraries (tests use FML 4.0.45 and 4.0.46). Set LIBRARIES to the shared libraries directory. Obtain the following exact input JARs separately. No dependency is bundled or downloaded by the scripts. Use the original files for these offline checks; **do not install them into a running game**.

- ROXY: [0.4.2.1](https://modrinth.com/mod/roxy/version/JJlkgYxJ)
- VOXY: [0.2.16-beta+1.21.11](https://modrinth.com/mod/voxy/version/H3w2nVdU)
- ACEDIUM: [0.4.2](https://modrinth.com/mod/acedium-sodiumized/version/S4wpnnLH)
- SODIUM_0813: [0.8.13](https://modrinth.com/mod/sodium/version/uMOpc5uV)
- SODIUM_0815: [0.8.15](https://modrinth.com/mod/sodium/version/npJ9iftz)

Укажи абсолютные пути в переменных выше. SHA в [build-lock.json](build-lock.json) фиксируют входы проверки, а не ограничения запуска. Из каталога мода с JAVA_HOME на JDK 25:

```bash
SCRATCH=$(mktemp -d)
JDK25_JAVAC="$JAVA_HOME/bin/javac"
JAVA25="$JAVA_HOME/bin/java"
python3 -B build.py --work "$SCRATCH/build" --out "$SCRATCH/tsu-roxy-compat-0.1.3.jar" \
  --javac "$JDK25_JAVAC" --libraries "$LIBRARIES" --roxy "$ROXY" --voxy "$VOXY" \
  --acedium "$ACEDIUM" --sodium "$SODIUM_0813"
python3 -B test.py --build "$SCRATCH/build" --work "$SCRATCH/test" \
  --artifact "$SCRATCH/tsu-roxy-compat-0.1.3.jar" --javac "$JDK25_JAVAC" --java "$JAVA25" \
  --libraries "$LIBRARIES" --roxy "$ROXY" --voxy "$VOXY" --acedium "$ACEDIUM" \
  --sodium "$SODIUM_0813" --sodium-0815 "$SODIUM_0815"
```

Expected: SHA-256 for `tsu-roxy-compat-0.1.3.jar` in SCRATCH, then discovery and contract checks including fallback for an incompatible callback. This is not a rendering test. Temporary remaps under SCRATCH are not distributable.

Используй новые имена `build` и `test` на повторе. В `src/compileOnly` — лишь объявления двух типов, которые Roxy предоставляет после remap. Они не упаковываются. Тест сам получает эталонный remap от настоящего Roxy reader из закреплённых входов; не нужен архив от старого прогона.
