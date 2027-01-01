# TSU Universal Wrench 0.5.4

Minecraft 1.21.1, NeoForge `[21.1.249,21.2)`, Java 25, **both sides**. Use only the runtime JAR in `mods`. Optional integrations include NuclearCraft, Modern Industrialization and Extended Industrialization. Picking up a machine depends on its state, permissions and loot behavior, not just its mod version.

Для клиента и сервера нужен один и тот же `tsuwrench-0.5.4.jar`. Не ставь SDK в игру. Для проверки в тестовом мире при включённом `enableOwnWrench` положи железные слитки в верхние углы и центр, палку в нижнюю центральную ячейку. Результат — один ключ. Shift + ПКМ по совместимому блоку пытается снять его с проверкой прав. Не проверяй перенос содержимого впервые на ценной машине.

## Build runtime

Use Linux or WSL, Python 3.11+, JDK 25 on PATH and a full TSUMods checkout with LF line endings. Install Minecraft 1.21.1 and NeoForge **21.1.262** in [Prism Launcher](https://prismlauncher.org/) first. Get the exact [three build inputs](dependencies.sha256) from [Mekanism](https://modrinth.com/mod/mekanism), [Modern Industrialization](https://modrinth.com/mod/modern-industrialization) and [NuclearCraft: Neoteric](https://www.curseforge.com/minecraft/mc-mods/nuclearcraft-neoteric/files). Put them in a separate directory. These pins are for compilation, not loading.

```sh
python3 -B build.py "/path/to/PrismLauncher/libraries" "/path/to/inputs"
```

Expected with Temurin 25.0.5.1+2 and Python 3.13: `build/tsuwrench-0.5.4.jar`, SHA-256 `070fd9e8540960f1e548556841456b4de1ccb788647b2e445e5fbd8e28acc6d2`. The offline build checks dependency hashes, JSON, class versions, archive integrity and the runtime implementation. It does not exercise in-game interactions.

## Developer SDK

The **compile-only SDK** below has its own historical version. Do not embed it or ship its classes with your mod.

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
