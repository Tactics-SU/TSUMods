package dk.trains.wagon.infrastructure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = "tsutrains", value = Dist.CLIENT)
public class BerPhoto {
    static volatile int stage;
    static int ticks;
    static BlockPos pos;
    static final String LONG = "Четырёхполосная дорога с разделительной полосой и тротуарами";

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (stage == 98) {
            if (++ticks % 20 == 0) {
                mc.stop();
            }
            return;
        }
        if (Loop06.dock && lap > 0 && mc.player != null) {
            Dock.client(mc, lap);
        }
        if (Loop06.trip && lap > 0 && mc.player != null) {
            Trip.client(mc, lap);
        } else if (Loop06.platform && lap > 0 && mc.player != null) {
            PlatformTest.client(mc, lap);
        }
        if (mc.getOverlay() != null || ++ticks % (lap > 0 ? 4 : 10) != 0) {
            return;
        }
        System.out.println("Trains smoke stage " + stage + " " + mc.screen);
        if (ticks > 2100 || mc.screen instanceof DisconnectedScreen) {
            mc.stop();
            return;
        }
        if (stage == 0 && mc.screen instanceof TitleScreen) {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            mc.options.tutorialStep = TutorialSteps.NONE;
            stage++;
            if (Boolean.getBoolean("qa.resume")) {
                mc.createWorldOpenFlows().openWorld("Restart", () -> stage = 98);
                return;
            }
            var settings =
                    new LevelSettings(
                            "Trains QA",
                            GameType.CREATIVE,
                            false,
                            Difficulty.PEACEFUL,
                            true,
                            new GameRules(),
                            WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows()
                    .createFreshLevel(
                            Boolean.getBoolean("qa.restart")
                                    ? "Restart"
                                    : "QA-" + System.currentTimeMillis(),
                            settings,
                            new WorldOptions(1337, false, false),
                            regs ->
                                    regs.registryOrThrow(Registries.WORLD_PRESET)
                                            .getOrThrow(WorldPresets.FLAT)
                                            .createWorldDimensions(),
                            mc.screen);
            return;
        }
        if (stage == 0) {
            return;
        }
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
            return;
        }
        if (Boolean.getBoolean("qa.ui") && lap > 0) {
            UiCheck.client(mc, lap);
            return;
        }
        if (mc.screen != null) {
            return;
        }
        mc.options.hideGui = true;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 1) {
            stage = 2;
            server.execute(
                    () -> {
                        try {
                            var l = server.overworld();
                            var pl = server.getPlayerList().getPlayer(id);
                            if (!Boolean.getBoolean("qa.ui")) {
                                pl.setGameMode(GameType.SPECTATOR);
                            }
                            pl.teleportTo(0.5, -50, 0.5);
                            l.setDayTime(4000);
                            l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                            l.getGameRules()
                                    .getRule(GameRules.RULE_DOMOBSPAWNING)
                                    .set(false, server);
                            stage = 3;
                        } catch (Throwable ex) {
                            ex.printStackTrace();
                            stage = 98;
                        }
                    });
            return;
        }
        if (stage < 3) {
            return;
        }
        if (lap == 0) {
            mc.options.fov().set(48);
            lap = 1;
        }
        if (Boolean.getBoolean("qa.portal")) {
            if (finished) {
                stage = 98;
            } else {
                PortalRun.client(mc, lap);
            }
            return;
        }
        if (Boolean.getBoolean("qa.longTrain")) {
            if (finished) {
                stage = 98;
            } else {
                LongRun.client(mc, lap);
            }
            return;
        }
        if (Boolean.getBoolean("qa.yard")) {
            if (finished) {
                stage = 98;
            } else {
                Yard.client(mc, lap);
            }
            return;
        }
        if (!Loop06.dock && !Loop06.platform && ((lap > 45 && lap < 238 || lap > 645))) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "turn-" + lap + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
        if (finished) {
            stage = 98;
        }
    }

    static volatile int lap;
    static volatile int phase;
    static volatile boolean finished;

    @SubscribeEvent
    public static void serverLap(ServerTickEvent.Post event) {
        if (lap == 0 || finished) {
            return;
        }
        try {
            var server = event.getServer();
            var l = server.overworld();
            var pl = server.getPlayerList().getPlayers().getFirst();
            int n = lap++;
            if (Boolean.getBoolean("qa.portal")) {
                PortalRun.tick(l, pl, n);
                return;
            }
            if (Boolean.getBoolean("qa.longTrain")) {
                LongRun.tick(l, pl, n);
                return;
            }
            if (Boolean.getBoolean("qa.ui")) {
                return;
            }
            if (Boolean.getBoolean("qa.yard")) {
                Yard.tick(l, pl, n);
                return;
            }
            if (Boolean.getBoolean("qa.resume")) {
                Restart.check(n);
                return;
            }
            if (n == 25) {
                Loop06.layout(l, new BlockPos(0, -59, 0));
            }
            if (Loop06.dock) {
                Dock.tick(l, pl, n);
                return;
            }
            if (n == 75) {
                Loop06.assemble(l, pl.getUUID());
            }

            if (Loop06.trip) {
                Trip.tick(l, pl, n);
                if (Boolean.getBoolean("qa.restart")) {
                    Restart.save(n);
                }
                return;
            }
            if (Loop06.platform) {
                PlatformTest.tick(l, pl, n);
                return;
            }
            if (Loop06.engine) {
                if (n == 30) {
                    pl.teleportTo(l, -13, -52, -24, -45, 15);
                }
                if (n == 100) {
                    pl.teleportTo(l, -9, -53, 2, -120, 16);
                }
                if (n == 125) {
                    pl.teleportTo(l, 1.75, -55.14, -1.18, 157, 24);
                }
                if (n == 147) {
                    pl.teleportTo(l, -21, -53.5, -12, -87, 9);
                }
                if (n == 191) {
                    pl.teleportTo(l, -22, -48, -54, -35, 21);
                }
                if (n == 607) {
                    pl.teleportTo(l, 16, -53, -26, 45, 11);
                }
            } else {
                if (n == 30) {
                    pl.teleportTo(l, -7, -54, -23, -47, 19);
                }
                if (n == 102) {
                    pl.teleportTo(l, -7, -54, 24, -133, 19);
                }
                if (n == 140) {
                    pl.teleportTo(l, -13, -50, 10, -90, 26);
                }
                if (!Loop06.engine && n == 190) {
                    pl.teleportTo(l, -10, -49, -49, -10, 22);
                }
                if (!Loop06.engine && n == 600) {
                    pl.teleportTo(l, -8, -53, 24, -134, 19);
                }
            }
            if (n == 140) {
                Loop06.report("station");
            }
            if (n == 150) {
                Loop06.train.leaveStation();
            }
            if (n < 155) {
                return;
            }
            if (n == 185) {
                Loop06.report("moving");
            }
            if (phase == 0 && Loop06.step()) {
                Loop06.train.arriveAt(Loop06.stop.getStation());
                phase = n;
            }
            if (phase > 0 && n == phase + 60) {
                Loop06.report("return");
                finished = true;
            }
            if (n > 850) {
                finished = true;
            }
        } catch (Throwable ex) {
            ex.printStackTrace();
            finished = true;
        }
    }
}
