package su.tactics.colonyloading;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.Colony;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static net.minecraft.commands.Commands.*;

final class Operator {
    private final Loading service;
    Operator(Loading service) { this.service = service; }

    void register(RegisterCommandsEvent event) {
        var root = literal("colonyloading").requires(src -> src.hasPermission(2));
        for (String action : new String[]{"status", "enable", "disable", "release", "reconcile"}) {
            var cmd = literal(action);
            if (action.equals("status")) cmd.executes(ctx -> list(ctx.getSource()));
            var id = argument("id", IntegerArgumentType.integer(1))
                .executes(ctx -> apply(ctx.getSource(), action, IntegerArgumentType.getInteger(ctx,"id"), null));
            if (action.equals("enable")) for (String rank : Settings.RANKS) {
                id.then(literal(rank).executes(ctx -> apply(ctx.getSource(), action, IntegerArgumentType.getInteger(ctx,"id"), rank)));
            }
            root.then(cmd.then(id));
        }
        event.getDispatcher().register(root);
    }

    private int list(CommandSourceStack src) {
        int count = 0;
        for (var col : IColonyManager.getInstance().getAllColonies()) if (col instanceof Colony c) {
            src.sendSuccess(() -> Component.literal(service.describe(c)), false);
            count++;
        }
        return count;
    }

    private int apply(CommandSourceStack src, String action, int id, String rank) {
        var col = IColonyManager.getInstance().getColonyByDimension(id, src.getLevel().dimension());
        if (!(col instanceof Colony c) || c.getWorld() != src.getLevel()) {
            src.sendFailure(Component.literal("No such colony in this dimension; use execute in <dimension> run ..."));
            return 0;
        }
        if (rank == null) rank = Loading.rank(c);
        switch (action) {
            case "enable" -> {
                if (!Settings.ALLOWED.get().contains(rank) || !Settings.ENABLED.get()) {
                    src.sendFailure(Component.literal("Disabled by server / rank not allowed"));
                    return 0;
                }
                service.configure(c,true,rank);
            }
            case "release", "disable" -> service.configure(c,false,rank);
            case "reconcile" -> service.retry();
        }
        src.sendSuccess(() -> Component.literal(action.equals("status") ? service.describe(c)
            : action+" #"+id+"; check status after next server tick"), !action.equals("status"));
        return 1;
    }
}
