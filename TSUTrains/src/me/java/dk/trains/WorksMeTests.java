package dk.trains;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.api.networking.security.IActionSource;
import appeng.api.orientation.BlockOrientation;
import appeng.api.orientation.RelativeSide;
import appeng.api.stacks.AEItemKey;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.*;
import de.mari_023.ae2wtlib.api.AE2wtlibComponents;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class WorksMeTests {
    @GameTest(template="empty",batch="controller_conflict",timeoutTicks=500)
    public static void oppositeEnds(GameTestHelper h){
        var level=h.getLevel();
        var player=h.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var bench=h.absolutePos(new BlockPos(6,8,6));
        var state=Works.BLOCK.get().defaultBlockState();
        level.setBlockAndUpdate(bench,state);
        Works.BLOCK.get().setPlacedBy(level,bench,state,player,Works.ITEM.get().getDefaultInstance());
        for(var side:new Direction[]{Direction.EAST,Direction.WEST}){
            var cable=appeng.api.parts.PartHelper.getOrPlacePartHost(level,bench.relative(side,2),false,player);
            cable.addPart(AEParts.GLASS_CABLE.item(appeng.api.util.AEColor.TRANSPARENT),null,player);
            level.setBlockAndUpdate(bench.relative(side,3),AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        }
        h.runAfterDelay(80,()->{
            var node=appeng.api.networking.GridHelper.getExposedNode(level,bench,Direction.DOWN);
            var east=appeng.api.networking.GridHelper.getExposedNode(level,bench.east(3),Direction.WEST);
            var west=appeng.api.networking.GridHelper.getExposedNode(level,bench.west(3),Direction.EAST);
            h.assertTrue(node.isActive()&&east.getGrid()==node.getGrid()&&west.getGrid()==node.getGrid(),"ad hoc network");
            level.setBlockAndUpdate(bench.east(3).above(),AEBlocks.CONTROLLER.block().defaultBlockState());
            h.runAfterDelay(80,()->{
                h.assertTrue(node.isActive()&&node.getGrid().getPathingService().getControllerState()==
                        appeng.api.networking.pathing.ControllerState.CONTROLLER_ONLINE,"one controller");
                level.setBlockAndUpdate(bench.west(3).above(),AEBlocks.CONTROLLER.block().defaultBlockState());
                h.runAfterDelay(80,()->{
                    var conflict=node.getGrid().getPathingService().getControllerState();
                    System.out.println("WORKS opposite cables: "+conflict+" active="+node.isActive());
                    h.assertTrue(conflict==appeng.api.networking.pathing.ControllerState.CONTROLLER_CONFLICT&&!node.isActive(),"two controllers");
                    level.removeBlock(bench.west(2),false);
                    h.runAfterDelay(80,()->{
                        h.assertTrue(node.isActive()&&west.getGrid()!=east.getGrid()&&west.isActive()&&east.isActive(),"split restores operation");
                        h.succeed();
                    });
                });
            });
        });
    }

    @GameTest(template="empty",batch="two_grids",timeoutTicks=300)
    public static void twoGrids(GameTestHelper h){
        var level=h.getLevel();
        var player=new net.neoforged.neoforge.common.util.FakePlayer(level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"TrainME")){
            @Override public boolean hasDisconnected(){return false;}
        };
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var inv=player.getInventory();
        var bench=h.absolutePos(new BlockPos(4,8,4));
        player.setPos(bench.getCenter().add(0,1,-2));
        var state=Works.BLOCK.get().defaultBlockState();
        level.setBlockAndUpdate(bench,state);
        Works.BLOCK.get().setPlacedBy(level,bench,state,player,Works.ITEM.get().getDefaultInstance());
        var menu=new Works.Menu(1,inv,net.minecraft.world.inventory.ContainerLevelAccess.create(level,bench));
        var drivePos=bench.below(2);
        level.setBlockAndUpdate(drivePos,AEBlocks.DRIVE.block().defaultBlockState());
        level.setBlockAndUpdate(drivePos.below(),AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        var reference=drivePos.east();
        level.setBlockAndUpdate(reference,AEBlocks.INTERFACE.block().defaultBlockState());
        var local=(DriveBlockEntity)level.getBlockEntity(drivePos);
        local.getInternalInventory().setItemDirect(0,AEItems.ITEM_CELL_64K.stack());
        var host=appeng.api.parts.PartHelper.getOrPlacePartHost(level,bench.below(),false,player);
        h.assertTrue(host!=null&&host.addPart(AEParts.GLASS_CABLE.item(appeng.api.util.AEColor.TRANSPARENT),null,player)!=null,"cable");
        // Every exterior connection except the front and work surface.
        for(int i=-1;i<=1;i++){
            var cell=bench.east(i);
            for(var side:Direction.values()){
                if(side==Direction.NORTH||side==Direction.UP||side==Direction.WEST&&i!=-1
                    ||side==Direction.EAST&&i!=1||side==Direction.DOWN&&i==0)continue;
                var cable=appeng.api.parts.PartHelper.getOrPlacePartHost(level,cell.relative(side),false,player);
                h.assertTrue(cable.addPart(AEParts.GLASS_CABLE.item(appeng.api.util.AEColor.TRANSPARENT),null,player)!=null,"wire "+i+" "+side);
            }
        }
        var pos=bench.south(5);
        var ap=AEBlocks.WIRELESS_ACCESS_POINT.block().defaultBlockState();
        var back=BlockOrientation.get(ap).getSide(RelativeSide.BACK);
        var other=back.getAxis().isVertical()?pos.east():pos.above();
        var access=pos.relative(back.getOpposite());
        level.setBlockAndUpdate(other,AEBlocks.DRIVE.block().defaultBlockState());
        level.setBlockAndUpdate(pos,AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        level.setBlockAndUpdate(access,ap);
        var remote=(DriveBlockEntity)level.getBlockEntity(other);
        remote.getInternalInventory().setItemDirect(0,AEItems.ITEM_CELL_64K.stack());
        var terminal=AEItems.WIRELESS_CRAFTING_TERMINAL.stack();
        GridLinkables.get(terminal.getItem()).link(terminal,GlobalPos.of(level.dimension(),access));
        ((IAEItemPowerStorage)terminal.getItem()).injectAEPower(terminal,50000,Actionable.MODULATE);
        h.runAfterDelay(100,()->{
            var a=local.getMainNode().getGrid().getStorageService().getInventory();
            var b=remote.getMainNode().getGrid().getStorageService().getInventory();
            var source=IActionSource.ofPlayer(player);
            menu.clickMenuButton(player,Stock.GOODS.ordinal());
            var bill=menu.cost();
            var node=appeng.api.networking.GridHelper.getExposedNode(level,bench,Direction.DOWN);
            for(int i=-1;i<=1;i++){
                var cell=bench.east(i);
                var cabinet=(Works.Display)level.getBlockEntity(cell);
                var port=appeng.api.networking.GridHelper.getExposedNode(level,cell,Direction.DOWN);
                h.assertTrue(port!=null&&port.getGrid()==node.getGrid(),"linked wing "+i);
                h.assertTrue(appeng.api.networking.GridHelper.getExposedNode(level,cell,Direction.UP)==null
                    &&appeng.api.networking.GridHelper.getExposedNode(level,cell,Direction.NORTH)==null,"blocked faces");
                h.assertTrue(cabinet.connected(Direction.DOWN)&&cabinet.connected(Direction.SOUTH)
                    &&cabinet.connected(Direction.WEST)==(i==-1)&&cabinet.connected(Direction.EAST)==(i==1),"socket mask "+i+" "+cabinet.connections);
                if(i!=0)h.assertTrue(port.getIdlePowerUsage()==0&&!port.hasFlag(appeng.api.networking.GridFlags.REQUIRE_CHANNEL),"passive wing");
            }
            var standard=appeng.api.networking.GridHelper.getExposedNode(level,reference,Direction.WEST);
            h.assertTrue(node!=null&&node.isActive()&&standard!=null&&standard.isActive()
                    &&node.hasFlag(appeng.api.networking.GridFlags.REQUIRE_CHANNEL)
                    &&node.getIdlePowerUsage()==standard.getIdlePowerUsage(),"same demand as ME interface");
            System.out.println("WORKS ME interface="+standard.getIdlePowerUsage()+" bench="+node.getIdlePowerUsage());
            h.assertTrue(menu.wired()&&a!=b,"independent wired network");
            var chest=AEItemKey.of(Items.CHEST);
            for(var part:bill.parts()){
                var key=AEItemKey.of(part.ingredient().getItems()[0]);
                int n=key.equals(chest)?10:part.count();
                h.assertTrue(a.insert(key,n,Actionable.MODULATE,source)==n,"fill local");
            }
            b.insert(chest,64,Actionable.MODULATE,source);
            inv.setItem(2,new ItemStack(Items.CHEST,3));
            h.assertTrue(!menu.clickMenuButton(player,Works.Menu.BUILD)&&inv.countItem(Items.CHEST)==3,"short bill");
            h.assertTrue(a.extract(chest,100,Actionable.SIMULATE,source)==10,"no premature extraction");
            inv.setItem(1,terminal);
            terminal.set(AE2wtlibComponents.PICK_BLOCK,false);
            menu.clickMenuButton(player,Works.Menu.ME);
            h.assertTrue(menu.status()==Works.Menu.Status.TERMINAL,"pick disabled");
            terminal.set(AE2wtlibComponents.PICK_BLOCK,true);
            menu.clickMenuButton(player,Works.Menu.ME);
            h.assertTrue(inv.getItem(2).getCount()==22&&menu.cost().ready(),"wireless deficit "+menu.status());
            h.assertTrue(a.extract(chest,100,Actionable.SIMULATE,source)==10,"button left cable alone");
            menu.clickMenuButton(player,Works.Menu.ME);
            h.assertTrue(b.extract(chest,100,Actionable.SIMULATE,source)==45,"no double request");
            inv.setItem(1,ItemStack.EMPTY);
            h.assertTrue(menu.clickMenuButton(player,Works.Menu.BUILD)&&menu.getCarried().is(Stock.GOODS.item.get()),"build without terminal");
            h.assertTrue(inv.countItem(Items.CHEST)==0&&a.extract(chest,100,Actionable.SIMULATE,source)==0,"exact charge");
            menu.input.setItem(0,menu.getCarried());
            menu.setCarried(ItemStack.EMPTY);
            menu.clickMenuButton(player,16+DyeColor.RED.getId());
            var dye=AEItemKey.of(Items.RED_DYE);
            int paint=menu.cost().parts().getFirst().count();
            a.insert(dye,paint,Actionable.MODULATE,source);
            inv.setItem(2,new ItemStack(Items.RED_DYE,2));
            h.assertTrue(menu.clickMenuButton(player,Works.Menu.BUILD)&&inv.countItem(Items.RED_DYE)==2
                    &&a.extract(dye,paint,Actionable.SIMULATE,source)==0,"wired repaint takes priority");
            level.removeBlock(bench.east(2),false);
            h.runAfterDelay(5,()->{
                h.assertTrue(!((Works.Display)level.getBlockEntity(bench.east())).connected(Direction.EAST),"remove collar");
                level.removeBlock(bench,false);
                h.succeed();
            });
        });
    }
}
