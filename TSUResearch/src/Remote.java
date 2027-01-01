package su.tactics.research;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import su.tactics.research.Links.Node;

final class Remote extends Item {
    Remote() { super(new Properties().stacksTo(1)); }
    private static final String KEY="tsuresearch:target";
    static Component msg(String key,Object... args) {
        return Component.translatable("remote.tsuresearch."+key,args);
    }
    static Node read(CompoundTag tag) {
        if(!tag.contains("position",4) || !tag.hasUUID("serial") || !tag.contains("dimension",8)) return null;
        return Node.read(tag);
    }
    static Node target(ItemStack stack) {
        if(!(stack.getItem() instanceof Remote)) return null;
        return read(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound(KEY));
    }
    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        var node=target(stack);
        lines.add(node==null?msg("unbound"):msg("target",node.dimension(),node.pos().toShortString()));
        lines.add(msg("bind"));
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        if(ctx.getPlayer()==null || !ctx.isSecondaryUseActive() || !ctx.getLevel().getBlockState(ctx.getClickedPos()).is(Laboratory.TERMINAL.get()))
            return InteractionResult.PASS;
        if(ctx.getPlayer() instanceof ServerPlayer p && Links.loaded(p.serverLevel(),ctx.getClickedPos()) instanceof Center c) {
            if(!c.stillValid(p)) p.displayClientMessage(msg("denied"),true);
            else if(c.capacity(p.serverLevel())==0) p.displayClientMessage(msg("incomplete"),true);
            else {
                CustomData.update(DataComponents.CUSTOM_DATA,ctx.getItemInHand(),tag->tag.put(KEY,Node.of(c).save()));
                c.setChanged();
                p.displayClientMessage(msg("bound",ctx.getClickedPos().toShortString()),true);
            }
        }
        return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        var stack=player.getItemInHand(hand);
        if(player instanceof ServerPlayer p) open(p,target(stack));
        return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
    }
    static Node find(Player p,Node expected) {
        var inv=p.getInventory();
        for(int i=-2;i<inv.items.size();i++) {
            var stack=i==-2?p.getMainHandItem():i==-1?p.getOffhandItem():inv.items.get(i);
            var n=target(stack);
            if(n!=null && (expected==null || expected.equals(n))) return n;
        }
        return null;
    }
    record Request() implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsuresearch","remote"));
        public Type<Request> type() { return TYPE; }
    }
    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToServer(Request.TYPE,StreamCodec.unit(new Request()),(packet,ctx)->{
            if(ctx.player() instanceof ServerPlayer p && p.containerMenu==p.inventoryMenu) open(p,find(p,null));
        });
    }
    private static void open(ServerPlayer p,Node node) {
        if(p.containerMenu!=p.inventoryMenu || !p.containerMenu.getCarried().isEmpty()) return;
        if(node==null) { p.displayClientMessage(msg("unbound"),true); return; }
        var source=new RemoteAccess(p.serverLevel(),node);
        String problem=source.problem(p);
        if(problem==null) TreeMenu.open(p,source);
        else p.displayClientMessage(msg(problem),true);
    }
}
