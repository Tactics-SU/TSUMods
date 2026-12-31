# Устройство «TSU Trains» 0.8.1

Мод остаётся одним JAR. Код разделяется по областям ответственности. Внутри каждой области правила зависят только от Java, адаптеры переводят игровые данные в значения для расчёта. Сервер владеет состоянием. Клиент отображает результат и отправляет команды.

## Груз

- [SectionPlan](../src/main/java/dk/trains/wagon/domain/SectionPlan.java) читает код разметки, проверяет соседство, переключает тип и объединение. [Sections](../src/main/java/dk/trains/wagon/infrastructure/Sections.java) переводит его в блоки, предметы и компоненты Create. Порядок четырёх двухбитных кодов и два флага объединения совместимы с 0.8.0.
- [Capacity](../src/main/java/dk/trains/wagon/domain/Capacity.java) ограничивает приём и учитывает перегруз. Длину шкалы рассчитывает [FillBar](../src/main/java/dk/trains/readout/domain/FillBar.java). Никогда не обрезайте сохранённое количество до текущего лимита при чтении мира.
- [Occupancy](../src/main/java/dk/trains/wagon/domain/Occupancy.java) отдельно считает занятые слоты для приёма и доли стаков для модели. [Goods](../src/main/java/dk/trains/wagon/infrastructure/Goods.java) пересоздаёт этот расчёт после загрузки. Уведомления обработчика и меню обновляют один вклад. Изменения модели отправляются при смене числа видимых групп. При сохранении остаются все предметы.
- Состояние хранится в блоках или в хранилищах Create. После привязки состава CargoRoute читает число секций из блоков. Рендер, NBT, сетевые сообщения и регистрация модов остаются в адаптерах.

## Сборка

[AssemblyCredit](../src/main/java/dk/trains/wagon/domain/AssemblyCredit.java) расходует зачёт за старый кузов по идентификаторам ингредиентов в пределах одного расчёта. Адаптер Assembly сопоставляет одинаковым ингредиентам одинаковые номера. Остатки не возвращаются.

[Materials](../src/main/java/dk/trains/wagon/application/Materials.java) рассчитывает обеспеченность рецепта, не меняя инвентарь. Если один слот подходит для нескольких строк, уже зарезервированная часть повторно не используется.

Меню станка показывает один расчёт за клиентский тик. Запрос estimatePurchase собирает снимок без записи в синхронизируемые поля. Их обновляет refreshSupply при отправке данных меню. Для выполнения команды сервер заново проверяет доступность станка, выбор, ресурсы и курсор. Адаптер WorksSupply проверяет сетевые ресурсы в режиме симуляции. Если между расчётом и списанием часть пропала, он возвращает уже взятое в МЭ или игроку. Сборка выдаёт кузов только при успешном списании.

## Границы изменений

В модуле wagon находятся правила вагона и его сборки. Пакеты domain и application компилируются без Minecraft. Регистрация, работа с миром, инвентарями и Create находятся в wagon.infrastructure. Класс Trains подключает WagonItem для установки кузова и WagonProtection для обработки событий. Конфигурации Mixin используют wagon.infrastructure.mixin.

Модуль readout отвечает за показ количества и заполнения секций. Экраны цистерны и склада получают синхронизированные данные через [SectionView](../src/main/java/dk/trains/readout/presentation/internal/SectionView.java). Экраны товарного вагона и станка используют GoodsView и WorkbenchView. Контракты описывают доступные данные и команды меню. Все четыре экрана привязаны к меню в CargoScreens. Клиентские классы находятся в подкаталогах client. Проверки стиля и зависимостей входят в Gradle check, оба списка исключений пусты.

## Проверки

Задача checkQaStyle проверяет Java-файлы из qa тем же анализатором, что и checkStyle для src. Обе задачи входят в check. Для теста экранов запустите runClient с -I qa/doors/doors.gradle -Pyard=ui01 -Pui -Pme. Стенд открывает четыре экрана на двух масштабах и проверяет клики по переключателю размера и зоне окраски. Для повторного запуска выберите новое имя стенда.

В PowerShell из каталога TSUTrains с JDK 25 выполните команды по очереди.

```powershell
$files = Get-ChildItem src/main/java/dk/trains/wagon/domain,src/main/java/dk/trains/wagon/application,src/main/java/dk/trains/readout/domain,qa/domain -Filter *.java
javac -d build/domain $files.FullName
java -ea -cp build/domain DomainCheck
.\gradlew.bat --offline -PbaseOnly -PgameTests runGameTestServer
.\gradlew.bat --offline -Pme -PgameTests -I qa/config/custom.gradle runGameTestServer
.\gradlew.bat --offline -PgameTests -I qa/performance/bench.gradle runGameTestServer
.\gradlew.bat --offline build
```

[Тест перехода](../qa/migration/CargoUpgrade.java) выполняется в два запуска. При сборке 0.7.0 добавьте флаг `-PwriteLegacy`. В новой версии подключите конфигурацию `-I qa/config/custom.gradle`. Оба запуска используют один и тот же абсолютный путь к скрипту `-I <fixtureDir>/upgrade.gradle`, аргументы `-PfixtureDir=<каталог qa/migration>` и `-Psnapshot=<путь к файлу NBT>`. Тест проверяет данные четырёх типов хранилищ.

## Клиентские стенды

Добавляйте к `.\gradlew.bat --offline -I qa/doors/doors.gradle runClient` параметры из таблицы. Для повторного запуска используйте новое имя каталога. Параметры Create изменяются только внутри тестового мира.

| Параметры | Сценарий |
| --- | --- |
| `-Pyard=park` | 20 и 40 загруженных сборных вагонов на стоянке |
| `-Pyard=traffic -PlongTrain` | Два поезда по 20 единиц, скорость 0,32 блока за тик |
| `-Pyard=menu -Pui -Pme` | Четыре меню на масштабах 2 и 3 |

Для [PortalRun](../qa/doors/src/PortalRun.java) добавьте флаги -Pyard=portal01 -Pportal. Стенд соединяет два портала путями Create и задаёт поезду скорость 0,4 блока за тик. Телепортируется только наблюдатель. В каждом направлении состав должен оказаться по разные стороны портала. Тест сверяет обе части состава и четыре груза перед отправлением, в Нижнем мире и после возвращения. После PORTAL ROUNDTRIP OK сервер записывает UUID в build/yard-portal01/portal.ok. Gradle отклоняет повторное использование мира и завершение клиента без этой отметки.

На проверочном стенде до поездки, в Нижнем мире и после возвращения в вагоне оставались 13 824 алмаза, 25 600 камня, 256 000 мВ воды и 25 600 000 FE. Чанки маршрута оставались загруженными.
