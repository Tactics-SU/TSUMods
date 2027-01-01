# Build / Сборка

Use Linux or WSL, Python 3.11+ and JDK 25 on `PATH`. No launcher, modpack or private repository is needed. To obtain the libraries, run the official [NeoForge 21.1.269 installer](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.269/neoforge-21.1.269-installer.jar) in a new empty directory. This step requires network access. Do not start the game server.

Для Linux или WSL нужны Python 3.11+ и JDK 25. Скачай установщик по ссылке выше в пустую папку. Из неё выполни команды ниже. Установщик скачает серверные библиотеки; запускать игру не нужно.

```sh
java -version
javac -version
echo '055acc0e97ab089923f47359a3d1395e11a5e571fe152ace0af1f27745d3696c  neoforge-21.1.269-installer.jar' | sha256sum -c - && java -jar neoforge-21.1.269-installer.jar --installServer
```

From `TSUFrontierCore`, pass the resulting **server** `libraries` directory. Only the nine entries in [libraries.sha256](libraries.sha256) go on the library classpath. The build itself is offline.

Из каталога `TSUFrontierCore` укажи путь к полученной серверной папке `libraries`, не клиентской. Скрипт проверит девять файлов по SHA-256, соберёт мод и запустит тесты без сети.

```sh
python3 -B build.py /path/to/server/libraries
```

Expect `Three GS triggers: first wins`, `Scene PASS` and a SHA-256 for `build/tsufrontiercore-0.1.3.jar`. Reference with Temurin 25.0.5.1+2: `080d1d0d2b78f7c618efd16272e0b9ebfd22bcace7354890ca2dd24e2fc89842`. The [test](test/SceneTest.java) runs against the packaged state machine with assertions enabled. It covers duplicate and reentrant calls, all three triggers, rejection, exceptions and reset. It does not launch Minecraft or test the behavior of another mod.

## Integration check / Проверка интеграции

The default build compiles two minimal [API declarations](compile-only/) separately. These describe only what Core calls. They are **not implementations**, are never packaged or used in the test runtime, and cannot replace the mods on a server. To compile without those declarations, provide both real mod JARs. The reference inputs below identify the integration check, not public downloads or runtime version locks.

Обычная сборка использует только объявления необходимых методов. Они не попадают в JAR и не заменяют настоящие моды. Если у тебя есть оба мода, проверь компиляцию с ними вместо объявлений. На эталонных входах обе сборки дают побайтно одинаковый JAR. Это не игровой тест.

```sh
python3 -B build.py /path/to/server/libraries --against /path/to/geology.jar /path/to/biters.jar
```

| Build check input | SHA-256 |
| --- | --- |
| TSUGeology 0.18.0 | `12fca34fae55021a503e2774dbc1ae80247928dad6665b9cde264069111d18b7` |
| TSUBiters 0.5.0-horde-waves.dev.n22.scent4 | `1339feec6737e912badeb471ad36e58f25425e525037c187e36b730ab981efa2` |
