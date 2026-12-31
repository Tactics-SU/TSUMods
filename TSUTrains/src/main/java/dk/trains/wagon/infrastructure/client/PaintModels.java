package dk.trains.wagon.infrastructure.client;

import com.mojang.blaze3d.vertex.PoseStack;

import dk.trains.wagon.infrastructure.CargoEngine;
import dk.trains.wagon.infrastructure.Engine;
import dk.trains.wagon.infrastructure.IntegratedDoor;
import dk.trains.wagon.infrastructure.Layout;
import dk.trains.wagon.infrastructure.Livery;
import dk.trains.wagon.infrastructure.Sections;
import dk.trains.wagon.infrastructure.Stock;
import dk.trains.wagon.infrastructure.Trains;
import dk.trains.wagon.infrastructure.Works;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class PaintModels extends BakedModelWrapper<BakedModel> {
    private static final int[] RGB = {
        0xeeeeea, 0xf57b19, 0xbf4dc0, 0x44b3eb, 0xffcf33, 0x87ca2e, 0xff91b2, 0x525762, 0xabb1b3,
        0x13818d, 0x7735b0, 0x3945ae, 0x865631, 0x53752e, 0xc83532, 0x22242b
    };

    static int rgb(int zone, DyeColor color) {
        int rgb =
                zone == 2 && color == DyeColor.WHITE
                        ? 0xefd6c4
                        : zone == 3 && color == DyeColor.LIGHT_GRAY ? 0x979fa6 : RGB[color.getId()];
        return 0xff000000 | rgb;
    }

    public static void init(IEventBus bus) {
        WorksRenderer.init();
        bus.addListener(
                (EntityRenderersEvent.RegisterRenderers e) ->
                        e.registerBlockEntityRenderer(
                                Works.DISPLAY.get(), ctx -> new WorksRenderer()));
        bus.addListener(
                (RegisterMenuScreensEvent e) -> e.register(Works.TYPE.get(), WorksScreen::new));
        bus.addListener(
                (RegisterColorHandlersEvent.Item e) -> {
                    for (var stock : Stock.values()) {
                        e.register(
                                (s, i) -> i >= 0 && i < 5 ? rgb(i, Livery.of(s).color(i)) : -1,
                                stock.item.get());
                    }
                });
        bus.addListener(
                (RegisterColorHandlersEvent.Block e) -> {
                    for (var stock : Stock.values()) {
                        e.register(PaintModels::tint, stock.block.get());
                        if (stock.cargo()) {
                            e.register(PaintModels::tint, stock.straight.get());
                        }
                    }
                    e.register(
                            PaintModels::tint,
                            Trains.DOOR.get(),
                            Trains.PASSENGER_SEAT.get(),
                            Trains.DRIVER.get(),
                            Trains.CARGO_PORT.get(),
                            Trains.FLUID_PORT.get());
                });
        bus.addListener(
                (ModelEvent.ModifyBakingResult e) -> {
                    Map<String, Stock> stocks = new HashMap<>();
                    for (var s : Stock.values()) {
                        stocks.put(s.id, s);
                        if (s.cargo()) {
                            stocks.put(s.id + "_straight", s);
                        }
                        stocks.put(
                                s.block.get().builtInRegistryHolder().key().location().getPath(),
                                s);
                    }
                    e.getModels()
                            .replaceAll(
                                    (id, m) -> {
                                        if (!id.id().getNamespace().equals("tsutrains")) {
                                            return m;
                                        }
                                        var name = id.id().getPath();
                                        boolean seat =
                                                name.equals("passenger_seat")
                                                        || name.equals("driver_seat");
                                        var stock = stocks.get(name);
                                        if (stock == null
                                                && !seat
                                                && !Set.of(
                                                                "integrated_door",
                                                                "fluid_port",
                                                                "cargo_port")
                                                        .contains(name)) {
                                            return m;
                                        }
                                        return new PaintModels(
                                                m,
                                                seat,
                                                stock != null && !stock.tanker(),
                                                id.variant().equals("inventory"));
                                    });
                });
    }

    static int tint(BlockState s, BlockAndTintGetter world, BlockPos pos, int i) {
        if (i < 0 || i > 4) {
            return -1;
        }
        if (world == null || pos == null) {
            return rgb(i, Livery.FACTORY.color(i));
        }
        if (s.getBlock() instanceof IntegratedDoor) {
            if (i == 0) {
                return rgb(i, s.getValue(IntegratedDoor.PAINT));
            }
            pos = pos.below(s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? 1 : 2);
            s = world.getBlockState(pos);
        }
        // Seats and ports have a floor or shell cell directly underneath.
        for (int j = 0; j < 2 && !(s.getBlock() instanceof Engine); j++) {
            s = world.getBlockState(pos = pos.below());
        }
        if (s.getBlock() instanceof Engine engine) {
            int row = Engine.cell(s) % Layout.AREA / Layout.WIDTH;
            return rgb(
                    i,
                    Livery.read(
                            world, Engine.origin(s, pos), s.getValue(Engine.BACK), engine, row, i));
        }
        return rgb(i, Livery.FACTORY.color(i));
    }

    private final boolean seat, roof, item;
    private final Map<BakedQuad, BakedQuad> cache =
            Collections.synchronizedMap(new IdentityHashMap<>());

    PaintModels(BakedModel base, boolean seat, boolean roof, boolean item) {
        super(base);
        this.seat = seat;
        this.roof = roof;
        this.item = item;
    }

    @Override
    public BakedModel applyTransform(ItemDisplayContext c, PoseStack pose, boolean left) {
        originalModel.applyTransform(c, pose, left);
        return this;
    }

    // Reuse the same row meshes as the placed wagon, in the icon exporter's coordinates.
    // Cache by stock and quarter, never by the full combination or paint.
    private final Map<Integer, BakedModel> modules = new HashMap<>();

    @Override
    public List<BakedModel> getRenderPasses(ItemStack s, boolean fancy) {
        var layout = Sections.of(s);
        boolean straight = CargoEngine.straight(s);
        if (layout == null && !straight) {
            return List.of(this);
        }
        var parts = new ArrayList<BakedModel>(4);
        for (int i = 0; i < 4; i++) {
            int slot = i;
            var stock = layout == null ? Works.stock(s) : layout.at(i);
            parts.add(
                    modules.computeIfAbsent(
                            stock.ordinal() * 8 + i + (straight ? 4 : 0),
                            k -> module(stock, slot, straight)));
        }
        return parts;
    }

    private BakedModel module(Stock stock, int slot, boolean straight) {
        var quads = new ArrayList<BakedQuad>();
        var random = RandomSource.create(0);
        for (int row = slot * Sections.STEP; row < (slot + 1) * Sections.STEP; row++) {
            var state =
                    (straight
                                    ? stock.straight
                                            .get()
                                            .defaultBlockState()
                                            .setValue(CargoEngine.ROW, row)
                                    : stock.block
                                            .get()
                                            .defaultBlockState()
                                            .setValue(Engine.PART, Engine.section(row, 0)))
                            .setValue(Engine.BACK, Direction.SOUTH);
            var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            for (var q : model.getQuads(state, null, random, ModelData.EMPTY, null)) {
                int[] v = q.getVertices().clone();
                for (int n = 0; n < v.length; n += v.length / 4) {
                    v[n] =
                            mini(
                                    Float.intBitsToFloat(v[n])
                                            + Layout.CENTER
                                            - Layout.SPEC.renderColumn()
                                            - .5f);
                    v[n + 1] = mini(Float.intBitsToFloat(v[n + 1]) - 2);
                    v[n + 2] = mini(Float.intBitsToFloat(v[n + 2]) + row - Layout.LENGTH / 2f);
                }
                quads.add(
                        new BakedQuad(
                                v,
                                q.getTintIndex(),
                                q.getDirection(),
                                q.getSprite(),
                                q.isShade(),
                                q.hasAmbientOcclusion()));
            }
        }
        return new BakedModelWrapper<BakedModel>(originalModel) {
            @Override
            public List<BakedQuad> getQuads(BlockState s, Direction face, RandomSource random) {
                return face == null ? quads : List.of();
            }

            @Override
            public List<BakedQuad> getQuads(
                    BlockState s,
                    Direction face,
                    RandomSource random,
                    ModelData data,
                    RenderType type) {
                return getQuads(s, face, random);
            }
        };
    }

    private static int mini(float value) {
        return Float.floatToRawIntBits(.5f + .052f * value);
    }

    @Override
    public List<BakedQuad> getQuads(BlockState s, Direction face, RandomSource random) {
        return wrap(originalModel.getQuads(s, face, random));
    }

    @Override
    public List<BakedQuad> getQuads(
            BlockState s, Direction face, RandomSource random, ModelData data, RenderType type) {
        return wrap(originalModel.getQuads(s, face, random, data, type));
    }

    private List<BakedQuad> wrap(List<BakedQuad> quads) {
        if (quads.isEmpty()) {
            return quads;
        }
        return quads.stream().map(q -> cache.computeIfAbsent(q, this::mask)).toList();
    }

    private BakedQuad mask(BakedQuad quad) {
        var sprite = quad.getSprite();
        String path = sprite.contents().name().getPath();
        int[] v = quad.getVertices();
        int stride = v.length / 4;
        float y = 0;
        for (int f = 0; f < 4; f++) {
            y += Float.intBitsToFloat(v[f * stride + 1]) / 4;
        }
        if (item) {
            y = (y - .5f) / .052f + 2;
        }
        int zone =
                switch (path) {
                    case "block/cyan_concrete", "block/cyan_wool" -> seat ? 4 : 0;
                    case "block/orange_concrete" -> 1;
                    case "block/white_terracotta" -> seat || roof && y < 2 ? -1 : 2;
                    case "block/gray_concrete", "block/light_gray_concrete" ->
                            roof && y >= 4.22 ? 3 : -1;
                    default -> -1;
                };
        if (zone < 0) {
            return quad;
        }
        var white =
                Minecraft.getInstance()
                        .getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                        .apply(
                                ResourceLocation.withDefaultNamespace(
                                        path.endsWith("wool")
                                                ? "block/white_wool"
                                                : "block/white_concrete"));
        int[] copy = v.clone();
        for (int n = 0; n < copy.length; n += stride) {
            copy[n + 4] =
                    Float.floatToRawIntBits(
                            white.getU(sprite.getUOffset(Float.intBitsToFloat(v[n + 4]))));
            copy[n + 5] =
                    Float.floatToRawIntBits(
                            white.getV(sprite.getVOffset(Float.intBitsToFloat(v[n + 5]))));
        }
        return new BakedQuad(
                copy, zone, quad.getDirection(), white, quad.isShade(), quad.hasAmbientOcclusion());
    }
}
