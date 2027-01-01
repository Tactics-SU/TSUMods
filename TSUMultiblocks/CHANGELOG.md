# TSU Multiblocks · Changelog

## 0.7.0 — кандидат / candidate

- Группы равнозначных мест с воздухом: Option.air, Rule.count и локальная Rule.exclusive. Различаются нехватка, смешение и препятствия. Общий дефицит, жёлтые рамки, Jade, Pick Block, выбор типа и числа в EMI. В точном чертеже выбранный воздух — AIR. Старые схемы менять не нужно.
- Interchangeable air-or-part slots: Option.air, Rule.count and scoped Rule.exclusive. Distinguish missing, mixed and obstructed slots. Shared deficit, yellow frames, Jade, Pick Block, EMI type and quantity controls. Selected air becomes AIR in exact layouts. No changes required for existing blueprints.

## 0.6.0 — кандидат / candidate

- ExactBlueprint: неизменяемый выбор деталей фиксированной или динамической схемы, восстановление из реестра, четыре направления и источник снимка в EMI. Без записи в гаджет. Демо по-прежнему требует [0.5.0,).
- ExactBlueprint: immutable choices for fixed and dynamic layouts, registry validation, four orientations and an EMI snapshot source. No gadget writes. Demo still requires [0.5.0,).

## 0.5.0 — кандидат / candidate

- Добавлен opt-in API Cuboids, автоматическое распознавание корпуса и подсказка по каркасу. В EMI — изменение размеров модели и пересчёт материалов. Отдельный mbexample добавляет тестовую камеру 4–16, требует библиотеку [0.5.0,) на обеих сторонах. Старые схемы и их минимумы не меняются. Тестовый блок отсутствует в прежнем демо: убери его и предметы перед откатом примера.
- New opt-in Cuboids API, automatic shell detection, frame-based guides and resizable EMI models with material counts. Separate mbexample adds a 4–16 test chamber and requires [0.5.0,) on both sides. Existing fixed plans and their minimums are unchanged. Remove the test controller and its items before downgrading the example.

## 0.4.1 — кандидат / candidate

Исправлена ошибка загрузки JadePlugin на выделенном сервере: клиентские обработчики вынесены из общего класса регистрации. В 0.4.0 с Jade 15.10.6 ошибка ClientLevel не мешала запуску и входу. API и данные мира не менялись.

Fixed JadePlugin loading on dedicated servers by isolating client callbacks from the common entry point. With 0.4.0 and Jade 15.10.6 the ClientLevel error did not prevent startup or joining. No API or save changes.

## 0.4.0 — кандидат / candidate

- EMI: инвертировано вертикальное вращение модели за ЛКМ. Горизонтальное вращение, сдвиг, масштаб и сброс не изменились.
- EMI: reversed vertical rotation on left drag. Horizontal rotation, panning, zoom and reset are unchanged.

### Совместимость / Compatibility

Публичный API и данные мира не изменились. Старые декларации зависимостей с `,0.4)` исключают 0.4.0. До обновления обеих сторон нужны совместимые сборки потребителей. В примере оставлен только минимум Features `[0.3.0,)`. При откате верни прежний совместимый комплект JAR.

No public API or save changes. Consumers capped at `,0.4)` need updated manifests before installing 0.4.0 on both sides. The example now requires Features `[0.3.0,)`. Roll back with the previous compatible set of JARs. See [API](API.md).
