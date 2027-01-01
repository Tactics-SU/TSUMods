# TSU Universal Wrench · Pickup API v1

This snapshot provides the **compile-only SDK**, not the runtime mod. The historical SDK version is independent of the runtime version. Do not put this JAR in `mods`, embed it, or ship its classes with your mod.

Здесь пока только SDK для компиляции. Это не игровой мод. Реализацию во время игры предоставляет Wrench. Не устанавливай SDK в `mods` и не включай его в свой JAR.

## Build SDK

On Linux or WSL, use Python 3.11+ and JDK 25 on PATH. First install Minecraft 1.21.1 with NeoForge **21.1.262** in a clean [Prism Launcher](https://prismlauncher.org/) instance to prepare the [pinned libraries](../tools/neoforge-21.1.262.sha256). No modpack or other mod is required. From this directory in a complete TSUMods checkout with LF line endings:

```sh
javac -version
python3 -B build_sdk.py "/path/to/PrismLauncher/libraries"
```

- Output: `build/tsuwrench-pickup-api-v1-0.5.1-plain-drop-local.jar`
- SHA-256: `35718511a5689bcb04d4ddfe0198354f14e74e00a512a87e89e9bbfc11aab3e0`

The build uses `--release 21` only to reproduce this historical SDK (class version 65). The [compile-time signature](sdk/signature/BreakTransaction.java) is excluded from the SDK. The script checks the exact JAR hash before replacing the output. Reference: Temurin 25.0.5.1+2, Python 3.13 on Linux.

Из каталога мода в полном клоне укажи путь к библиотекам Prism после установки Minecraft 1.21.1 и NeoForge 21.1.262. Сборка автономная. Цель Java 21 нужна только для побайтного повтора старого SDK. На сборку новых модов это не распространяется.

## Use

Add the generated JAR to your compile classpath only. Subscribe to [RegisterPickupAdaptersV1](src/main/java/su/tactics/tsuwrench/api/v1/RegisterPickupAdaptersV1.java) on your mod bus on both sides. For a simple block without a block entity, call `event.registerPlainDrop(blockId, itemId)` with your own registered IDs. For stateful blocks see [PickupAdapterV1](src/main/java/su/tactics/tsuwrench/api/v1/PickupAdapterV1.java) and [WrenchRemovalV1](src/main/java/su/tactics/tsuwrench/api/v1/WrenchRemovalV1.java). If Wrench is optional, isolate all API references in a bridge loaded only when a compatible runtime is present.

The historical SDK artifact retains its [MIT license](sdk/LICENSE). The current project source tree is provided under [MITNC-1.0](LICENSE). No changes to previously distributed versions.
