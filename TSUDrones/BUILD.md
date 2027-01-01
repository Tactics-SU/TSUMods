# Build / Сборка

Use Linux or WSL, Python 3.11+ and JDK 25. No private modpack, other TSU project, server or launcher account is needed by the build script. It runs offline with the files listed below. These are build pins, not maximum supported runtime versions.

1. Prepare Minecraft **1.21.1** with NeoForge **21.1.269** in a clean [Prism Launcher](https://prismlauncher.org/) instance. Complete the loader installation so the generated NeoForge client and Minecraft SRG client exist. Use the launcher's `libraries` directory, not the instance's `.minecraft` directory. Only the paths in [libraries.sha256](libraries.sha256) are used.
2. Download these five NeoForge files into a separate directory, keeping the filenames below. FTB Chunks is required to compile the integration but optional in game. The build verifies every file against [dependencies.sha256](dependencies.sha256) or [libraries.sha256](libraries.sha256) before compilation.
3. Run the commands below from `TSUDrones/`. The second argument points to the five files, not a server installation.

Для сборки нужны Python 3.11+, JDK 25 и библиотеки Minecraft 1.21.1 с NeoForge **21.1.269**. Заверши установку загрузчика в чистом экземпляре Prism, скачай пять файлов в отдельный каталог и подставь оба пути в команду. В WSL, например, `C:\Games` доступен как `/mnt/c/Games`. Скрипт ничего не скачивает и не запускает игру. Если проверка SHA-256 не прошла, проверь версию, загрузчик и имя файла, не заменяй эталонный хеш.

- [curios-neoforge-9.5.1+1.21.1.jar](https://edge.forgecdn.net/files/6529/130/curios-neoforge-9.5.1%2B1.21.1.jar)
- [ftb-chunks-neoforge-2101.1.24.jar](https://edge.forgecdn.net/files/9594/476/ftb-chunks-neoforge-2101.1.24.jar)
- [ftb-teams-neoforge-2101.1.11.jar](https://edge.forgecdn.net/files/8724/782/ftb-teams-neoforge-2101.1.11.jar)
- [ftb-library-neoforge-2101.1.40.jar](https://edge.forgecdn.net/files/9650/381/ftb-library-neoforge-2101.1.40.jar)
- [architectury-13.0.11-neoforge.jar](https://edge.forgecdn.net/files/8492/726/architectury-13.0.11-neoforge.jar)

```sh
java -version
javac -version
python3 -B build.py "/path/to/PrismLauncher/libraries" "/path/to/dependencies"
```

Expected / Ожидается: `PASS: reservations across pilots, scarce slots, recall, repeated release, API result`, then the SHA-256 of `build/tsudrones-0.1.0.jar`. The build uses `--release 25`, checks class version 69 and runs [Check.java](tests/Check.java) with assertions enabled. These offline checks do not start a client or server.

Reference build: Temurin 25.0.5.1+2, Python 3.13.5, Linux, SHA-256 `9868090e93aaddbd6e1451df939c4fe473c3b54a898a42fe53fb9379386cc1a1`. The game was also tested on NeoForge 21.1.262. A different compiler or compression library may change the archive hash.
