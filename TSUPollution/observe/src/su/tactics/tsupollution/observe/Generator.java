package su.tactics.tsupollution.observe;

import com.mojang.serialization.MapCodec;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import su.tactics.tsupollution.observe.client.GeneratorScreen;

public final class Generator extends BaseEntityBlock {
    private static final String MOD="tsupollution", NAME="pollution_generator";
    private static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath(MOD,NAME);
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,MOD);
    private static final Supplier<Generator> BLOCK=BLOCKS.register(NAME,()->new Generator(Properties.of()
            .strength(-1,3600000).sound(SoundType.METAL).noOcclusion().noLootTable()));
    private static final Supplier<BlockEntityType<Unit>> UNIT=TYPES.register(NAME,()->
            BlockEntityType.Builder.of(Unit::new,BLOCK.get()).build(null));
    private static final MapCodec<Generator> CODEC=simpleCodec(Generator::new);
    private Generator(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.LIT,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(BlockStateProperties.LIT);
    }
    @Override protected MapCodec<Generator> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public Unit newBlockEntity(BlockPos pos,BlockState state) { return new Unit(pos,state); }

    static void register(IEventBus bus) {
        var item=ITEMS.registerSimpleBlockItem(NAME,BLOCK);
        BLOCKS.register(bus); ITEMS.register(bus); TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if(e.getTabKey().location().equals(ResourceLocation.withDefaultNamespace("redstone_blocks")))e.accept(item.get());
        });
        bus.addListener((RegisterPayloadHandlersEvent e)->e.registrar("1").playToServer(
                Configure.TYPE,Configure.CODEC,(msg,ctx)->msg.apply(ctx.player())));
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(!player.isCreative())return InteractionResult.PASS;
        if(level.isClientSide && level.getBlockEntity(pos) instanceof Unit unit)
            GeneratorScreen.open(pos,unit.settings);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        return createTickerHelper(type,UNIT.get(),Unit::tick);
    }
    public static final class Unit extends BlockEntity {
        private GeneratorSettings settings=GeneratorSettings.DEFAULT;
        Unit(BlockPos pos,BlockState state) { super(UNIT.get(),pos,state); }
        private static void tick(Level level,BlockPos pos,BlockState state,Unit unit) {
            var s=unit.settings;
            boolean lit=state.getValue(BlockStateProperties.LIT);
            if(level instanceof ServerLevel server) {
                // A powered conductor can sample a second block across a chunk boundary.
                // Unavailable neighbours are neither a confirmed high nor a confirmed low.
                boolean active=s.needsSignal()
                        ? server.hasChunksAt(pos.offset(-2,0,-2),pos.offset(2,0,2)) && s.running(server.hasNeighborSignal(pos))
                        : s.running(false);
                if(active!=lit)level.setBlock(pos,state.setValue(BlockStateProperties.LIT,active),Block.UPDATE_CLIENTS);
                if(active && s.power()>0)Observe.emit(server,pos,Meter.Source.GENERATOR,s.dosePerTick(),1,ID,null);
            } else if(lit && s.smoke()>0) GeneratorScreen.smoke(level,pos,s);
        }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider lookup) {
            super.saveAdditional(tag,lookup); settings.save(tag);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider lookup) {
            super.loadAdditional(tag,lookup); settings=GeneratorSettings.load(tag);
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) { return saveWithoutMetadata(lookup); }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    }
    public record Configure(BlockPos pos,GeneratorSettings settings) implements CustomPacketPayload {
        static final Type<Configure> TYPE=new Type<>(ID);
        static final StreamCodec<RegistryFriendlyByteBuf,Configure> CODEC=StreamCodec.ofMember(Configure::write,Configure::read);
        @Override public Type<Configure> type() { return TYPE; }
        private void write(RegistryFriendlyByteBuf b) {
            b.writeBlockPos(pos); b.writeInt(settings.power()); b.writeInt(settings.smoke());
            b.writeInt(settings.color()); b.writeInt(settings.mode());
        }
        private static Configure read(RegistryFriendlyByteBuf b) {
            return new Configure(b.readBlockPos(),new GeneratorSettings(b.readInt(),b.readInt(),b.readInt(),b.readInt()));
        }
        private void apply(Player player) {
            Level level=player.level();
            if(!player.isCreative() || !player.canInteractWithBlock(pos,0) || !level.hasChunkAt(pos)
                    || !level.mayInteract(player,pos) || !(level.getBlockEntity(pos) instanceof Unit unit))return;
            unit.settings=settings;
            unit.setChanged();
            BlockState state=unit.getBlockState();
            level.sendBlockUpdated(pos,state,state,Block.UPDATE_CLIENTS);
        }
    }
}
