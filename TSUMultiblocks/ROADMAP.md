# TSU Multiblocks · Roadmap / Планы

## Available in source / Реализовано

- 0.1–0.2: fixed structures, validation, projection, layers, pinning, bill of materials, EMI, Jade and Pick Block. Фиксированные схемы, проверка, проекция, слои, закрепление и ведомость.
- 0.3–0.4: multiple layouts per controller, linked rules, ports, machine status and opt-in assembly effects. Несколько схем на контроллер, связанные правила, порты, состояние и эффекты. [Lamp / Фонарь](example/src/Example.java).
- 0.5: [Cuboids](API.md#cuboids) — automatic size detection and interactive EMI dimensions. Автоопределение размеров и интерактивная модель в EMI. [Chamber / Камера](example/src/Chamber.java).
- 0.6: [ExactBlueprint](API.md#exactblueprint) — full layout snapshot and server-side validation of choices. Полный снимок раскладки и серверная проверка выбора. Not a catalog, file format or world editor. Не каталог и не редактор мира.
- 0.7: [Optional slots](API.md#optional-slots) — interchangeable positions, quantity and type constraints. Равнозначные места с ограничениями числа и типа деталей.

## Design boundary / Границы API

Layers and highlighting guide manual assembly. They do not impose an order or persist construction stages. A consumer can inspect a partial structure, choose the active plan and supply status and visuals. Interactions, block entities, ownership and machine state stay in the consumer. Missing chunks are not missing parts.

Слои и подсветка помогают при ручной сборке, но не задают очерёдность и не хранят этапы строительства. Потребитель может проверять неполную конструкцию, выбирать активную схему, добавлять статус и визуализацию. Обработка взаимодействий, данные блоков, владение и состояние машины остаются у потребителя. Незагруженный чанк не означает нехватку деталей.

## Ideas, not commitments / Идеи без назначенных сроков

Assembly transitions and additional material sources for the bill. External blueprint export requires a separate integration. Automatic building and resource management are out of scope.

Анимация сборки и дополнительные источники материалов для ведомости. Экспорт во внешний каталог требует отдельной интеграции. Автостройка и управление ресурсами не входят в задачи библиотеки.

[Changes / История](CHANGELOG.md) · [API](API.md)
