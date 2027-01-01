# DroneOrders · 0.1.0

[DroneOrders.java](src/api/DroneOrders.java) — публичный API для доверенного серверного мода. Компилируй с игровым JAR в classpath. Вызывай на потоке сервера. Координаты мировые, в текущем измерении игрока, поворот уже применён. До вызова проверь право игрока на заказ и построй список на сервере: не доверяй готовым состояниям из сетевого пакета.

## Example / Пример

```java
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import su.tactics.drones.api.DroneOrders;

final class Example {
    static DroneOrders.Result submitStone(ServerPlayer actor, UUID confirmation, BlockPos target) {
        var stone = new DroneOrders.Cell(target, Blocks.STONE.defaultBlockState());
        return DroneOrders.submit(actor, confirmation, List.of(stone));
    }
}
```

- `DroneOrders.Accepted.jobId()`: создан независимый заказ либо найден ранее принятый. Повтори вызов для того же игрока с тем же UUID, командой FTB Teams, измерением и **тем же упорядоченным списком** — получишь прежний номер. При изменении этих параметров повтор с прежним UUID отклоняется. Новое подтверждение — новый UUID. Инициатор сохраняет UUID между попытками.
- `DroneOrders.Rejected.reason()`: текст для человека, не для программного разбора. Новый заказ не создан. Например, сундук не поддерживается, и даже список из камня и сундука отклоняется целиком.
- Принятие не гарантирует принудительное сохранение мира или наличие материалов. Команда фиксируется при приёме, переход автора в другую команду заказ не переносит. Перед установкой проверяются права конкретного пилота и состояние мира.

От 1 до 4096 точных простых блоков, один раз на позицию, до 16 открытых заказов команды. Поддержаны только операции установки из [списка](README.md#ограничения). Пропуски не передавай. Если нужны обязательная пустота, проверка опоры, расчистка или дополнительные данные, откажи до вызова: не отбрасывай условия ради частичного заказа. Внутренние классы и NBT не являются API.
