package dev.storageencoder;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SegmentableBlock;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.*;
import static dev.storageencoder.Model.*;

public final class Smoke implements FabricClientGameTest {
    static void press(Panel panel,String title) {
        var button=panel.children().stream().filter(net.minecraft.client.gui.components.Button.class::isInstance)
                .map(net.minecraft.client.gui.components.Button.class::cast)
                .filter(b->b.getMessage().getString().equals(title)).findFirst().orElseThrow();
        if (!button.active) throw new AssertionError("Inactive button: "+title);
        button.onPress(null);
    }
    static void open(ClientGameTestContext t,BlockPos pos) {
        t.runOnClient(mc->mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false)));
        t.waitFor(mc->StorageEncoder.instance.deposit!=null && StorageEncoder.instance.deposit.synced);
        t.waitTicks(6);
    }
    static void close(ClientGameTestContext t) {
        t.runOnClient(mc->mc.player.closeContainer());
        t.waitTicks(3);
    }
    @Override public void runTest(ClientGameTestContext test) {
        try (var game=test.worldBuilder().create()) {
            game.getConnection().waitForChunksDownload();
            var mod=StorageEncoder.instance;
            test.waitFor(mc->mod.world!=null && mc.gui.screen()==null);
            var p=test.computeOnClient(mc->mc.player.blockPosition().east(2));
            var splitChest=p.west(2).south(3);
            var potBlocks=BuiltInRegistries.BLOCK.stream().filter(FlowerPotBlock.class::isInstance).toList();
            var garden=p.west(8).south(5).above(7);
            var dry=p.east(4).south(6).above(19);
            var dead=java.util.List.of(Blocks.DEAD_TUBE_CORAL,Blocks.DEAD_BRAIN_CORAL,Blocks.DEAD_BUBBLE_CORAL,
                    Blocks.DEAD_FIRE_CORAL,Blocks.DEAD_HORN_CORAL,Blocks.DEAD_TUBE_CORAL_FAN,Blocks.DEAD_BRAIN_CORAL_FAN,
                    Blocks.DEAD_BUBBLE_CORAL_FAN,Blocks.DEAD_FIRE_CORAL_FAN,Blocks.DEAD_HORN_CORAL_FAN,Blocks.DEAD_HORN_CORAL_FAN);
            var far=p.east(40).above(5);
            var floor=p.west(5).above(12).south(12);
            var floorBlocks=new java.util.ArrayList<>(java.util.List.of(Blocks.CHORUS_FLOWER,Blocks.SMALL_DRIPLEAF,
                    Blocks.BIG_DRIPLEAF,Blocks.BIG_DRIPLEAF_STEM,Blocks.FIREFLY_BUSH,Blocks.PINK_PETALS,
                    Blocks.WILDFLOWERS,Blocks.LEAF_LITTER,Blocks.SNOW,Blocks.SNOW,Blocks.MOSS_CARPET,Blocks.PALE_MOSS_CARPET));
            for (var dye:DyeColor.values()) floorBlocks.add(Blocks.CARPET.pick(dye));
            game.getServer().runOnServer(server->{
                game.getConnection().getServerPlayer().setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                var level=server.overworld();
                level.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(p,Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(p.south(2),Blocks.STONE.defaultBlockState());
                var chest=(Container)level.getBlockEntity(p);
                chest.setItem(26,new ItemStack(Items.SHEARS));
                chest.setItem(25,new ItemStack(Items.BARRIER,1));
                var doublePos=p.west(4);
                level.setBlockAndUpdate(doublePos,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE,ChestType.LEFT));
                level.setBlockAndUpdate(doublePos.east(),Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE,ChestType.RIGHT));
                ((Container)level.getBlockEntity(doublePos)).setItem(26,new ItemStack(Items.BARRIER,55));
                level.setBlockAndUpdate(p.north(2),Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(splitChest,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE,ChestType.LEFT));
                level.setBlockAndUpdate(splitChest.east(),Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE,ChestType.RIGHT));
                // Two rows at different heights. The first selected coordinate is index zero.
                var first=p.east(4).south(6);
                for (int i=0;i<floorBlocks.size();i++) {
                    var support=floor.north(i);
                    var top=support.above();
                    var display=floorBlocks.get(i);
                    level.setBlockAndUpdate(support,(i==0?Blocks.END_STONE:i<8?Blocks.MOSS_BLOCK:Blocks.CALCITE).defaultBlockState());
                    var state=display.defaultBlockState();
                    if (display==Blocks.SMALL_DRIPLEAF) {
                        DoublePlantBlock.placeAt(level,state,top,3);
                    } else if (display==Blocks.BIG_DRIPLEAF_STEM) {
                        level.setBlock(top,state,2);
                        level.setBlock(top.above(),state,2);
                        level.setBlockAndUpdate(top.above(2),Blocks.BIG_DRIPLEAF.defaultBlockState());
                    } else {
                        if (state.hasProperty(SegmentableBlock.AMOUNT)) state=state.setValue(SegmentableBlock.AMOUNT,4);
                        if (i==9) state=state.setValue(SnowLayerBlock.LAYERS,8);
                        level.setBlockAndUpdate(top,state);
                    }
                }
                for (int i=0;i<potBlocks.size();i++) {
                    var base=garden.west(i/10).north(i%10);
                    level.setBlockAndUpdate(base,Blocks.CALCITE.defaultBlockState());
                    level.setBlockAndUpdate(base.above(),potBlocks.get(i).defaultBlockState());
                }
                var layer=first.above(15);
                for (int i=0;i<5;i++) {
                    level.setBlockAndUpdate(layer.north(i),Blocks.CALCITE.defaultBlockState());
                    level.setBlockAndUpdate(layer.north(i).east(2),Blocks.STONE.defaultBlockState());
                }
                var lichen=Blocks.GLOW_LICHEN.defaultBlockState();
                var vein=Blocks.SCULK_VEIN.defaultBlockState();
                level.setBlockAndUpdate(layer.east(),lichen.setValue(MultifaceBlock.getFaceProperty(Direction.WEST),true));
                level.setBlockAndUpdate(layer.north().east(),lichen.setValue(MultifaceBlock.getFaceProperty(Direction.WEST),true)
                        .setValue(MultifaceBlock.getFaceProperty(Direction.EAST),true));
                level.setBlockAndUpdate(layer.north(2).below(),vein.setValue(MultifaceBlock.getFaceProperty(Direction.UP),true));
                level.setBlockAndUpdate(layer.north(3).above(),vein.setValue(MultifaceBlock.getFaceProperty(Direction.DOWN),true));
                level.setBlockAndUpdate(layer.north(3).east(),vein.setValue(MultifaceBlock.getFaceProperty(Direction.WEST),true));
                level.setBlockAndUpdate(layer.north(4).east(),vein.setValue(MultifaceBlock.getFaceProperty(Direction.WEST),true));
                level.setBlockAndUpdate(layer.north(4).west(),lichen.setValue(MultifaceBlock.getFaceProperty(Direction.EAST),true));
                var signs=first.above(7);
                var wall=first.above(11);
                var mounts=java.util.List.of(Blocks.SHELF_MUSHROOM,Blocks.WALL_TORCH,Blocks.SOUL_WALL_TORCH,
                        Blocks.COPPER_WALL_TORCH,Blocks.REDSTONE_WALL_TORCH,Blocks.OAK_SHELF,Blocks.BAMBOO_SHELF,
                        Blocks.LADDER,Blocks.STONE_BUTTON,Blocks.LEVER,Blocks.OAK_WALL_SIGN,Blocks.END_ROD);
                for (int i=0;i<16;i++) level.setBlockAndUpdate(wall.north(i),Blocks.CALCITE.defaultBlockState());
                for (int i=0;i<mounts.size();i++) {
                    var shown=mounts.get(i).defaultBlockState();
                    var face=i%2==0 ? Direction.EAST : Direction.WEST;
                    shown=shown.setValue(shown.hasProperty(BlockStateProperties.FACING)?
                            BlockStateProperties.FACING:BlockStateProperties.HORIZONTAL_FACING,face);
                    level.setBlockAndUpdate(wall.north(i).relative(face),shown);
                }
                level.setBlockAndUpdate(wall.north(12).below(),Blocks.OAK_TRAPDOOR.defaultBlockState()
                        .setValue(BlockStateProperties.OPEN,true));
                level.setBlockAndUpdate(wall.north(13).below(),Blocks.IRON_TRAPDOOR.defaultBlockState());
                level.setBlockAndUpdate(wall.north(14).east(),Blocks.OBSERVER.defaultBlockState()
                        .setValue(BlockStateProperties.FACING,Direction.EAST));
                level.setBlockAndUpdate(wall.north(14).west(),Blocks.OAK_SHELF.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST));
                level.setBlockAndUpdate(wall.north(14).west(2),Blocks.CALCITE.defaultBlockState());
                for (var face:java.util.List.of(Direction.EAST,Direction.WEST))
                    level.setBlockAndUpdate(wall.north(15).relative(face),Blocks.WALL_TORCH.defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING,face));
                for (int i=0;i<6;i++) level.setBlockAndUpdate(signs.north(i),Blocks.CALCITE.defaultBlockState());
                level.setBlockAndUpdate(signs.below(),Blocks.OAK_HANGING_SIGN.defaultBlockState());
                level.setBlockAndUpdate(signs.north().below(),Blocks.OAK_HANGING_SIGN.defaultBlockState());
                level.setBlockAndUpdate(signs.north(2).below(),Blocks.BAMBOO_HANGING_SIGN.defaultBlockState());
                level.setBlockAndUpdate(signs.north(3).below().west(),Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(signs.north(3).below(),Blocks.CHERRY_WALL_HANGING_SIGN.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH));
                var seats=first.west().south(2);
                level.setBlockAndUpdate(seats.south(),Blocks.CALCITE.defaultBlockState());
                for (int i=0;i<16;i++) {
                    var support=seats.north(i);
                    level.setBlockAndUpdate(support,Blocks.CALCITE.defaultBlockState());
                    var seat=new Cushion(EntityTypes.CUSHION,level);
                    seat.snapTo(Vec3.atBottomCenterOf(support.above()),0,0);
                    seat.setColor(DyeColor.values()[i]);
                    if (!level.addFreshEntity(seat)) throw new AssertionError("Cushion spawn failed");
                }
                var corals=first.east(3);
                for (int i=0;i<dead.size();i++) {
                    var support=dry.north(i);
                    level.setBlockAndUpdate(support,Blocks.CALCITE.defaultBlockState());
                    level.setBlockAndUpdate(support.above(),dead.get(i).defaultBlockState()
                            .setValue(BlockStateProperties.WATERLOGGED,false));
                }
                level.setBlockAndUpdate(far.west(2),Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(far,Blocks.CALCITE.defaultBlockState());
                level.setBlockAndUpdate(far.above(),Blocks.DEAD_FIRE_CORAL_FAN.defaultBlockState()
                        .setValue(BlockStateProperties.WATERLOGGED,false));
                var roots=first.east(5);
                for (int i=0;i<5;i++) {
                    level.setBlockAndUpdate(roots.north(i),Blocks.MANGROVE_ROOTS.defaultBlockState()
                            .setValue(BlockStateProperties.WATERLOGGED,true));
                    level.setBlockAndUpdate(roots.north(i).above(),(i%2==0 ? Blocks.FIRE_CORAL_FAN : Blocks.TUBE_CORAL)
                            .defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,false));
                }
                level.setBlockAndUpdate(roots.north(5),Blocks.MANGROVE_ROOTS.defaultBlockState());
                var wet=Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT,true)
                        .setValue(LeavesBlock.WATERLOGGED,true);
                for (int i=0;i<6;i++) level.setBlockAndUpdate(corals.north(i),wet);
                level.setBlockAndUpdate(corals.north(6),wet.setValue(LeavesBlock.WATERLOGGED,false));
                var displays=java.util.List.of(Blocks.TUBE_CORAL,Blocks.BRAIN_CORAL_FAN,Blocks.BRAIN_CORAL_FAN,
                        Blocks.HORN_CORAL,Blocks.DEAD_FIRE_CORAL);
                for (int i=0;i<displays.size();i++)
                    level.setBlockAndUpdate(corals.north(i).above(),displays.get(i).defaultBlockState()
                            .setValue(BlockStateProperties.WATERLOGGED,false));
                level.setBlockAndUpdate(first.south(),Blocks.QUARTZ_BLOCK.defaultBlockState());
                for (int i=0;i<12;i++) {
                    var cell=first.north(i);
                    var block=switch (i) {
                        case 0 -> Blocks.OAK_PLANKS;
                        case 1,2,3,6 -> Blocks.GLASS;
                        case 9 -> Blocks.QUARTZ_BLOCK;
                        case 10 -> Blocks.OAK_FENCE;
                        case 11 -> Blocks.BIRCH_FENCE;
                        default -> i%2==0 ? Blocks.GOLD_BLOCK : Blocks.IRON_BLOCK;
                    };
                    level.setBlockAndUpdate(cell,block.defaultBlockState());
                    level.setBlockAndUpdate(cell.above(2),Blocks.STONE.defaultBlockState());
                    var above=cell.above(3);
                    if (i==10) {
                        var frame=new ItemFrame(level,above,Direction.UP);
                        frame.setItem(new ItemStack(Items.IRON_DOOR));
                        if (!level.addFreshEntity(frame)) throw new AssertionError("Floor frame");
                        continue;
                    }
                    var exhibit=switch (i) {
                        case 0 -> Blocks.POTTED_POPPY.defaultBlockState();
                        case 1,2 -> Blocks.POTTED_BAMBOO.defaultBlockState();
                        case 3,4 -> Blocks.IRON_CHAIN.defaultBlockState().setValue(BlockStateProperties.AXIS,
                                i==3?Direction.Axis.X:Direction.Axis.Z);
                        case 5 -> Blocks.FLOWER_POT.defaultBlockState();
                        case 6 -> Blocks.OAK_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE,AttachFace.FLOOR);
                        case 7 -> Blocks.OAK_PRESSURE_PLATE.defaultBlockState();
                        case 8 -> Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE.defaultBlockState();
                        case 9 -> Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE.defaultBlockState();
                        default -> Blocks.POTTED_OAK_SAPLING.defaultBlockState();
                    };
                    level.setBlockAndUpdate(above,exhibit);
                }
                int offset=0;
                level.setBlockAndUpdate(p.above(3).south(3),Blocks.GLASS.defaultBlockState());
                for (Direction face:java.util.List.of(Direction.UP,Direction.DOWN,Direction.EAST)) {
                    var support=p.above(3).south(offset++);
                    level.setBlockAndUpdate(support,Blocks.GLASS.defaultBlockState());
                    var frame=new ItemFrame(level,support.relative(face),face);
                    frame.setItem(new ItemStack(Items.ENDER_PEARL));
                    level.addFreshEntity(frame);
                }
            });
            test.waitFor(mc->mc.player.hasInfiniteMaterials() && mc.level.getBlockState(p).getBlock()==Blocks.CHEST
                    && mc.level.getBlockState(p.south(2)).getBlock()==Blocks.STONE);
            test.waitTicks(10);
            test.runOnClient(mc->{
                if (!mc.player.hasInfiniteMaterials()) throw new AssertionError("Expected creative world");
                var first=p.east(4).south(6);
                if (potBlocks.size()<40) throw new AssertionError("Missing pots");
                for (int i=0;i<potBlocks.size();i++) {
                    var base=garden.west(i/10).north(i%10);
                    var id=BuiltInRegistries.BLOCK.getKey(potBlocks.get(i)).getPath();
                    var expectedId=id.replaceFirst("^potted_","").replaceFirst("azalea_bush$","azalea");
                    for (var at:java.util.List.of(base,base.above())) {
                        var sample=mod.world.read(WorldIO.point(at));
                        var found=mod.world.stack(sample);
                        if (sample.issue()!=null || sample.blockId()!=null || found.isEmpty() ||
                                !BuiltInRegistries.ITEM.getKey(found.getItem()).getPath().equals(expectedId))
                            throw new AssertionError("Wrong pot "+id+" at "+at+" got "+found);
                    }
                }
                System.out.println("Verified "+potBlocks.size()+" pot variants at both heights");
                var floorLane=new Lane(false,9,new Line(WorldIO.point(floor),WorldIO.point(floor.north(floorBlocks.size()-1))));
                mod.world.scan(floorLane,true);
                var floorView=new Model();
                floorView.lanes.put("L9",floorLane);
                var floorEntries=floorView.entries();
                if (floorEntries.size()!=floorBlocks.size()) throw new AssertionError("Collapsed floor exhibits "+floorLane.raw);
                var previousHit=mc.hitResult;
                try {
                    for (int i=0;i<floorBlocks.size();i++) {
                        var expected=i==3?Items.BIG_DRIPLEAF:floorBlocks.get(i).asItem();
                        var e=floorEntries.get(i);
                        if (e.index()!=i || e.sample().issue()!=null || mod.world.stack(e.sample()).getItem()!=expected)
                            throw new AssertionError("Expected floor exhibit "+expected+" at "+i+" got "+e);
                        for (int dy=1;dy<=(i==1?2:i==3?3:1);dy++) {
                            var top=floor.north(i).above(dy);
                            mc.hitResult=new BlockHitResult(Vec3.atCenterOf(top),Direction.UP,top,false);
                            if (!mod.world.aim().equals(floorLane.line.at(i))) throw new AssertionError("Floor endpoint "+i+" "+dy);
                        }
                    }
                } finally { mc.hitResult=previousHit; }
                System.out.println("Verified "+floorEntries.size()+" floor exhibits and their endpoints");
                var layer=first.above(15);
                var layers=new Lane(false,7,new Line(WorldIO.point(layer),WorldIO.point(layer.north(4))));
                mod.world.scan(layers,true);
                var view=new Model();
                view.lanes.put("L7",layers);
                var scanned=view.entries();
                if (scanned.size()!=5 || !"同格多个展品".equals(layers.raw.get(4).issue()))
                    throw new AssertionError("Multiface conflict or hidden entries "+layers.raw);
                for (int i=0;i<4;i++) {
                    var entry=scanned.get(i);
                    var item=i<2?Items.GLOW_LICHEN:Items.SCULK_VEIN;
                    if (entry.index()!=i || entry.sample().limit()!=64 || mod.world.stack(entry.sample()).getItem()!=item)
                        throw new AssertionError("Multiface mapping "+entry);
                }
                if (mod.world.stack(mod.world.read(WorldIO.point(layer.east(2)))).getItem()!=Items.STONE ||
                        mod.world.stack(mod.world.read(WorldIO.point(layer.north().east(2)))).getItem()!=Items.GLOW_LICHEN)
                    throw new AssertionError("Wrong adjacent backing");
                var signs=first.above(7);
                var row=new Lane(false,2,new Line(WorldIO.point(signs),WorldIO.point(signs.north(4))));
                var wall=first.above(11);
                var mountedRow=new Lane(false,6,new Line(WorldIO.point(wall),WorldIO.point(wall.north(15))));
                mod.world.scan(mountedRow,true);
                var mountedView=new Model();
                mountedView.lanes.put("L6",mountedRow);
                var mountedItems=java.util.List.of(Items.SHELF_MUSHROOM,Items.TORCH,Items.SOUL_TORCH,Items.COPPER_TORCH,
                        Items.REDSTONE_TORCH,Items.OAK_SHELF,Items.BAMBOO_SHELF,Items.LADDER,Items.STONE_BUTTON,
                        Items.LEVER,Items.OAK_SIGN,Items.END_ROD,Items.OAK_TRAPDOOR,Items.IRON_TRAPDOOR,Items.CALCITE);
                var mountedEntries=mountedView.entries();
                if (mountedEntries.size()!=15 || mountedView.hiddenEntries().getFirst().index()!=14
                        || !"同格多个展品".equals(mountedRow.raw.get(15).issue()))
                    throw new AssertionError("Mounted conflict "+mountedRow.raw);
                mountedView.setVisible(mountedView.hiddenEntries().getFirst(),true);
                mountedEntries=mountedView.entries();
                for (int i=0;i<mountedItems.size();i++) {
                    var e=mountedEntries.get(i);
                    var item=mod.world.stack(e.sample());
                    if (item.getItem()!=mountedItems.get(i) || e.index()!=i || e.group()!=i/10+1 || e.slot()!=i%10+1)
                        throw new AssertionError("Mounted exhibit "+i+" "+item+" "+e.sample());
                }
                if (mod.world.stack(mod.world.read(WorldIO.point(wall.north(14).west(2)))).getItem()!=Items.OAK_SHELF)
                    throw new AssertionError("Adjacent lane shelf");
                mod.world.scan(row,true);
                var sight=new Model();
                sight.lanes.put("L2",row);
                var actual=sight.entries();
                var signItems=java.util.List.of(Items.OAK_HANGING_SIGN,Items.OAK_HANGING_SIGN,
                        Items.BAMBOO_HANGING_SIGN,Items.CHERRY_HANGING_SIGN);
                if (actual.size()!=signItems.size() || sight.hiddenEntries().getFirst().index()!=4)
                    throw new AssertionError("Sign count "+row.raw);
                var frames=new Lane(true,9,new Line(WorldIO.point(p.above(3).south(3)),WorldIO.point(p.above(3))));
                mod.world.scan(frames,true);
                if (!frames.hidden(0) || frames.hidden(1) || frames.hidden(2) || frames.hidden(3))
                    throw new AssertionError("Frame gap "+frames.raw);
                for (int i=0;i<actual.size();i++) {
                    var entry=actual.get(i);
                    var stack=mod.world.stack(entry.sample());
                    if (entry.index()!=i || entry.slot()!=i+1 || entry.sample().limit()!=16 || stack.getItem()!=signItems.get(i))
                        throw new AssertionError("Hanging sign "+i+" "+stack);
                }
                var hit=mc.hitResult;
                try {
                    for (var face:java.util.List.of(Direction.WEST,Direction.EAST)) {
                        var shared=layer.north().east();
                        mc.hitResult=new BlockHitResult(Vec3.atCenterOf(shared),face,shared,false);
                        if (!mod.world.aim().equals(WorldIO.point(shared.relative(face.getOpposite()))))
                            throw new AssertionError("Multiface endpoint "+face);
                    }
                    mc.hitResult=new BlockHitResult(Vec3.atCenterOf(signs.below()),Direction.NORTH,signs.below(),false);
                    if (!mod.world.aim().equals(WorldIO.point(signs))) throw new AssertionError("Sign endpoint");
                    for (int i:java.util.List.of(1,6,11,12,13)) {
                        var support=wall.north(i);
                        var exhibit=support.relative(i>=12?Direction.DOWN:i%2==0?Direction.EAST:Direction.WEST);
                        mc.hitResult=new BlockHitResult(Vec3.atCenterOf(exhibit),Direction.NORTH,exhibit,false);
                        if (!mod.world.aim().equals(WorldIO.point(support))) throw new AssertionError("Mounted endpoint "+i);
                    }
                } finally { mc.hitResult=hit; }
                var seats=first.west().south(2);
                var seatRow=new Lane(false,4,new Line(WorldIO.point(seats),WorldIO.point(seats.north(15))));
                mod.world.scan(seatRow,true);
                Model seatPreview=new Model();
                seatPreview.lanes.put("L4",seatRow);
                var entries=seatPreview.entries();
                if (entries.size()!=16 || mod.world.stack(mod.world.read(WorldIO.point(seats.south()))).getItem()!=Items.CALCITE)
                    throw new AssertionError("Cushion row mapping "+seatRow.raw);
                for (int i=0;i<16;i++) {
                    var e=entries.get(i);
                    if (e.sample().issue()!=null || mod.world.stack(e.sample()).getItem()!=Items.CUSHION.pick(DyeColor.values()[i])
                            || e.group()!=i/10+1 || e.slot()!=i%10+1)
                        throw new AssertionError("Cushion color/slot "+i+" "+e);
                }
                var roots=first.east(5);
                for (int i=0;i<6;i++) {
                    var got=mod.world.read(WorldIO.point(roots.north(i)));
                    if (mod.world.stack(got).getItem()!=(i==5 ? Items.MANGROVE_ROOTS : i%2==0 ? Items.FIRE_CORAL_FAN : Items.TUBE_CORAL))
                        throw new AssertionError("Root slot "+i+" "+got);
                }
                Lane check=new Lane(false,5,new Line(WorldIO.point(first),WorldIO.point(first.north(11))));
                mod.world.scan(check,true);
                Model preview=new Model();
                preview.lanes.put("L5",check);
                var visible=preview.entries();
                if (!visible.stream().map(Entry::index).toList().equals(java.util.List.of(0,4,5,6,7,8,9,10,11))
                        || mod.world.stack(visible.getFirst().sample()).getItem()!=Items.OAK_PLANKS
                        || mod.world.stack(check.raw.get(9)).getItem()!=Items.QUARTZ_BLOCK
                        || mod.world.stack(check.raw.get(10)).getItem()!=Items.OAK_FENCE
                        || visible.getLast().group()!=2 || visible.getLast().slot()!=2)
                    throw new AssertionError("Coordinate ordering or placeholder error: "+visible);
                Lane pots=new Lane(true,5,new Line(WorldIO.point(first.above(3)),WorldIO.point(first.above(3).north(11))));
                mod.world.scan(pots,true);
                if (mod.world.stack(pots.raw.getFirst()).getItem()!=Items.POPPY
                        || mod.world.stack(pots.raw.get(5)).getItem()!=Items.FLOWER_POT
                        || mod.world.stack(pots.raw.getLast()).getItem()!=Items.OAK_SAPLING)
                    throw new AssertionError("Potted plant scan failed");
                var mixed=new Lane(false,8,new Line(WorldIO.point(first.above(2)),WorldIO.point(first.above(2).north(11))));
                mod.world.scan(mixed,true);
                var mixedView=new Model();
                mixedView.lanes.put("L8",mixed);
                var expectedRow=java.util.List.of(Items.POPPY,Items.BAMBOO,Items.BAMBOO,Items.IRON_CHAIN,
                        Items.IRON_CHAIN,Items.FLOWER_POT,Items.OAK_BUTTON,Items.OAK_PRESSURE_PLATE,
                        Items.HEAVY_WEIGHTED_PRESSURE_PLATE,Items.LIGHT_WEIGHTED_PRESSURE_PLATE,Items.IRON_DOOR,Items.OAK_SAPLING);
                var mixedEntries=mixedView.entries();
                if (mixedEntries.size()!=expectedRow.size()) throw new AssertionError("Mixed row "+mixed.raw);
                try {
                    for (int i=0;i<expectedRow.size();i++) {
                        var e=mixedEntries.get(i);
                        if (e.index()!=i || e.group()!=i/10+1 || e.slot()!=i%10+1 || e.sample().issue()!=null ||
                                mod.world.stack(e.sample()).getItem()!=expectedRow.get(i))
                            throw new AssertionError("Mixed exhibit "+i+" "+e);
                        if (i==10) continue;
                        var top=first.above(3).north(i);
                        mc.hitResult=new BlockHitResult(Vec3.atCenterOf(top),Direction.UP,top,false);
                        if (!mod.world.aim().equals(WorldIO.point(top.below()))) throw new AssertionError("Top endpoint "+i);
                    }
                } finally { mc.hitResult=hit; }
                var base=first.east(3);
                var reef=new Lane(false,3,new Line(WorldIO.point(base),WorldIO.point(base.north(6))));
                mod.world.scan(reef,true);
                var reefView=new Model();
                reefView.lanes.put("L3",reef);
                if (reefView.entries().size()!=7 || mod.world.stack(reef.raw.get(0)).getItem()!=Items.TUBE_CORAL
                        || mod.world.stack(reef.raw.get(1)).getItem()!=Items.BRAIN_CORAL_FAN
                        || mod.world.stack(reef.raw.get(2)).getItem()!=Items.BRAIN_CORAL_FAN
                        || mod.world.stack(reef.raw.get(3)).getItem()!=Items.HORN_CORAL
                        || reef.raw.get(4).issue()==null || reef.raw.get(5).issue()==null
                        || mod.world.stack(reef.raw.get(6)).getItem()!=Items.OAK_LEAVES)
                    throw new AssertionError("Waterlogged leaf scan failed "+reef.raw);
                Point target=WorldIO.point(p.south(2));
                Lane lane=new Lane(false,1,new Line(target,target));
                mod.model().lanes.put("L1",lane);
                mod.model().lanes.put("R1",new Lane(true,1,new Line(WorldIO.point(p.above(3)),WorldIO.point(p.above(3).south(2)))));
                mod.scan(true);
                Entry e=mod.model().entries().getFirst();
                mod.startOrder(sequence(5,10));
                mod.bindOrdered(WorldIO.point(p));
                if (mod.cursor!=1 || mod.part!=1) throw new AssertionError("Second lane chest missing");
                mod.bindOrdered(WorldIO.point(splitChest));
                if (mod.cursor!=2 || mod.limit!=16) throw new AssertionError("Expected lane 1 (16)");
                try {
                    mod.bindOrdered(WorldIO.point(splitChest.east()));
                    throw new AssertionError("Accepted other half of same chest");
                } catch (IllegalArgumentException expected) {
                    if (mod.cursor!=2) throw new AssertionError("Duplicate advanced the sequence");
                }
                mod.cancel();
                mod.startOrder(sequence(5,10));
                if (mod.cursor!=2 || mod.limit!=16) throw new AssertionError("Resume lost place");
                mod.cancel();
                mod.model().boxes.put(e.key(Kind.SLOT),mod.world.chest(WorldIO.point(p.north(2))));
                mod.model().boxes.put(e.key(Kind.GROUP),mod.world.chest(WorldIO.point(p.west(4))));
            });
            test.getInput().pressKey(mod.open);
            test.waitForScreen(Panel.class);
            test.takeScreenshot("items");
            test.runOnClient(mc->{
                var panel=(Panel)mc.gui.screen();
                press(panel,"移除");
                press(panel,"已隐藏");
                var model=mod.model();
                var lane=model.lanes.get("L1");
                mod.world.scan(lane,true);
                if (!lane.hidden(0) || model.hiddenEntries().size()!=1 || model.entries().size()!=3)
                    throw new AssertionError("Manual removal or rescan");
                try {
                    if (!new WorldIO(mc).model.lanes.get("L1").hidden(0)) throw new AssertionError("Lost override");
                } catch (java.io.IOException e) { throw new AssertionError(e); }
            });
            test.takeScreenshot("hidden");
            test.runOnClient(mc->{
                var panel=(Panel)mc.gui.screen();
                press(panel,"恢复");
                press(panel,"返回物品");
                if (!mod.model().hiddenEntries().isEmpty() || !mod.model().entries().getFirst().id().equals("L1/0"))
                    throw new AssertionError("Restore original index");
            });
            test.runOnClient(mc->{
                var base=p.east(7).south(6);
                var lane=new Lane(false,3,new Line(WorldIO.point(base),WorldIO.point(base.north(6))));
                mod.model().lanes.put("L3",lane);
                mod.world.scan(lane,true);
                mod.page=1;
                mc.gui.setScreen(new Panel(mod));
            });
            test.takeScreenshot("coral");
            test.runOnClient(mc->{
                var seats=p.east(3).south(8);
                Lane row=new Lane(false,4,new Line(WorldIO.point(seats),WorldIO.point(seats.north(15))));
                mod.model().lanes.put("L4",row);
                mod.world.scan(row,true);
                mod.page=2;
                mc.gui.setScreen(new Panel(mod));
            });
            test.takeScreenshot("cushions");
            test.runOnClient(mc->{mod.tab=2;mod.limit=64;mod.part=1;mc.gui.setScreen(new Panel(mod));});
            test.takeScreenshot("boxes");
            test.runOnClient(mc->{mod.tab=3;mc.gui.setScreen(new Panel(mod));});
            test.takeScreenshot("settings");
            test.runOnClient(mc->{mod.tab=4;mc.gui.setScreen(new Panel(mod));});
            test.takeScreenshot("bindings");
            test.runOnClient(mc->{mod.tab=5;mc.gui.setScreen(new Panel(mod));});
            test.takeScreenshot("direction");
            test.runOnClient(mc->press((Panel)mc.gui.screen(),"对调左右通道"));
            test.takeScreenshot("swap");
            test.runOnClient(mc->{
                var panel=(Panel)mc.gui.screen();
                var model=mod.model();
                var lane=model.lanes.get("L1");
                var boxes=java.util.Map.copyOf(model.boxes);
                press(panel,"取消");
                if (model.lanes.get("L1")!=lane) throw new AssertionError("Cancelled swap");
                mod.autoFill=true;
                press(panel,"对调左右通道");
                press(panel,"确认切边");
                if (model.lanes.get("R1")!=lane || !lane.right || !model.boxes.equals(boxes) || mod.autoFill)
                    throw new AssertionError("Lane swap");
                try {
                    var saved=new WorldIO(mc).model;
                    if (!saved.lanes.get("R1").line.equals(lane.line) || !saved.lanes.get("R1").right ||
                            !saved.boxes.equals(boxes)) throw new AssertionError("Saved lane swap");
                } catch (java.io.IOException ex) { throw new AssertionError(ex); }
                press(panel,"对调左右通道");
                press(panel,"确认切边");
                press(panel,"对调左右箱位");
                press(panel,"确认切边");
                if (model.lanes.get("L1")!=lane || model.boxes.keySet().stream().anyMatch(k->k.startsWith("左")))
                    throw new AssertionError("Box swap");
                press(panel,"改绑");
                press(panel,"撤销");
                if (!model.boxes.equals(boxes)) throw new AssertionError("Undo swap");
                var addr=new Address(Kind.LANE,1,64,1);
                panel.children().stream().filter(net.minecraft.client.gui.components.Button.class::isInstance)
                        .map(net.minecraft.client.gui.components.Button.class::cast)
                        .filter(b->b.getMessage().getString().equals("§b1")).skip(1).findFirst().orElseThrow().onPress(null);
                press(panel,"所选切边");
                press(panel,"确认切边");
                if (!boxes.get(addr.key(false)).equals(model.boxes.get(addr.key(true))) || model.boxes.containsKey(addr.key(false)))
                    throw new AssertionError("Partial swap");
                press(panel,"撤销");
                if (!model.boxes.equals(boxes)) throw new AssertionError("Undo partial swap");
            });
            test.runOnClient(mc->{mod.tab=6;mod.limit=16;mc.gui.setScreen(new Panel(mod));});
            test.takeScreenshot("threshold");
            test.runOnClient(mc->{mod.tab=2;mod.limit=64;var panel=new Panel(mod);panel.parts=true;mc.gui.setScreen(panel);});
            test.takeScreenshot("parts");
            test.runOnClient(mc->{
                mc.gui.setScreen(null);
                mod.begin(mod.model().entries().getFirst());
                mod.auto=true;
            });
            test.getInput().lookAt(p);
            test.waitTicks(4);
            test.takeScreenshot("targets");
            open(test,splitChest);
            test.runOnClient(mc->{
                if (mod.deposit.finished || mod.deposit.confirm.active || mod.deposit.withdraw.active ||
                        mod.mask(mod.active)!=0 || mod.deposit.existing()!=0)
                    throw new AssertionError("Unchecked pair mutated");
            });
            test.takeScreenshot("checkB");
            close(test);
            test.runOnClient(mc->{
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(p),Direction.WEST,p,false));
            });
            test.waitFor(mc->mod.deposit!=null && mod.deposit.finished);
            test.takeScreenshot("deposit");
            test.runOnClient(mc->{
                if (!mod.deposit.withdraw.active) throw new AssertionError(mod.message);
                mod.deposit.withdraw.onPress(null);
            });
            test.waitTicks(15);
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var chest=(Container)server.overworld().getBlockEntity(p);
                if (chest.getItem(0).getItem()!=Items.STONE || chest.getItem(0).getCount()!=3 ||
                        chest.getItem(25).getCount()!=62 || !chest.getItem(26).isEmpty())
                    throw new AssertionError("Wrong server counts "+chest.getItem(0)+" "+chest.getItem(25)+" "+chest.getItem(26));
            });
            test.runOnClient(mc->mc.player.closeContainer());
            test.waitTicks(3);
            test.runOnClient(mc->{
                mod.auto=false;
                BlockPos at=p.west(3);
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(at),Direction.EAST,at,false));
            });
            test.waitFor(mc->mod.deposit!=null && mod.deposit.canConfirm);
            test.takeScreenshot("double");
            test.runOnClient(mc->{
                if (mod.deposit.size!=54) throw new AssertionError("Not 54 slots");
                mod.deposit.withdraw.onPress(null);
                mod.deposit.confirm.onPress(null);
            });
            test.waitFor(mc->mod.deposit!=null && mod.deposit.finished);
            test.waitTicks(3);
            test.runOnClient(mc->mc.player.closeContainer());
            test.waitTicks(3);
            test.runOnClient(mc->{
                mod.auto=true;
                BlockPos at=p.north(2);
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(at),Direction.WEST,at,false));
            });
            test.waitFor(mc->mod.active==null);
            test.runOnClient(mc->{
                if (mod.mask(mod.model().entries().getFirst())!=7) throw new AssertionError(mod.message);
                mc.player.closeContainer();
            });
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                var a=(Container)level.getBlockEntity(p.west(4));
                var b=(Container)level.getBlockEntity(p.west(3));
                var c=(Container)level.getBlockEntity(p.north(2));
                if (a.getItem(26).getCount()!=52 || a.getItem(0).getCount()+b.getItem(0).getCount()!=3 ||
                        c.getItem(0).getCount()!=3) throw new AssertionError("Wrong double/third box totals");
            });
            test.runOnClient(mc->{
                Lane frames=mod.model().lanes.get("R1");
                for (Sample sample:frames.raw)
                    if (sample.limit()!=16 || mod.world.stack(sample).getItem()!=Items.ENDER_PEARL)
                        throw new AssertionError("Frame missing "+sample);
                Box box=mod.world.chest(WorldIO.point(p.west(4)));
                if (box.slots()!=54 || !box.equals(mod.world.chest(WorldIO.point(p.west(3)))))
                    throw new AssertionError("Double chest "+box);
            });
            test.waitTicks(4);
            test.runOnClient(mc->{
                var first=mod.model().entries().getFirst();
                var late=new Entry(new Lane(false,1,new Line(new Point(0,0,0),new Point(99,0,0))),50,first.sample());
                mod.model().boxes.put(late.key(Kind.GROUP),mod.model().boxes.remove(first.key(Kind.GROUP)));
                mod.begin(late);
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(p),Direction.WEST,p,false));
            });
            test.waitForScreen(net.minecraft.client.gui.screens.inventory.ContainerScreen.class);
            test.waitTicks(6);
            test.runOnClient(mc->{
                if (mod.deposit==null || mod.deposit.finished || mod.mask(mod.active)!=0) throw new AssertionError("Skipped checking B");
                mc.player.closeContainer();
            });
            test.waitTicks(3);
            test.runOnClient(mc->{
                var at=splitChest.east();
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(at),Direction.NORTH,at,false));
            });
            test.waitFor(mc->mod.deposit!=null && mod.deposit.finished);
            test.runOnClient(mc->{
                if (mod.mask(mod.active)!=1 || mod.deposit.size!=54) throw new AssertionError("Wrong split progress");
                mc.player.closeContainer();
            });
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                var old=(Container)level.getBlockEntity(p);
                var a=(Container)level.getBlockEntity(splitChest);
                var b=(Container)level.getBlockEntity(splitChest.east());
                if (old.getItem(0).getCount()!=3 || a.getItem(0).getCount()+b.getItem(0).getCount()!=0)
                    throw new AssertionError("Duplicated existing stack on item 51");
                for (int i=0;i<old.getContainerSize();i++) old.setItem(i,new ItemStack(Items.DIRT));
            });
            test.waitTicks(3);
            test.runOnClient(mc->mod.begin(mod.active));
            open(test,p);
            close(test);
            open(test,splitChest.east());
            test.waitFor(mc->mod.deposit!=null && mod.deposit.finished);
            test.runOnClient(mc->{
                if (mod.deposit.existing()!=3 || mod.mask(mod.active)!=1) throw new AssertionError("Did not overflow to B");
            });
            close(test);
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                var a=(Container)level.getBlockEntity(p);
                var b=(Container)level.getBlockEntity(splitChest);
                var c=(Container)level.getBlockEntity(splitChest.east());
                if (a.getItem(0).getItem()!=Items.DIRT || b.getItem(0).getCount()+c.getItem(0).getCount()!=3)
                    throw new AssertionError("Overflow incorrect on server");
                a.setItem(0,ItemStack.EMPTY);
            });
            test.runOnClient(mc->mod.begin(mod.active));
            open(test,splitChest);
            close(test);
            open(test,p);
            test.runOnClient(mc->{
                if (mod.deposit.existing()!=0 || mod.mask(mod.active)!=1 || !mod.deposit.finished ||
                        mod.deposit.withdraw.active) throw new AssertionError("Duplicated B into A or enabled wrong counter");
            });
            close(test);
            game.getServer().runOnServer(server->((Container)server.overworld().getBlockEntity(p)).setItem(0,new ItemStack(Items.STONE,3)));
            test.runOnClient(mc->mod.begin(mod.active));
            open(test,p);
            close(test);
            test.runOnClient(mc->mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(splitChest),Direction.NORTH,splitChest,false)));
            test.waitFor(mc->mod.active==null);
            test.runOnClient(mc->{if (!mod.message.contains("A 箱 3 个，B 箱 3 个")) throw new AssertionError(mod.message);});
            close(test);
            test.runOnClient(mc->{
                mod.model().lanes.keySet().removeIf(k->!k.equals("L1") && !k.equals("R1"));
                mod.autoFill=true;
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(p),Direction.NORTH,p,false));
            });
            test.waitFor(mc->mod.bulk!=null && mod.bulk.issues()>0);
            close(test);
            test.runOnClient(mc->mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(splitChest),Direction.NORTH,splitChest,false)));
            test.waitFor(mc->mod.bulk!=null && mod.bulk.issues()>0);
            test.takeScreenshot("mismatch");
            test.runOnClient(mc->{
                if (mod.bulk.fill.active || mod.bulk.running) throw new AssertionError("Duplicate accepted");
                if (!mod.bulk.inspectOnly() || mod.bulk.previewSize()!=1 ||
                        mod.bulk.plan.products.getFirst().stack().getItem()!=Items.STONE)
                    throw new AssertionError("Duplicate hid the recognized stone");
                var tip=mod.bulk.productTooltip(0);
                if (!tip.get(1).getString().contains("左 1 道") || !tip.get(2).getString().contains("本箱 3 个"))
                    throw new AssertionError("Wrong source or count "+tip);
            });
            close(test);
            test.runOnClient(mc->{
                mod.cancel();
                mod.model().boxes.clear();
                var addr=new Address(Kind.GROUP,1,16,false);
                mod.model().bind(java.util.Map.of(addr.key(true),mod.world.chest(WorldIO.point(p.west(3)))));
                mod.autoFill=true;
            });
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                ((Container)level.getBlockEntity(p.west(3))).clearContent();
                var c=(Container)level.getBlockEntity(p.west(4));
                c.clearContent();
                c.setItem(2,new ItemStack(Items.BARRIER,55));
            });
            test.waitTicks(5);
            test.runOnClient(mc->mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(p.west(3)),Direction.NORTH,p.west(3),false)));
            test.waitTicks(55);
            test.runOnClient(mc->{if (mod.bulk==null || !mod.bulk.finished || mod.bulk.halted)
                throw new AssertionError(mod.bulk==null?"No bulk":mod.bulk.status+" issues "+mod.bulk.plan);});
            test.takeScreenshot("filled");
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                int total=0,pearls=0,tools=0,barriers=0;
                for (int z=3;z<=4;z++) {
                    var c=(Container)server.overworld().getBlockEntity(p.west(z));
                    for (int i=0;i<27;i++) {
                        var s=c.getItem(i);
                        total+=Slots.value(s);
                        if (s.getItem()==Items.ENDER_PEARL) pearls+=s.getCount();
                        if (s.getItem()==Items.SHEARS) tools+=s.getCount();
                        if (s.getItem()==Items.BARRIER) barriers+=s.getCount();
                    }
                }
                if (total!=247 || pearls!=3 || tools!=3 || barriers!=43) throw new AssertionError("Wrong fill "+total);
            });
            close(test);
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                for (BlockPos at:java.util.List.of(p.west(3),p.west(4),splitChest,splitChest.east()))
                    ((Container)level.getBlockEntity(at)).clearContent();
            });
            test.runOnClient(mc->{
                mod.cancel();
                var start=new Point(100,1,1);
                var lane=new Lane(false,1,new Line(start,new Point(159,1,1)));
                var ops=mc.level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
                int i=0;
                for (Item type:net.minecraft.core.registries.BuiltInRegistries.ITEM) {
                    var stack=new ItemStack(type);
                    if (stack.isEmpty() || stack.getMaxStackSize()!=64 || type==Items.BARRIER
                            || !(type instanceof BlockItem)) continue;
                    var encoded=ItemStack.CODEC.encodeStart(ops,stack).getOrThrow();
                    lane.raw.set(i++,new Sample(null,encoded,64,null));
                    if (i==60) break;
                }
                mod.model().lanes.put("L1",lane);
                mod.model().boxes.clear();
                mod.model().bind(java.util.Map.of(new Address(Kind.LANE,1,64,false).key(false),mod.world.chest(WorldIO.point(p.west(3))),
                        new Address(Kind.LANE,1,64,true).key(false),mod.world.chest(WorldIO.point(splitChest))));
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(splitChest),Direction.NORTH,splitChest,false));
            });
            test.waitFor(mc->mod.bulk!=null && mod.bulk.issues()>0);
            test.runOnClient(mc->{
                var session=mod.bulk;
                if (!session.inspectOnly() || session.previewSize()!=60 || session.previewPages(48)!=2 ||
                        session.fill.active || session.running) throw new AssertionError("Missing cross-chest preview");
                if (!session.productTooltip(59).get(2).getString().contains("本箱 0 个"))
                    throw new AssertionError("Catalog index treated as physical slot");
                session.preview=1;
            });
            test.takeScreenshot("catalog-page-2");
            close(test);
            test.runOnClient(mc->mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(p.west(3)),Direction.NORTH,p.west(3),false)));
            test.waitFor(mc->mod.bulk!=null && mod.bulk.fill.active);
            test.takeScreenshot("plan");
            test.runOnClient(mc->{
                if (mod.bulk.inspectOnly() || mod.bulk.previewSize()!=54) throw new AssertionError("Lost target layout");
            });
            test.runOnClient(mc->mod.bulk.fill.onPress(null));
            test.waitTicks(140);
            test.runOnClient(mc->{if (!mod.bulk.finished || mod.bulk.halted) throw new AssertionError(mod.bulk.status);});
            test.takeScreenshot("fullA");
            close(test);
            test.runOnClient(mc->{
                mod.autoFill=true;
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(splitChest),Direction.NORTH,splitChest,false));
            });
            test.waitTicks(52);
            test.runOnClient(mc->{if (!mod.bulk.finished || mod.bulk.halted) throw new AssertionError(mod.bulk.status);});
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var seen=new java.util.HashSet<Item>();
                for (BlockPos at:java.util.List.of(p.west(4),splitChest)) {
                    int total=0;
                    for (BlockPos half:java.util.List.of(at,at.east())) {
                        var c=(Container)server.overworld().getBlockEntity(half);
                        for (int i=0;i<27;i++) {
                            ItemStack stack=c.getItem(i);
                            total+=Slots.value(stack);
                            if (!stack.isEmpty() && stack.getItem()!=Items.SHEARS && stack.getItem()!=Items.BARRIER
                                    && (stack.getCount()!=3 || !seen.add(stack.getItem()))) throw new AssertionError("Duplicate "+stack);
                        }
                    }
                    if (total!=247 || seen.size()!=(at.equals(splitChest)?60:52)) throw new AssertionError("Pair "+total+" "+seen.size());
                }
            });
            close(test);
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                for (BlockPos at:java.util.List.of(p.west(3),p.west(4)))
                    ((Container)level.getBlockEntity(at)).clearContent();
            });
            test.runOnClient(mc->{
                mod.cancel();
                var data=mod.model();
                data.boxes.clear();
                data.lanes.clear();
                data.reverseNumbers=true;
                data.reverseOrder.add(Kind.LANE);
                data.raise16=true;
                data.expected16=247;
                data.bind(java.util.Map.of(new Address(Kind.GROUP,1,16,false).key(false),mod.world.chest(WorldIO.point(p.west(3)))));
                var ops=mc.level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
                var types=net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
                        .filter(t->new ItemStack(t).getMaxStackSize()==16).limit(26).toList();
                for (int i=0;i<3;i++) {
                    var lane=new Lane(false,i+1,new Line(new Point(1,1,i),new Point(100,1,i)));
                    var gap=new Sample("same",null,64,null);
                    java.util.Collections.fill(lane.raw,gap);
                    for (int j=0;j<10 && i*10+j<26;j++) {
                        var stack=new ItemStack(types.get(i*10+j));
                        lane.raw.set(99-j,new Sample(null,ItemStack.CODEC.encodeStart(ops,stack).getOrThrow(),16,null));
                    }
                    data.lanes.put("L"+(i+1),lane);
                }
                mod.autoFill=true;
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(p.west(3)),Direction.NORTH,p.west(3),false));
            });
            test.waitTicks(92);
            test.runOnClient(mc->{if (mod.bulk==null || !mod.bulk.finished || mod.bulk.halted || mod.bulk.plan.goal!=494)
                throw new AssertionError("16 group did not fill");});
            test.takeScreenshot("level3");
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                var chest=new CompoundContainer((Container)level.getBlockEntity(p.west(3)),(Container)level.getBlockEntity(p.west(4)));
                int total=0,n=0,loose=-1;
                for (int i=0;i<54;i++) {
                    var stack=chest.getItem(i);
                    total+=Slots.value(stack);
                    if (stack.getMaxStackSize()==16 && stack.getCount()==3) n++;
                    if (stack.getItem()==Items.BARRIER && stack.getCount()==54) loose=i;
                }
                if (total!=494 || loose<0 || n!=26 || net.minecraft.world.inventory.AbstractContainerMenu.getRedstoneSignalFromContainer(chest)!=3)
                    throw new AssertionError("Wrong level 3 "+total+" "+n+" "+loose);
                chest.removeItem(loose,1);
                if (net.minecraft.world.inventory.AbstractContainerMenu.getRedstoneSignalFromContainer(chest)!=2)
                    throw new AssertionError("Signal did not drop");
            });
            close(test);
            game.getServer().runOnServer(server->{
                for (BlockPos half:java.util.List.of(p.west(3),p.west(4)))
                    ((Container)server.overworld().getBlockEntity(half)).clearContent();
            });
            test.runOnClient(mc->{
                mod.tab=7;
                var panel=new Panel(mod);
                mc.gui.setScreen(panel);
                var fields=panel.children().stream().filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                        .map(net.minecraft.client.gui.components.EditBox.class::cast).toList();
                var buttons=panel.children().stream().filter(net.minecraft.client.gui.components.Button.class::isInstance)
                        .map(net.minecraft.client.gui.components.Button.class::cast).toList();
                fields.getFirst().setValue("minecraft:ender_pearl");
                var original=mc.player.getMainHandItem();
                var paper=new ItemStack(Items.PAPER);
                paper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Encoder Unit"));
                mc.player.setItemInHand(InteractionHand.MAIN_HAND,paper);
                buttons.stream().filter(b->b.getMessage().getString().equals("读取主手")).toList().getLast().onPress(null);
                mc.player.setItemInHand(InteractionHand.MAIN_HAND,original);
                buttons.stream().filter(b->b.getMessage().getString().equals("保存填充物")).findFirst().orElseThrow().onPress(null);
                try {
                    var reload=new WorldIO(mc);
                    var saved=Fillers.load(reload.model,reload::stack);
                    if (saved.bulk().getItem()!=Items.ENDER_PEARL || !Slots.matches(saved.unit(),paper))
                        throw new AssertionError("Filler template not saved");
                } catch (java.io.IOException e) { throw new AssertionError(e); }
            });
            test.takeScreenshot("fillers");
            test.runOnClient(mc->{
                mc.gui.setScreen(null);
                mod.autoFill=true;
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(p.west(3)),Direction.NORTH,p.west(3),false));
            });
            test.waitTicks(95);
            test.runOnClient(mc->{
                if (mod.bulk==null || !mod.bulk.finished || mod.bulk.halted || mod.bulk.plan.goal!=494)
                    throw new AssertionError("Custom fill failed "+mod.message);
            });
            test.takeScreenshot("custom");
            game.getConnection().waitForServerboundPackets();
            game.getServer().runOnServer(server->{
                var level=server.overworld();
                var chest=new CompoundContainer((Container)level.getBlockEntity(p.west(3)),(Container)level.getBlockEntity(p.west(4)));
                int full=0,units=0,total=0;
                for (int i=0;i<54;i++) {
                    var stack=chest.getItem(i);
                    if (stack.getItem()==Items.ENDER_PEARL && stack.getCount()==16) full++;
                    if (stack.getItem()==Items.PAPER && stack.getHoverName().getString().equals("Encoder Unit")) units+=stack.getCount();
                    total+=Slots.value(stack);
                }
                if (total!=494 || full!=2 || units!=54) throw new AssertionError("Server custom filler mismatch "+total+" "+full+" "+units);
            });
            close(test);
            // Simulate a fully cached world from before dead coral was recognized.
            var nearby=new Lane(false,1,new Line(WorldIO.point(dry),WorldIO.point(dry.north(dead.size()-1))));
            var distant=new Lane(true,1,new Line(WorldIO.point(far),WorldIO.point(far)));
            var stale=new Sample(null,null,0,"old scan");
            test.runOnClient(mc->{
                mod.cancel();
                mod.tab=1;
                mod.model().lanes.clear();
                mod.model().reverseNumbers=false;
                mod.model().lanes.put("L1",nearby);
                mod.model().lanes.put("R1",distant);
                java.util.Collections.fill(nearby.raw,stale);
                nearby.raw.set(0,null);
                distant.raw.set(0,stale);
                mod.model().progress.put("R1/0",7);
                mc.gui.setScreen(new Panel(mod));
            });
            test.takeScreenshot("walk");
            test.runOnClient(mc->{
                press((Panel)mc.gui.screen(),"走动补扫");
                if (mod.mode!=StorageEncoder.Mode.NONE || !nearby.ready() || nearby.raw.get(1)!=stale)
                    throw new AssertionError("Gap scan overwrote an old reading");
                mc.gui.setScreen(new Panel(mod));
                press((Panel)mc.gui.screen(),"走动重扫");
            });
            test.waitTicks(23);
            test.runOnClient(mc->{
                if (mod.mode!=StorageEncoder.Mode.RESCAN || !mod.coverage().contains("11 / 12")
                        || distant.raw.getFirst()!=stale || !mod.model().progress.containsKey("R1/0"))
                    throw new AssertionError("Wrong walking coverage "+mod.coverage());
                var entries=mod.model().entries();
                if (entries.size()!=12) throw new AssertionError("Collapsed dead coral "+entries);
                var hit=mc.hitResult;
                try {
                    for (int i=0;i<dead.size();i++) {
                        var e=entries.get(i);
                        if (e.index()!=i || e.sample().issue()!=null || mod.world.stack(e.sample()).getItem()!=dead.get(i).asItem())
                            throw new AssertionError("Dead coral "+i+" "+e);
                        var top=dry.north(i).above();
                        mc.hitResult=new BlockHitResult(Vec3.atCenterOf(top),Direction.UP,top,false);
                        if (!mod.world.aim().equals(nearby.line.at(i))) throw new AssertionError("Coral endpoint "+i);
                    }
                } finally { mc.hitResult=hit; }
            });
            test.getInput().pressKey(mod.stopKey);
            test.waitTicks(3);
            test.runOnClient(mc->{
                if (mod.mode!=StorageEncoder.Mode.NONE) throw new AssertionError("Walking rescan did not stop");
                nearby.raw.set(0,stale);
                mod.startWalk(true);
                if (nearby.raw.getFirst()==stale) throw new AssertionError("New pass reused visited cells");
            });
            game.getServer().runOnServer(server->game.getConnection().getServerPlayer()
                    .teleportTo(far.getX()-1.5,far.getY()+1,far.getZ()+0.5));
            test.waitTicks(45);
            test.runOnClient(mc->{
                if (mod.mode!=StorageEncoder.Mode.NONE || mod.model().progress.containsKey("R1/0")
                        || mod.world.stack(distant.raw.getFirst()).getItem()!=Items.DEAD_FIRE_CORAL_FAN)
                    throw new AssertionError("Moving into range failed "+mod.message+" "+distant.raw);
                try {
                    if (!new WorldIO(mc).model.lanes.get("R1").raw.equals(distant.raw))
                        throw new AssertionError("Rescan not persisted");
                } catch (java.io.IOException ex) { throw new AssertionError(ex); }
            });
        }
    }
}

