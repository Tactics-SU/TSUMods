# TSUResearch 0.7.0

Server-authoritative research for Minecraft 1.21.1. Gate recipes, not items. Queue technologies, run experiments at a desk or distribute independent parts across specialized labs. The optional control center accelerates processing; labs do not need it to work.

[Build and tests](BUILD.md) · [Пример цены и стадии](docs/CYCLE-070.md) · [Решения](docs/adr/README.md) · [Изменения](CHANGELOG.md) · [MITNC-1.0](LICENSE)

## Installation / Установка

Install matching versions on **both client and server**. Use Java 25, Minecraft 1.21.1 and NeoForge 21.1.249 or newer within 21.1.x. Required: [TSUEngineering](../TSUEngineering/README.md) ≥0.8.0 and [TSUMultiblocks](../TSUMultiblocks/README.md) ≥0.7.0 with their dependencies. TSUCreative is embedded. Optional integrations: FTB Teams, FTB Chunks, Modern Industrialization and TSU Universal Wrench. Never install the compile-only SDK as a mod.

Это самостоятельный мод `tsuresearch`. Не ставь вместе со старым аддоном к Researchd с тем же ID. В 0.7.0 изменился протокол меню — обнови обе стороны вместе. Старые цены и оплаченные циклы поддерживаются. Перед изменениями сделай резерв мира. Без FTB Teams прогресс общий для сервера, с ним — для команды. Автоматического переноса между режимами нет.

## Try it / Пример

In a fresh test world with commands enabled, put `tsuresearch-mechanical-demo.zip` in the world's `datapacks/` directory and run `/reload`. This example changes recipe access, including the vanilla piston. It is not a default tech tree.

1. В новом тестовом мире с командами подключи ZIP из [сборки](BUILD.md) через `datapacks/` и `/reload`. Поставь стол `/give @s tsuresearch:desk`, возьми две бумаги. До исследования рецепт поршня закрыт.
2. Выполни `/tsuresearch enqueue demo:mechanics`, проверь очередь через `/tsuresearch status`. Открой стол, удерживай кнопку работы. Ожидается два цикла по 40 единиц, расход по одной бумаге в конце цикла и открытие рецепта поршня.
3. Для второго опыта выполни `/tsuresearch grant demo:forming` (права оператора), затем `/tsuresearch enqueue demo:trial`. Дай себе один `tsuresearch:mechanical_pack`, две бумаги и одну красную пыль. За первый цикл уйдёт пакет, за второй — сырьё. Щелчок по строке стадии листает цены, но не меняет оплату. [Как проверить паузу и описать свою цену](docs/CYCLE-070.md).

## Для авторов сборок

Технологии лежат в `data/<namespace>/tsuresearch/technologies/*.json`. [Примеры](demo/data/demo/tsuresearch/technologies) задают дерево, специализацию, расходы и ID рецептов. Производственные рецепты пакетов определяет сборка. Проверяются конкретные пути исполнения: ручной крафт, ванильный автокрафтер и поддерживаемые процессы MI. Полученную машину можно использовать для открытых процессов. Автоматика работает для команды привата, вне привата — установщика. Ручная работа — для команды игрока.

ИК-1: внутри 4×4×4 поставь от одного до восьми однородных стендов. Подготовка зависит от комплекта, эксперимент ускоряется в √N раз при N-кратной нагрузке. Разные лаборатории могут работать над независимыми частями исследования. ИК-2: отдельный центр 6×6×4 с питанием FE и информационной сетью. Подключи лаборатории через терминал. В новом цикле сеть ускоряет только обработку, в старом — общую работу. Без игроков работа продолжается в тикающих чанках; мод не загружает их принудительно.

API: [RecipeAccess](src/RecipeAccess.java) и [ResearchAccess](src/ResearchAccess.java), пакет `su.tactics.research.api`. Вызывай на серверном потоке. На контроллер — один вызов tick за тик, поставщик возвращает фактическую работу и не меняет инвентарь. За один вызов API выполняется не больше одной стадии.

Графика TSU: исходная текстура контроллера создана генератором панелей TSUEngineering, остальные изображения генерируются [cameras.py](cameras.py). Сторонние игровые ресурсы не входят в исходники.
