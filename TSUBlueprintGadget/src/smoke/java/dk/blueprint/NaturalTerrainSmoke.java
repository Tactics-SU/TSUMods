package dk.blueprint;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.nio.file.*;
import java.util.*;

final class NaturalTerrainSmoke {
    private static final int R = 160, N = R * 2 + 1;
    private static final int[] height = new int[N*N];
    private static final boolean[] wet = new boolean[N*N], river = new boolean[N*N];
    private static int x0, z0;
    private record Site(String name, int x, int z, int low, int high, boolean alongZ, int score) {
        BlockPos at(int u, int y, int v) {
            return new BlockPos(x + (alongZ ? v : u), y, z + (alongZ ? u : v));
        }
        boolean near(Site s) { return Math.abs(x-s.x) < 34 && Math.abs(z-s.z) < 34; }
    }

    static void run(Minecraft mc) {
        if (mc.screen != null || ClientSmoke.stage != 1) return;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        ClientSmoke.stage = 2;
        server.submit(() -> {
            var player = server.getPlayerList().getPlayer(id);
            var level = player.serverLevel();
            if (level != server.overworld()) throw new AssertionError("Expected overworld");
            x0 = 16 - R;
            z0 = 80 - R;
            var caves = scan(level);
            var sites = new ArrayList<Site>();
            for (String name : List.of("canyon", "river", "cliff", "cave")) {
                var picks = name.equals("cave") ? caves : surface(name);
                picks.sort(Comparator.comparingInt(Site::score).reversed());
                var best = picks.stream().filter(s -> sites.stream().noneMatch(s::near)).findFirst();
                if (best.isEmpty()) System.out.println("Natural missing " + name);
                else sites.add(best.get());
            }
            var report = new StringBuilder();
            for (var site : sites) test(player, site, report);
            try { Files.writeString(Path.of("natural.txt"), report); }
            catch (Exception e) { throw new RuntimeException(e); }
            if (sites.size()!=4) throw new AssertionError("Missing natural test site");
            System.out.println("Natural finished sites=" + sites.size());
        }).join();
        ClientSmoke.stage = 24;
    }

    private static ArrayList<Site> scan(ServerLevel level) {
        var caves = new ArrayList<Site>();
        var p = new BlockPos.MutableBlockPos();
        for (int z = z0; z < z0 + N; z++) for (int x = x0; x < x0 + N; x++) {
            var chunk = level.getChunk(x >> 4, z >> 4);
            int i = x-x0 + (z-z0)*N;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            for (; y > level.getMinBuildHeight(); y--) {
                var state = chunk.getBlockState(p.set(x,y,z));
                if (state.getFluidState().is(FluidTags.WATER)) {
                    wet[i] = true;
                    river[i] = level.getBiome(p).is(Biomes.RIVER) || level.getBiome(p).is(Biomes.FROZEN_RIVER);
                    break;
                }
                if (TerrainPlan.ground(state)) break;
            }
            height[i] = y;
            if ((x & 3) != 0 || (z & 3) != 0 || x < x0+18 || z < z0+18
                    || x >= x0+N-18 || z >= z0+N-18) continue;
            int ceiling = -60;
            for (int k = Math.min(42,y-10); k > -58; k--) {
                var state = chunk.getBlockState(p.set(x,k,z));
                if (state.isAir()) continue;
                if (ceiling-k >= 12 && TerrainPlan.ground(state))
                    caves.add(new Site("cave",x,z,k-12,k+8,false,ceiling-k-1));
                ceiling = state.getFluidState().isEmpty() ? k : -60;
            }
        }
        System.out.println("Natural scan origin=" + x0 + "," + z0 + " caves=" + caves.size());
        return caves;
    }

    private static ArrayList<Site> surface(String name) {
        var sites = new ArrayList<Site>();
        for (int z=18; z<N-18; z++) for (int x=18; x<N-18; x++) {
            int i = z*N+x;
            if (name.equals("river") ? !river[i] : wet[i]) continue;
            for (int d : new int[]{1,N}) {
                int lo = height[i], hi = lo, wetCount = 0, drop = 0;
                for (int k=-15; k<=15; k++) {
                    int j=i+k*d;
                    lo=Math.min(lo,height[j]);
                    hi=Math.max(hi,height[j]);
                    if (wet[j]) wetCount++;
                    if (Math.abs(k)<4) drop=Math.max(drop,Math.abs(height[j]-height[j+d]));
                }
                int left=height[i-15*d], right=height[i+15*d];
                int score = switch (name) {
                    case "canyon" -> wetCount == 0 ? Math.min(left,right)-height[i] : 0;
                    case "river" -> wetCount >= 4 && wetCount < 26 ? hi-lo+Math.min(wetCount,12) : 0;
                    default -> wetCount == 0 && Math.abs(left-right)>5 && Math.min(left,right)-lo <= 2
                            && hi-Math.max(left,right) <= 2 && Math.abs(height[i-4*d]-height[i+4*d]) >= 5
                            ? drop : 0;
                };
                if (score>0 && hi-lo < 100)
                    sites.add(new Site(name,x+x0,z+z0,lo-2,hi+3,d==N,score));
            }
        }
        return sites;
    }

    private static void test(ServerPlayer player, Site site, StringBuilder report) {
        var level = player.serverLevel();
        var a=site.at(-15,site.low,-10);
        var b=site.at(15,site.high,10);
        for (int z=(a.getZ()-1)>>4; z<=(b.getZ()+1)>>4; z++)
            for (int x=(a.getX()-1)>>4; x<=(b.getX()+1)>>4; x++) level.getChunk(x,z);
        var bounds = new CopyBounds(a,b);
        if (!bounds.fits()) throw new AssertionError("bounds");
        var plan = new TerrainPlan(bounds);
        plan.collect(level);
        if (site.name.equals("cave")) {
            var surface = new TerrainPlan(new CopyBounds(a, b.atY(90)));
            surface.collect(level);
            long buried = surface.cells.stream().filter(c -> c.pos.getY() <= site.high).count();
            System.out.println("Natural surface plan inside cave=" + buried);
            if (buried != 0) throw new AssertionError("Buried cave exposed");
        }
        var before = new HashMap<BlockPos,BlockState>();
        for (var p : BlockPos.betweenClosed(a.offset(-1,-1,-1), b.offset(1,1,1)))
            before.put(p.immutable(), level.getBlockState(p));
        int dirt=0, cobble=0, skipped=0, water=0, covered=0, changed=0, hidden=0;
        var placed = new HashSet<BlockPos>();
        for (var c : plan.cells) {
            if (!before.get(c.pos).isAir() || !c.pos.equals(BlockPos.max(c.pos,a)) || !c.pos.equals(BlockPos.min(c.pos,b)))
                throw new AssertionError("invalid placement " + c.pos);
            if (!TerrainFill.place(player, ItemStack.EMPTY, c)) { skipped++; continue; }
            placed.add(c.pos);
            if (c.state.is(Blocks.DIRT)) dirt++; else cobble++;
        }
        for (var e : before.entrySet()) {
            var p = e.getKey();
            var state = e.getValue();
            if (state.getFluidState().is(FluidTags.WATER)) {
                water++;
                if (state != level.getBlockState(p)) covered++;
            }
            if (!placed.contains(p) && level.getBlockState(p)!=state) {
                System.out.println("Natural neighbour " + p + " " + state + " -> " + level.getBlockState(p));
                changed++;
            }
            if (state.isAir() && p.getY()<site.high && !placed.contains(p)
                    && before.getOrDefault(p.above(),state).isSolid()) hidden++;
        }
        int second = 0;
        var repeat = new TerrainPlan(bounds);
        repeat.collect(level);
        second = repeat.cells.size();
        if (covered != 0 || skipped != 0) throw new AssertionError("Unexpected water change or skipped block");
        for (var c : repeat.cells)
            System.out.println("Natural residual " + c.pos + " " + c.state + " above " + level.getBlockState(c.pos.below()));
        String stats = site+" dirt="+dirt+" cobble="+cobble+" skip="+skipped+" water="+water+
                " waterChanged="+covered+" otherChanged="+changed+" roofAirLeft="+hidden+" repeat="+second;
        System.out.println("Natural " + stats);
        report.append(stats).append('\n');
        for (int y=site.high+1; y>=site.low-1; y--) {
            for (int u=-16; u<=16; u++) {
                var p = site.at(u,y,0);
                var state = before.get(p);
                report.append(placed.contains(p) ? level.getBlockState(p).is(Blocks.DIRT) ? 'D' : 'C'
                        : state.isAir() ? '.' : state.getFluidState().is(FluidTags.WATER) ? '~'
                        : TerrainPlan.ground(state) ? '#' : '+');
            }
            report.append('\n');
        }
    }
}
