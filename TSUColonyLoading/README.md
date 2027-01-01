# TSU Colony Loading 0.1.3-dev

Keep a MineColonies territory loaded while an eligible player is online. Install the same JAR on **both sides** with MineColonies, Minecraft 1.21.1, NeoForge `[21.1.249,21.2)` and Java 25. [License](LICENSE) · [Changelog](CHANGELOG.md).

## Build

Linux or WSL, JDK 25 and Python 3.11+. Install Minecraft 1.21.1 with NeoForge 21.1.262 in [Prism Launcher](https://prismlauncher.org/). Place [MineColonies](https://www.curseforge.com/minecraft/mc-mods/minecolonies/files) 1.1.1420, [Structurize](https://www.curseforge.com/minecraft/mc-mods/structurize/files) 1.0.839 and [BlockUI](https://www.curseforge.com/minecraft/mc-mods/blockui/files) 1.0.209 for 1.21.1 in a separate directory. Use the exact filenames in [classpath.sha256](classpath.sha256). From this directory with JAVA_HOME pointing to JDK 25:

```sh
out=$(mktemp -d)
python3 -B build.py "$out" --bin "$JAVA_HOME/bin" --libraries "/path/to/PrismLauncher/libraries" --mods "/path/to/inputs"
```

Expected: policy and ticket handoff checks pass and `tsucolonyloading-0.1.3-dev.jar` appears in the new output directory. No game is started. Recheck the Mixins and Town Hall screen when changing MineColonies.

## Проверка в игре

Поставь сборку с MineColonies на клиент и сервер. В тестовой колонии открой главную страницу ратуши первого уровня и нажми «Прогрузка чанков». По умолчанию прогрузка выключена. Включи её от имени владельца и проверь счётчики. **Прогрузка не защищает от набегов:** жители могут пострадать и в отсутствие игрока поблизости.

Владелец или администратор включает прогрузку. Нажатие на ранг переключает допустимые варианты: владелец, офицер и выше, друг и выше. Офицер по умолчанию поддерживает прогрузку, но настройки менять не может. Учитывается весь сервер, включая другие измерения. Пользовательские ранги не приравниваются к офицеру по номеру или тексту. После выхода последнего подходящего игрока — 1200 тиков ожидания; понижение в ранге или ручное выключение не даёт этой отсрочки.

Счётчики — целевое число, покрытие собственными и штатными билетами MineColonies, фактическая готовность чанков к тикам. Активность прогрузки не означает мгновенного перехода автомата MineColonies в ACTIVE. Текущая работа жителей зависит также от профессии, времени суток, снабжения и других условий игры. Выключение не отменяет загрузку от игрока, FTB, ванильных или штатных билетов. Соседние чанки движок может загружать дополнительно.

## Сервер

Файл `config/tsucolonyloading-server.toml` создаёт NeoForge. [Начальные значения](src/main/java/su/tactics/colonyloading/Settings.java). Нулевые квоты — **без ограничения**, не рекомендация для боевого сервера. При ненулевой квоте резервируется вся территория. Невместимая колония получает отказ; при нехватке остатка общей квоты действует очередь FIFO. Ограничение относится к целевым чанкам, не к дополнительным соседям. Общий бюджет выдачи по умолчанию 8 за тик. Для работы жителей оставь `force_entity_ticking = true`. Рекомендуется включить `default_minimum_rank` в разрешённый список.

Команды с уровнем доступа 2, ID ищется в измерении источника. Из консоли для другого мира: `execute in <измерение> run colonyloading status <id>`.

- `/colonyloading status [id]` — без номера показывает все измерения, `own` — только билеты этого мода. `handoff` — сколько уже удерживаемых чанков ждут замены истёкшего штатного билета. Они входят в `covered` и в очередь `pending`: сначала ставится свой билет, затем завершается штатное снятие; новые билеты входят в общий бюджет.
- `/colonyloading enable <id> [owner|officer|friend]` — записать настройку; допуск на следующем тике.
- `/colonyloading disable <id>` и `/colonyloading release <id>` — выключить и снять свои билеты.
- `/colonyloading reconcile <id>` — запросить сверку, в том числе общих квот. После ошибки разрешает повтор работы менеджера.

Настройки хранятся внутри NBT самой колонии под `tsucolonyloading`, схема 1. Билеты `ServerChunkCache.addRegionTicket` временные, отдельного типа, снимаются симметрично. Не пишутся в `ForcedChunksSavedData`, поэтому `/forceload query` не является диагностикой этого мода. Глобальная карта владельцев читается по измерению, а не с блоков ратуши. Штатные билеты приоритетны. В мире без игроков учитывается остановка тиков сущностей через 300 тиков. Mixin меняет результат `Colony.updateState` только для допущенной полностью готовой колонии с тиками сущностей.
