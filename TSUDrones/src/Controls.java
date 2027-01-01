package su.tactics.drones;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import su.tactics.drones.api.DroneOrders;
import su.tactics.drones.api.DroneOrders.*;
import static net.minecraft.commands.Commands.*;

final class Controls {
    record Selection(ResourceKey<Level> level, BlockPos first, List<Cell> offsets) {}
    private static final Map<UUID,Selection> selections=new HashMap<>();
    static final Map<UUID,UUID> assisting=new HashMap<>();

    static void forget(UUID id) {
        selections.remove(id);
        assisting.remove(id);
        Dispatch.forget(id);
    }
    static void clear() {
        selections.clear();
        assisting.clear();
        Dispatch.clear();
    }
    private static int say(ServerPlayer player,String message) {
        player.sendSystemMessage(Component.literal("[TSU] "+message));
        return 1;
    }
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root=literal("drones");
        for (String op:List.of("first","copy","build"))
            root.then(literal(op).requires(s->s.hasPermission(2))
                .then(argument("pos",BlockPosArgument.blockPos()).executes(c->
                    select(c.getSource().getPlayerOrException(),op,BlockPosArgument.getBlockPos(c,"pos")))));
        for (String op:List.of("pause","resume","cancel"))
            root.then(literal(op).then(argument("id",IntegerArgumentType.integer(1)).executes(c->
                change(c.getSource().getPlayerOrException(),op,IntegerArgumentType.getInteger(c,"id")))));
        for (String op:List.of("status","install","remove","assist","solo","charge"))
            root.then(literal(op).requires(s->!op.equals("charge") || s.hasPermission(2))
                .executes(c->station(c.getSource().getPlayerOrException(),op)));
        dispatcher.register(root);
    }

    static int select(ServerPlayer p,String op,BlockPos pos) {
        var level=p.serverLevel();
        var id=p.getUUID();
        if (op.equals("first")) {
            selections.put(id,new Selection(level.dimension(),pos,List.of()));
            return say(p,"Первый угол "+pos.toShortString());
        }
        var sel=selections.get(id);
        if (sel==null || sel.level()!=level.dimension()) return say(p,"Укажи /drones first x y z");
        if (op.equals("build")) {
            if (sel.offsets().isEmpty()) return say(p,"Сначала /drones copy x y z");
            List<Cell> cells=sel.offsets().stream().map(c->new Cell(pos.offset(c.pos()),c.state())).toList();
            var result=DroneOrders.submit(p,UUID.randomUUID(),cells);
            return say(p,result instanceof Accepted a ? "Заказ #"+a.jobId() : ((Rejected)result).reason());
        }
        selections.put(id,new Selection(sel.level(),sel.first(),List.of()));
        var low=BlockPos.min(sel.first(),pos);
        var high=BlockPos.max(sel.first(),pos);
        long volume=(1L+high.getX()-low.getX())*(1L+high.getY()-low.getY())*(1L+high.getZ()-low.getZ());
        if (volume>Orders.LIMIT || !level.isInWorldBounds(low) || !level.isInWorldBounds(high))
            return say(p,"Допустим объём до "+Orders.LIMIT+" в пределах мира");
        List<Cell> offsets=new ArrayList<>();
        for (BlockPos at:BlockPos.betweenClosed(low,high)) {
            if (!level.hasChunkAt(at)) return say(p,"Область выгружена");
            var state=level.getBlockState(at);
            if (state.isAir()) continue;
            if (!Building.supported(state)) return say(p,"Не поддерживается: "+state);
            offsets.add(new Cell(at.subtract(low),state));
        }
        selections.put(id,new Selection(level.dimension(),sel.first(),List.copyOf(offsets)));
        return say(p,"Скопировано блоков: "+offsets.size());
    }

    static int change(ServerPlayer p,String op,int id) {
        var data=Orders.get(p.serverLevel());
        var j=data.jobs.get(id);
        if (j==null || !j.team.equals(Orders.team(p)) || !j.open()) return say(p,"Нет такого открытого заказа");
        j.phase=switch(op) {
            case "resume" -> Orders.Phase.ACTIVE;
            case "pause" -> Orders.Phase.PAUSED;
            default -> Orders.Phase.CANCELLED;
        };
        data.setDirty();
        if (j.phase!=Orders.Phase.ACTIVE) Dispatch.recall(j);
        return say(p,j.status());
    }

    private static int station(ServerPlayer p,String op) {
        var dock=Station.worn(p);
        var team=Orders.team(p);
        if (op.equals("solo")) {
            assisting.remove(p.getUUID());
            return say(p,"Только свои заказы");
        }
        if (op.equals("status")) {
            var list=Orders.get(p.serverLevel()).jobs.values().stream().filter(j->j.team.equals(team)).toList();
            for (var j:list) if (j.open()) say(p,j.status()+" · "+j.dimension.location());
            list.reversed().stream().filter(j->!j.open()).limit(3).forEach(j->say(p,j.status()));
            say(p,Dispatch.status(p.getUUID()));
        }
        if (dock==null) return say(p,"Надень станцию Curios (спина)");
        switch (op) {
            case "assist" -> {
                if (team==null) return say(p,"Нет команды");
                assisting.put(p.getUUID(),team);
                return say(p,"Помощь команде включена до выхода или /drones solo");
            }
            case "charge" -> dock.receiveEnergy(Integer.MAX_VALUE,false);
            case "install" -> {
                if (!dock.install(p)) return say(p,"Нет свободного места или обычного дрона в инвентаре");
            }
            case "remove" -> {
                if (Dispatch.busy(p.getUUID()) || !dock.remove(p))
                    return say(p,"Проверь дронов, место в инвентаре и место для возврата FE");
            }
        }
        return say(p,dock.status());
    }
}
