# Contributing / Участие

## Adding a mod

Put your own mod in one top-level folder, e.g. `TSUExample/`. Keep its version, build, tests, README and LICENSE independent. Add a row to the [catalog](README.md). Describe the supported Minecraft, NeoForge and Java versions, installation side, dependencies and a reproducible build. Include a small usage example. Build from a clean copy without a private modpack.

### License options

For a new original mod, choose one of these three options. Put the full text in the mod's `LICENSE` and use the matching identifier in its metadata.

| License / Лицензия | Metadata: `license` |
| --- | --- |
| [MIT](https://opensource.org/license/mit) | `MIT` |
| [MIT + NO CLAUDE (MITNC-1.0)](https://github.com/the-shop/mitnc/blob/c60939f0d38bcd3368c16680de33d2cf96adb87a/LICENSE) | `LicenseRef-MITNC-1.0` |
| [MIT + Commons Clause v1.0 + server donation permission](TSUBlueprintGadget/LICENSE) | `LicenseRef-MIT-Commons-Clause-Server-Donations` |

Only the first option is standard MIT. For the third, keep the full Commons Clause and the additional permission together. Voluntary server donations are allowed; that exception does not authorize charging for copies or access to the mod or its features. Set `Software`, `Licensor` and copyright to the actual project, licensor, year and rights holder. Preserve existing licenses and third-party notices.

## Sending changes

1. Contributors without write access: fork the repository and create a branch from upstream main. Developers with Write may push a focused change directly to main or use a branch and PR.
2. Follow the affected mod's build guide. Report the exact environment, checks and any untested behavior. Never test world changes on a live save.
3. For a branch, open a pull request against main. Include the mod name, expected result and reproduction steps. For API changes, document compatibility and update the example.

Only contribute material you have the right to share. By submitting a change to a mod, you agree to license it under that mod's existing license. Read it first: [TSURetrogen uses MITNC-1.0](TSURetrogen/LICENSE). Keep third-party notices. Ask before adding external assets or changing licensing.

Do not upload mod binaries, downloaded dependencies, private logs, credentials, personal paths or world data. Use minimal synthetic examples.

## По-русски

### Как добавить свой мод

1. Клонируй `Tactics-SU/TSUMods` с правом Write или свой форк без него. Открой корень клона в редакторе или AI-агенте.
2. Создай отдельную папку, например `TSUExample/`. Перенеси исходники, ресурсы, тесты и файлы сборки без вложенного `.git`. Добавь собственные `LICENSE` и `README.md`, а в [корневой каталог модов](README.md) — строку со ссылкой.
3. Для нового собственного мода выбери [один из трёх вариантов](#license-options): MIT, MITNC-1.0 или MIT + Commons Clause v1.0 с разрешением добровольных пожертвований серверу. Помести полный текст в `LICENSE`, укажи правообладателя и год, а в метаданных — идентификатор из таблицы. В третьем варианте замени также `Software` и `Licensor`, сохрани оба дополнительных условия. Разрешение на пожертвования не даёт права брать плату за копии, доступ к моду или его функциям.
4. Опиши назначение, версии Minecraft, NeoForge и Java, сторону установки, зависимости, команды сборки и пример использования. Проверь сборку из чистой копии. Для Gradle проверь [исключение для wrapper](.agents/skills/publish-mod/SKILL.md#gradle-wrapper).
5. С правом Write можно отправить изменения прямо в main или через ветку и PR. Без Write отправь ветку в свой форк и открой PR в `Tactics-SU/TSUMods:main`. Укажи, что проверено. Для изменений API обнови пример и опиши совместимость.

### Через AI-агента

В Pi из корня клона (замени путь, имя и лицензию на свои):

```text
/skill:publish-mod Подготовь TSUExample из D:\Projects\Example под MIT. Покажи состав без коммита и отправки.
```

После проверки: «Закоммить и опубликуй подготовленные исходники TSUExample в main». Если у тебя нет Write, попроси отправить ветку в свой форк и открыть PR. В других агентах укажи путь [к инструкции](.agents/skills/publish-mod/SKILL.md). Публикация исходников не выпускает JAR и не добавляет мод в сборку.

Присылай только материалы, на которые у тебя есть права. Отправляя изменения мода, ты соглашаешься предоставить их на условиях его действующей лицензии. Сохраняй чужие уведомления об авторстве. Не прикладывай бинарники, приватные логи, ключи или данные миров. Проверяй изменения мира только на одноразовых сохранениях.
