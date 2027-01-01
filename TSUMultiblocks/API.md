# su.tactics.multiblocks.api · 0.7.0

**Inter-mod dependencies / Диапазоны версий зависимостей между модами.** Required BOTH. Minimum by API used / минимум по используемому API: base / база `[0.1.0,)`, 0.2 callbacks / обработчики `[0.2.0,)`, Features `[0.3.0,)`, AssemblyFeedback `[0.3.1,)`, Cuboids `[0.5.0,)`, ExactBlueprint `[0.6.0,)`, Optional slots / группы мест `[0.7.0,)`. No upper bound without evidence of incompatibility. Pin exact versions and SHA for builds and QA, not as runtime gates. Old manifests ending in `,0.4)` reject 0.4.0 despite unchanged API.

## Optional slots

**RU.** С 0.7.0 для группы равнозначных мест «воздух или одна из деталей» используй `Cell.part` с одним `Option.air("empty")` и одинаковым набором ролей деталей на каждом месте. Каждая роль типа обозначает один и тот же материал во всей группе. Не используй `Option.block(..., Blocks.AIR)`. Для строгой пустоты по-прежнему нужен `Cell.air`. Пустота не может быть якорем.

**EN.** Since 0.7.0, model interchangeable air-or-part slots with `Cell.part`, one `Option.air("empty")` per slot and the same set of material roles throughout the group. Each type role must identify the same material across the group. Do not use `Option.block(..., Blocks.AIR)`. Keep `Cell.air` for mandatory clearance. An anchor cannot be optional.

```java
// Add these cells to the casing before creating the Blueprint and Entry.
var empty = Option.air("empty");
var a = Option.block("module_a", blockA);
var b = Option.block("module_b", blockB);
var keys = new HashSet<String>();
for (int i = 0; i < 8; i++) {
    String key = "slot_" + i;
    keys.add(key);
    var pos = inside.get(i); // former module position first
    cells.add(i == 0 ? Cell.part(key, pos, a, b, empty) : Cell.part(key, pos, empty, a, b));
}
var types = Set.of("module_a", "module_b");
var rules = List.of(
    Features.Rule.count("example.module_count", keys, types, 1, 8),
    Features.Rule.exclusive("example.mixed_modules", keys, types));
Features.register(entry, new Features.Profile(name, rules, ports, selected, status));
```

**RU.** Регистрируй через Features.register на обеих сторонах до проверки. Ровно один count с явными ключами на непересекающуюся группу; empty в types не включать. exclusive с тремя аргументами запрещает смешение только внутри группы. Старая двухаргументная форма глобальна. Используй разные ключи сообщений; переводы задаёт потребитель. Группы независимы от остальных правил: не связывай их произвольными предикатами с оболочкой, не назначай их ролям Limit или Port. На каждом размере нужны те же ключи. Без регистрации проверка схемы с такими ячейками — ошибка контракта (IllegalArgumentException), а не запасной режим работы.

Выбранный воздух — действительное совпадение: `detail.match().isAir()` после проверки на null; `positions("empty")` не является списком модулей. Для подсчёта суммируй positions по ролям типов. Препятствие даёт OBSTRUCTED с позицией, нарушения группы — RULE с ключом сообщения без выдуманной позиции, в том числе при неполном корпусе. При UNLOADED не делай выводов. Для интерфейса `OptionalParts.groups(plan)` и `Group.hint` по подробностям, индексированным по ключу, возвращают дефицит и свободные места; Suggestions.choose не назначает группе фиксированную позицию. В EMI количество меняется в порядке образца, затем по порядку схемы. ExactBlueprint.Selection содержит роль для каждого места, layout преобразует выбранную пустоту в AIR без модели и без разрешения на снос.

**EN.** Use Features.register on both sides before inspection. Require one count with explicit keys per disjoint group; omit empty from types. Three-argument exclusive prevents mixing only within the given keys; the old two-argument overload is global. Supply distinct translated messages. Keep groups independent of arbitrary casing predicates, ports and Limit roles. Keep the keys stable for every size. Inspecting unregistered optional slots is a contract error (IllegalArgumentException), not a fallback mode.

Air is a match: check `detail.match().isAir()` after the null check. Sum positions for material roles only, not `positions("empty")`. Obstructions report OBSTRUCTED at the cell; group failures report RULE with the message key and no invented position, even on a partial shell. Do not infer anything from UNLOADED. Use `OptionalParts.groups(plan)` and `Group.hint` with details indexed by cell key for the deficit and free candidates; Suggestions.choose does not force any slot. EMI fills preset positions first, then blueprint order. ExactBlueprint.Selection retains each slot role; layout converts selected air to AIR without a model or permission to clear blocks.

## ExactBlueprint

**RU.** С 0.6.0 виджет модели EMI реализует `ExactBlueprint.Source`. В клиентском потоке вызови `snapshot()` у конкретного виджета: это вся текущая раскладка, независимо от камеры, слоя и готовой модели. Вне EMI доступен `capture(id, shape, choices)`. Выбор фиксирует роли ячеек, не инвентари, данные BE или состояние мира. Для воспроизводимости функции модели и правила зарегистрированных схем должны быть чистыми и совпадать на обеих сторонах.

**EN.** Since 0.6.0 the EMI model widget implements `ExactBlueprint.Source`. Call `snapshot()` on that widget on the client thread for the entire current selection regardless of camera, layer or finished view. Outside EMI use `capture(id, shape, choices)`. A selection freezes cell roles, not inventories, block entity data or world state. Registered models and rules must be pure and identical on both sides.

```java
// Client: source is the recipe's ExactBlueprint.Source.
ExactBlueprint.Selection selected = source.snapshot().selection();
// Server: reconstruct from decoded id, shape and roles, not client block states.
ExactBlueprint exact = ExactBlueprint.resolve(selected);
for (var tile : exact.layout(Direction.EAST)) {
    BlockPos relative = tile.offset(); // controller = (0,0,0)
    var model = tile.model();          // Optional<BlockState>, PART only
}
```

**RU.** Selection: ID, Shape (null для фиксированной схемы), полная карта ключ PART → роль. На серверном потоке resolve сверяет реестр, форму, варианты, квоты и правила; неверный выбор — IllegalArgumentException. Адаптер сам ограничивает вход до декодирования, проверяет доступ и обрабатывает ошибки. min/max — включительные локальные границы, size включает опоры; origin — локальный якорь. layout принимает горизонтальный фасад. AIR требует пустоты без расчистки, SUPPORT — готовой опоры, пропущенные координаты не трогать. model вычисляется для фасада по зарегистрированному варианту; если первый совпавший по matches вариант не выбранный, это ошибка схемы. Проверяй model() всех деталей до передачи результата. Это не разрешение на установку. Сетевого обмена, кнопки и записи в библиотеку гаджета пока нет.

**EN.** Selection: ID, Shape (null for fixed recipes), complete PART key → role map. On the server thread resolve validates registry, shape, alternatives, quotas and rules; invalid selections raise IllegalArgumentException. Adapters bound input before decoding, enforce access and handle errors. min/max are inclusive local bounds, size includes supports; origin is the local anchor. layout takes a horizontal front. AIR requires empty space without clearing, SUPPORT requires existing support; omitted coordinates are untouched. model evaluates the registered choice for that front; the first matching option must be the selected one, otherwise the recipe is invalid. Check model() for all parts before handing off the result. This does not authorise placement. No transport, button or gadget library writes yet.

Верхняя граница — только при доказанной несовместимости. Версии и SHA сборки и QA фиксируй отдельно. При переходе на 0.4.0 обнови потребителей с прежним ограничением `,0.4)`: их TOML блокирует загрузку, хотя API не изменился.

## 0.3.1 · [AssemblyFeedback](src/api/AssemblyFeedback.java)

**Opt-in / явное подключение.** Calling consumers require BOTH `[0.3.1,)`. No automatic effects for existing entries. No extra registration, client mod or saved data.

```java
// Controller BE: one instance per machine, never static or serialized.
private final AssemblyFeedback feedback = new AssemblyFeedback();

// Server-side hooks, each in its own lifecycle method:
feedback.placed(level);                                 // setPlacedBy
feedback.observe(level, plan, anchor, front, geometry);  // once per server tick
feedback.removed(level, plan, anchor, front);            // onRemove, block replaced
```

Use the actual structural Inspection.Status, not demand or operating state. VALID after INVALID plays a metallic click and electric sparks. INVALID after VALID plays a shutdown sound and smoke. Ordinary first observation, UNLOADED and gaps in game ticks reset silently. Calling placed on a real placement only allows a start if the first observation is VALID on the same or following tick. Call removed before BE removal only on actual block replacement, never on a property update, unloading or setRemoved. It stops only after a recent VALID observation. No polling, block lookups or work effects. Use a fresh instance when changing machine identity.

Для вызовов нужен BOTH `[0.3.1,)`. Один экземпляр на BE контроллера, без NBT и общей карты. Только серверный поток. После реальной установки вызови placed: если контроллер поставлен последним, первый VALID в тот же или следующий тик даст щелчок и искры. Не вызывай placed при загрузке. Передавай в observe один фактический результат геометрии за тик, не результат каждого запроса порта. Обычный первый снимок, UNLOADED и пропуск тиков устанавливают исходное состояние без звука. INVALID → VALID включает эффект, VALID → INVALID даёт звук отключения и дым. При смене блока вызови removed до удаления BE с прежней схемой и ориентацией, но не при смене свойства, выгрузке или setRemoved. Учитывается VALID текущего или предыдущего тика.

ИК-1: приоритет — результат проверки сборки до проверки снабжения. BUSY, остановка, перегрузка, холостой ход, дефицит и работа сами по себе не разборка. Если причина недоступности неизвестна — UNLOADED. Не выводить состояние из начального IDLE. Не дублировать собственные эффекты ГС-1.

## 0.3 · [Features](src/api/Features.java) · [Example](example/src/Example.java)

## Cuboids

[API source](src/api/Cuboids.java) · [complete consumer / готовый пример](example/src/Chamber.java) · [offline checks / проверки](tests/CuboidChecks.java)

```java
// Common setup on both sides; family, controller, front function and profile supplied by the mod.
Cuboids.register(family, new Multiblocks.Entry(family.initial(), controller,
    frontOf, controller, stack -> false, level -> true), profile);

// Server thread, whenever the controller needs a fresh result:
var m = family.inspect(level, anchor, front, Inspection.Availability.TICKING, last, false);
if (m.result().status() == Inspection.Status.VALID) {
    var boundsMin = m.shape().min(anchor, front);
    var boundsMax = m.shape().max(anchor, front);
    var ports = m.result().positions("port");
    // Check ownership and live block entities in the consumer before doing work.
}
```

**RU.** Один ID и один профиль на семейство. Задай для X/Y/Z включительные `Axis(min,max,step)` (3–64, максимум достижим шагом; проверенный пример 4–16), для каждого сочетания размеров хотя бы одну допустимую позицию. `Shape(width,height,depth,x,y)`: наружные размеры, контроллер в (x,y,0) внутри боковой грани вне рёбер. Ограничения позиции — чистый предикат. В EMI берётся первая разрешённая позиция для показа, в мире положение выводится из стен. `Pattern` возвращает ячейку с указанными координатами; задай варианты по региону, лимиты по форме. Ключи правил профиля и используемые роли должны существовать для всех форм, первая раскладка корректна. Минимальный образец используется для индекса ингредиентов EMI и поиска по предмету (дополнительные инструменты — Entry.tool).

**Обязательное условие распознавания:** shell распознаёт все допустимые блоки наружных граней, включая порты, и ни один разрешённый внутренний блок. За контроллером — внутренняя ячейка. От неё первые пересечения с оболочкой влево, вправо, вниз, вверх и назад однозначно задают пять расстояний. Ближе нет стены, дальше эта стена стала бы недопустимой внутри. Далее проверяются ВСЕ ячейки, ориентации, правила и квоты. Внешние соседи не присоединяются. Одинаковый материал внутри и на стене без различимого состояния не поддерживается. Для подсказок frame распознаёт отличимый материал рёбер (или всегда false). Пока нет всех стен, ориентиры — рёбра фасада и задней грани на высоте/оси контроллера. Конфликт подсказок сохраняет предыдущую форму. Это оценка, а не знание замысла игрока.

Передай last=null вначале, затем предыдущую форму того же контроллера и направления. Для проекции библиотека делает это сама. INVALID — только диагностика, UNLOADED — пауза, не разборка; незамкнутый корпус может требовать видимости до предела поиска. В работе используй только VALID. Границы включительные, `shape.contains(anchor,front,p)` проверяет объём, не роль или владение портом. Для эффектов передавай фактический статус, при разборке используй прежнюю рабочую геометрию. Потребитель отвечает за частоту проверки, состояние и синхронизацию машины. Библиотека не загружает чанки и не хранит данные мира.

**EN.** Register one ID and profile per family. Use inclusive `Axis(min,max,step)` ranges (3–64, aligned endpoints; demo tested at 4–16); every dimension combination needs a legal pivot. `Shape(width,height,depth,x,y)` uses external dimensions and a non-edge anchor at (x,y,0) on a vertical face. Provide a pure pivot filter, a region-based cell pattern at the supplied position, and limits per shape. Keep profile rule keys and roles valid across sizes, with a legal first-choice preset. EMI uses the first legal pivot for illustration only. The minimum sample supplies EMI ingredients and held-item discovery; Entry.tool can extend activation.

**Required invariant:** shell recognizes all legal face blocks including ports and no legal interior states. From the interior cell immediately behind the controller, the first shell hits left, right, down, up and back force unique boundaries: a nearer wall is absent and a larger box would contain forbidden shell material. A full cell, direction, rule and quota check follows. Adjacent boxes are not merged. Use a distinct edge predicate frame (or always false) for incomplete front and rear rib hints. Contradictions retain the previous shape. No manual target or world edits.

Pass null initially, then the previous shape for this controller and facing. Projection tracks its own hint. Only VALID authorizes geometry; INVALID is diagnostic, UNLOADED suspends work without disassembly. Open shells may need visibility to the search limit. No chunk loads. Bounds are inclusive; contains tests volume, not role or ownership. Consumers own scheduling, BE checks, synchronization and operational state. For disassembly effects keep the last working geometry.

## Fixed plans / Фиксированные схемы

**Migration / переход.** Features requires BOTH `[0.3.0,)`. Upgrade all dependent manifests, build/QA pins and both sides together. No 0.2 installation needed. Existing signatures retained. Check exhaustive switches: new `Inspection.Error.RULE` for opt-in rules. The 0.2 notes below are historical.

Для прямого перехода с 0.1.x или 0.2.0 обновить TOML, SHA сборки и стендов всех потребителей и обе стороны вместе. Проверить исчерпывающие switch по Error: для новых правил добавлен RULE. Прежние схемы не требуют профиля. Ниже раздел про 0.2 — исторический.

- Register **either** Multiblocks.register(entry) **or** Features.register(entry,profile) on both sides. One unique plan ID per variant. Profile.name is a translation key. Client priority: exactly one selected predicate returning true (conflict stops preview), manual choice, sole visible variant, unique VALID geometry. No guessing on ties. Consumers select the server plan themselves; Features.resolve is a pure selection helper, not a way to authorize work.
- Регистрируй Entry один раз на обеих сторонах: через Multiblocks либо Features с профилем. Каждая форма имеет свой ID и ключ перевода имени. Приоритет клиента: выбор потребителя (при конфликте нет проекции), ручной выбор, единственная видимая схема, единственная собранная. Серверный план выбирает потребитель, не клиент.
- Rule predicates receive an immutable map of PART cell key → matched role. Use pure functions. same compares roles (encode material or tier in the role), count sums allowed roles over named cells (empty set = all; repeat per section), exclusive allows at most one distinct listed role. With custom Rule the cell set identifies highlights. Use distinct translation keys. Rules run on complete part assignments in both scan modes. RULE: key and pos null, role carries the translation key. Limits and rules must accept the preset. Features.valid checks a full assignment, not world state. Features.complete is bounded (512 search steps plus initial and default checks); empty means no verified proposal, not proof of impossibility. No solution is required for server verification.
- Чистые предикаты Rule получают неизменяемую карту ключ PART → роль при полном наборе деталей. same сравнивает роли, count суммирует роли на указанных позициях (пусто — все; на каждую секцию своё правило), exclusive запрещает разные перечисленные роли одновременно. Для своего Rule укажи ключ перевода и позиции подсветки. Используй разные ключи сообщений. Проверка работает и без Detail. При RULE ключ и позиция null, перевод находится в Issue.role. Пример схемы обязан удовлетворять правилам. valid проверяет раскладку, не мир; complete ограничен 512 шагами поиска плюс начальные проверки. Отсутствие предложения не доказывает невозможность и не влияет на сервер.
- Port binds a role to a label key, item icon, IN/OUT/BOTH and outward face from front (use distinct roles for different sides). Profile.selected and status are optional **client-only calls** on common-safe code; read already synchronized data only, no loading or mutations. Status lines never change geometry. EMI shows reference SOUTH. No capabilities or working state are owned by this library.
- Port — роль, ключ названия, значок предмета, поток и внешняя грань от front. Для разных сторон используй разные роли. selected и status необязательны, вызываются на клиенте, но регистрируются общим кодом. Читай только доступное синхронизированное состояние. Рабочие сообщения не меняют геометрию. EMI показывает ориентацию SOUTH. Ресурсы и работа принадлежат потребителю.

[Roadmap](ROADMAP.md)

**0.1 → 0.2:** existing signatures preserved. Old manifests exclude this version. Consumers using only 0.1 APIs can widen to `[0.1.0,)` after testing the minimum and the current version. New API users require `[0.2.0,)`. Client setup, one callback per ID per feature:

- `Visuals.onError(id, (detail, front) -> ...)`: optional localized Component for a faulty occupied PART; return null for default hints. No world writes.
- `Visuals.registerDiagram(id, (graphics, planId) -> ...)`: optional EMI completed view, not a world renderer. Camera and clipping already applied; draw centered at zero in block units, +Y up, +Z toward the viewer at front view. Balance the pose stack. Does not require EMI types.

**Переход 0.1 → 0.2:** старые сигнатуры сохранены, но прежний TOML исключает новую версию. После проверки минимальной и текущей версий старый потребитель может расширить диапазон до `[0.1.0,)`. Новые функции требуют 0.2.0. В client setup отдельно по ID схемы: `Visuals.onError` возвращает локализованный Component для ошибочной занятой детали либо null для стандартной подсказки; `Visuals.registerDiagram` рисует готовую модель в EMI без зависимости от его типов. Камера и отсечение уже применены, центр — ноль, единица — блок, Y вверх, Z к зрителю при виде спереди. Сохраняй баланс pose и не меняй мир.

[Example / пример](example/src/Example.java) · [Dependency / зависимость](example/resources/META-INF/neoforge.mods.toml) · [Sources / исходники](src/api/)

## English

Add the library JAR to your compile classpath and declare **required**, BOTH, `[0.5.0,)` for the combined demo (`[0.3.0,)` for Features alone) in neoforge.mods.toml under your own mod ID. No shading. Public surface: api and api.client only. Preserve public signatures and semantics; breaking changes require explicit approval and migration instructions. Use the same version on both sides.

Register once on both sides from common setup enqueueWork, after blocks are registered. Use your namespace. Multiple entries may share an anchor as described above. Entry.front reads a horizontal outward direction from the real anchor, icon is the EMI result, tool adds held activation items, visible filters client levels. The wrench tag c:tools/wrench and mekanism:configurator are built in. Holding a part keeps the nearby projection active. Avoid using very common blocks as anchors. No client types in common registration.

A Blueprint uses unique local positions and cell keys. X is viewer's right facing the machine, Y up, Z inward. origin is the local anchor cell, not necessarily zero. AIR is strict; SUPPORT tests a sturdy UP face without loading neighbors. Only PART contributes layers and materials. Options in one cell are alternatives. Option.air, if present, handles air; otherwise the first matching material wins. The first option is the preset. Use stable role strings and a block with an item for each non-air model. Option.block ignores properties. For directional states supply pure functions, for example:

```java
var drive = new Blueprint.Option("drive",
    f -> block.defaultBlockState().setValue(HORIZONTAL_FACING, f.getOpposite()),
    (s,f) -> s.is(block) && s.getValue(HORIZONTAL_FACING)==f.getOpposite());
```

Limit(role,min,max) counts matches across all cells offering that role. The recommended layout must meet all limits. The preview prefers already placed alternatives and reserves missing constrained roles first. Without profile rules the guide uses greedy selection for independent limits. EMI groups identical ordered role lists. The material panel is authoritative for the displayed selection, not the EMI search index.

```java
var check = Inspection.inspect(serverLevel, plan, anchorPos, front,
    Inspection.Availability.TICKING, false);
if (check.status() == Inspection.Status.VALID) {
    var ports = check.positions("port");
    // Validate actual block entities and ownership before use.
}
```

Server thread only. LOADED reads available chunks; TICKING additionally requires block ticking. UNLOADED supersedes errors: pause, do not disassemble. INVALID provides issues (key, position, reason, optional role); TOO_FEW has no invented key or position. Issues within cells and positions per role are ordered y,z,x. false skips per-cell Detail objects. true includes actual state, cell and matched option; use issue(key) for specific diagnostics. No BE lookup, mutations or permission to operate from a client preview. Recheck before spending. Consumers own transitions, persistence, inventory and effects.

Client only: register api.client.Visuals.register(plan.id(), renderer) at client setup. For an active, geometrically complete projection it receives a pose translated to the anchor in world axes; balance your own push/pop. This is not a persistent BE renderer. Use consumer-side synchronized state and its own BE renderer for continuous animation. No hiding blocks globally.

## Русский

Добавь JAR в classpath компиляции и зависимость required BOTH под ID своего мода (`[0.5.0,)` для всего демо, `[0.3.0,)` для одних Features). Не пакуй копию. Публичны только api и api.client. Сохраняем сигнатуры и семантику; несовместимые изменения требуют явного согласования и описания миграции. Версии клиента и сервера одинаковые.

После регистрации блоков один раз на обеих сторонах из FMLCommonSetupEvent.enqueueWork зарегистрируй Entry под своим namespace. Один якорь может поддерживать несколько схем. front читает горизонтальную наружную нормаль из состояния якоря, icon — результат EMI, tool дополняет c:tools/wrench и mekanism:configurator, visible фильтрует клиентские миры. Наведение на якорь включает показ, деталь или инструмент удерживает его рядом. Не используй повсеместные блоки как якоря. В общей регистрации нет клиентских типов.

В Blueprint уникальны ключи и локальные позиции. X вправо при взгляде на фасад, Y вверх, Z внутрь. origin — локальная позиция якоря. AIR требует воздуха; SUPPORT проверяет прочность верхней грани без загрузки соседей. Только PART входит в слои и ведомость. Для воздуха при наличии Option.air выбирается этот вариант, иначе — первый подходящий материал. Первый вариант в списке задаёт пример. Блок-предмет нужен только для непустых вариантов. Option.block не учитывает свойства; для направленных деталей передай чистые функции, как для drive выше.

Limit(role,min,max) задаёт диапазон по всем позициям с данной ролью. Рекомендуемая расстановка обязана ему соответствовать. Подсказки засчитывают допустимые замены и сначала резервируют недостающие ограниченные роли. Без правил профиля подбор подсказок жадный, для независимых ограничений. EMI группирует одинаковые упорядоченные списки ролей. Ведомость выбранного варианта — на панели, не в поисковом индексе EMI.

Inspection.inspect — только основной серверный поток (пример выше). LOADED проверяет доступность, TICKING дополнительно требует тикающие чанки. UNLOADED приоритетнее ошибок: пауза, не разборка. При INVALID смотри issues и issue(key). Для TOO_FEW нет фиктивного ключа или координаты. Порядок ошибок ячеек и позиций внутри роли y,z,x. false — без Detail для каждой ячейки, true — со схемой ячейки, фактическим состоянием и вариантом. Без чтения BE и побочных эффектов. Клиент ничего не разрешает. Потребитель сам проверяет BE, владение и актуальность перед списанием, управляет переходами, NBT, инвентарями и эффектами.

Только на клиенте в client setup: api.client.Visuals.register(plan.id(), renderer). Для активной геометрически полной проекции передаётся pose относительно якоря в мировых осях. Балансируй push/pop. Это не постоянный рендер BE. Постоянная анимация и синхронизированное состояние работы — у потребителя. Глобального скрытия блоков нет.

### Переход существующих потребителей

- Сохраняй ID, NBT и состояние работы машины. Если старый мод сам рисует проекцию и регистрирует рецепты EMI, отключи дублирующие обработчики при переходе. Не включай AssemblyFeedback поверх собственных эффектов.
- Пример: опора под якорем (0,−1,0) задаётся через SUPPORT и не создаёт лишний слой материалов. Для привода в задней стенке, направленного наружу, задай модель и проверку с `HORIZONTAL_FACING = front.getOpposite()`.
- Прежняя схема с одним модулем и семью AIR фиксирует его позицию. Чтобы разрешить 1–8 модулей в произвольных местах, используй [группу](#optional-slots) и сохрани прежнюю позицию как пресет, а не обязательный блок.
