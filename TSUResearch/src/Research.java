package su.tactics.research;

import com.mojang.brigadier.context.CommandContext;
import java.util.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@Mod("tsuresearch")
public final class Research {
    public Research(IEventBus modBus) {
        Laboratory.register(modBus);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((AddReloadListenerEvent e) -> e.addListener(new Rules()));
        bus.addListener((ServerStoppedEvent e) -> Rules.clear());
        bus.addListener(Ownership::placed);
        bus.addListener(Research::commands);
    }

    public static Map<ResourceLocation,Integer> queue(ServerPlayer player) {
        var owner = Ownership.player(player);
        if (owner == null) return Map.of();
        var state = Progress.get(player.serverLevel());
        var result = new LinkedHashMap<ResourceLocation,Integer>();
        for (var id : state.queue(owner)) result.put(id,state.completed(owner,id));
        return Collections.unmodifiableMap(result);
    }

    private static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("tsuresearch");
        for (var action : List.of("grant","enqueue","remove")) {
            var tech = Commands.argument("technology",ResourceLocationArgument.id())
                .suggests((ctx,b) -> SharedSuggestionProvider.suggestResource(Rules.technologies(),b))
                .executes(ctx -> change(ctx,action,ctx.getSource().getPlayer()))
                .then(Commands.argument("player",EntityArgument.player()).requires(s -> s.hasPermission(2))
                    .executes(ctx -> change(ctx,action,EntityArgument.getPlayer(ctx,"player"))));
            root.then(Commands.literal(action).requires(s -> !action.equals("grant") || s.hasPermission(2)).then(tech));
        }
        root.then(Commands.literal("status").executes(ctx -> change(ctx,"status",ctx.getSource().getPlayer()))
            .then(Commands.argument("player",EntityArgument.player()).requires(s -> s.hasPermission(2))
                .executes(ctx -> change(ctx,"status",EntityArgument.getPlayer(ctx,"player")))));
        event.getDispatcher().register(root);
    }

    private static int change(CommandContext<CommandSourceStack> ctx,String action,ServerPlayer player) {
        var src = ctx.getSource();
        var owner = Ownership.player(player);
        if (owner == null) {
            src.sendFailure(Component.literal("Не определена команда. Укажи игрока онлайн."));
            return 0;
        }
        var state = Progress.get(src.getLevel());
        if (action.equals("status")) {
            var report = new StringJoiner(" → ");
            for (var id : state.queue(owner)) {
                var t = Rules.get(id);
                report.add(id+" "+state.completed(owner,id)+"/"+(t == null || t.parts().isEmpty() ? "?" : t.total()));
            }
            src.sendSuccess(() -> Component.literal(report.length()==0 ? "Очередь пуста" : report.toString()),false);
            return 1;
        }
        var id = ResourceLocationArgument.getId(ctx,"technology");
        String message = switch (action) {
            case "enqueue" -> state.enqueue(owner,id) ? "В очереди: " : null;
            case "remove" -> state.remove(owner,id) ? "Снято: " : null;
            case "grant" -> Rules.get(id)==null ? null : state.grant(owner,id) ? "Открыто: " : "Уже открыто: ";
            default -> null;
        };
        if (message == null) {
            src.sendFailure(Component.literal("Нельзя выполнить "+action+" для "+id+": проверь очередь, стоимость и зависимости."));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(message+id),action.equals("grant"));
        return 1;
    }
}
