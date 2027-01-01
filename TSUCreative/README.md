# TSUCreative 0.1.0 · Minecraft 1.21.1 / NeoForge

Единственный регистратор **Tactics SU** — `tsucreative:tactics_su`. Без предметов и зависимостей от игровых модов. Встраивается через NeoForge JarJar, **не распаковывать классы** в родительский мод и не класть рядом второй JAR. С обеих сторон одинаково. Один участник приносит вкладку сам, при нескольких NeoForge выбирает один экземпляр общего артефакта `su.tactics:tsucreative` с диапазоном `[0.1.0,)`. Вкладка без видимых предметов скрывается штатным поведением CATEGORY.

## Подключить

1. Список в META-INF/neoforge.mods.toml участника (пример, замени mymod):

```toml
[modproperties.mymod]
tsucreative=["research:desk","research:laboratory","engineering:drive"]
```

Слева группа, справа **путь**, namespace берётся из modId. Порядок: research, engineering, geology, arms, ecology, other → modId → порядок списка. Первая запись побеждает при повторе. Никакого автоматического перебора реестра. Неизвестные группы, неверные, отсутствующие и отключённые feature flags предметы пропускаются. Только обычные стеки без данных. Не объявлять тестовые и технические предметы. Поиск через обычный output.accept (родитель и поиск). Не удалять существующие ванильные категории. Переходные списки: семь игровых предметов TSUEngineering и ключ TSUWrench, только если мод установлен и не объявил свой список. Даже пустой список полностью отменяет переходный. Наличие ключа в creative не даёт разрешения использовать его при выключенной настройке TSUWrench.

2. Для сборки вручную: [jarjar.py](jarjar.py) → embed(staging_dir, verified_jar) до упаковки. В Gradle — обычный jarJar с теми же координатами, диапазоном и фактической версией. Не ставить зависимость от TSUResearch. Проверять итоговый metadata.json, вложенный JAR и собственный TOML.

## Build / Сборка

Shared **Tactics SU** creative tab. Embed this library via NeoForge JarJar on both sides; do not install a second copy next to the parent mod. The example above declares item paths in the participant's namespace. The first entry becomes `mymod:desk`.

Use Linux or WSL, Python 3.11+ and JDK 25 on PATH. Install Minecraft 1.21.1 with NeoForge **21.1.262** in [Prism Launcher](https://prismlauncher.org/) first. The build verifies the [library checksums](../tools/neoforge-21.1.262.sha256); this build pin does not restrict the runtime to a single patch. No other mod is needed.

Из каталога TSUCreative в клоне TSUMods укажи путь к готовым библиотекам Prism. Нужны Linux или WSL, Python 3.11+ и JDK 25. Загрузки при сборке нет, TSUResearch не требуется.

```sh
java -version
javac -version
python3 -B build.py "/path/to/PrismLauncher/libraries"
```

Expected / Ожидается: `CreativeTest PASS`, then SHA-256 and `build/tsucreative-0.1.0.jar`. Reference with LF checkout and Temurin 25.0.5.1+2: `bc1646a2c87717724cb8245d154b565dc92e6b5bfa951dd073f5054e0e393533`.

[CreativeTest](test/CreativeTest.java) читает TOML синтетического мода, проверяет группы, исключения, дубли и выбор одной библиотеки настоящим JarJarSelector 0.4.1 с одной и двумя копиями метаданных. Это не запуск клиента. В игре сверить вкладку, поиск, отсутствие повторов и старые категории. При пустых слотах без видимых предметов вкладка скрыта.
