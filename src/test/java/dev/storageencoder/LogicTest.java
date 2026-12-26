package dev.storageencoder;

import java.util.*;
import com.google.gson.*;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.core.Direction;
import static dev.storageencoder.Model.*;

public final class LogicTest {
    static int checks;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("check "+checks);
        checks++;
    }
    static void reject(Runnable f) {
        try { f.run(); throw new AssertionError("expected rejection"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    static Sample block(String id,int limit) { return new Sample(id,new JsonPrimitive("item"),limit,null); }

    static void sideSwaps() {
        var m=new Model();
        var p=new Point(0,64,0);
        var left=new Lane(false,1,new Line(p,new Point(11,64,0)));
        var right=new Lane(true,1,new Line(p,p));
        var partial=new Lane(true,8,new Line(p,new Point(0,64,1)));
        for (int i=0;i<12;i++) left.raw.set(i,block("item"+i,64));
        left.raw.set(5,left.raw.get(4));
        right.raw.set(0,block("other",16));
        partial.raw.set(1,block("partial",16));
        m.lanes.putAll(Map.of("L1",left,"R1",right,"R8",partial));
        m.reverseNumbers=true;
        m.reverseOrder.add(Kind.GROUP);
        m.progress.put("L1/11",7);
        var original=new LinkedHashMap<String,Box>();
        int i=0;
        for (boolean side:List.of(false,true)) for (Address a:sequence(5,10,10)) {
            int x=3*i++;
            original.put(a.key(side),new Box(new Point(x,7,0),new Point(x+1,7,0)));
        }
        var extra=new Address(Kind.GROUP,13,16,25);
        original.put(extra.key(true),new Box(p,null));
        m.boxes.putAll(original);
        m.swapLaneSides();
        check(m.lanes.get("R1")==left && left.right && m.lanes.get("L1")==right && !right.right);
        check(m.lanes.get("L8")==partial && !partial.right && !partial.ready() && partial.raw.get(0)==null);
        check(m.progress.isEmpty() && m.reverseNumbers && m.reverseOrder.equals(Set.of(Kind.GROUP)));
        check(m.entries().size()==11 && m.entries().get(1).id().equals("R1/11"));
        check(m.entries().get(1).group()==1 && m.entries().get(1).slot()==1);
        check(m.boxes.equals(original) && m.history.isEmpty());
        m.swapLaneSides();
        check(m.lanes.get("L1")==left && !left.right && m.lanes.get("R8")==partial && partial.right);
        m.progress.put("L1/11",7);
        m.swapBoxSides(m.boxes.keySet());
        check(m.boxes.size()==93 && m.history.size()==1 && m.progress.isEmpty());
        for (var e:original.entrySet())
            check(e.getValue().equals(m.boxes.get(Address.parse(e.getKey()).key(!e.getKey().startsWith("右")))));
        check(!left.right && m.lanes.get("L1")==left && m.reverseNumbers && m.reverseOrder.contains(Kind.GROUP));
        m.undo();
        check(m.boxes.equals(original));
        var part=new Address(Kind.LANE,1,64,1);
        m.swapBoxSides(List.of(part.key(true),part.key(false),extra.key(false)));
        check(m.boxes.get(part.key(false)).equals(original.get(part.key(true))));
        check(m.boxes.get(part.at(0).key(false)).equals(original.get(part.at(0).key(false))));
        check(m.boxes.containsKey(extra.key(false)) && !m.boxes.containsKey(extra.key(true)));
        m.undo();
        reject(()->m.swapBoxSides(List.of(part.at(25).key(false))));
        reject(()->m.swapBoxSides(List.of(part.key(true),"invalid")));
        check(m.history.isEmpty() && m.boxes.equals(original));
    }

    public static void main(String[] args) throws java.io.IOException {
        sideSwaps();
        MigrationTest.verify();
        var p=new Point(100,65,100);
        for (Point delta:List.of(new Point(1,0,0),new Point(-1,0,0),new Point(0,0,1),new Point(0,0,-1))) {
            Line l=new Line(p,p.add(delta,99));
            check(l.size()==100 && l.at(0).equals(p) && l.at(99).equals(l.end()) && l.at(10).equals(p.add(delta,10)));
        }
        reject(()->new Line(p,new Point(0,65,0)).size());
        reject(()->new Line(p,new Point(100,66,100)).size());
        var model=new Model();
        Lane lane=new Lane(false,2,new Line(p,new Point(100,65,87)));
        model.lanes.put("L2",lane);
        Sample a=block("a",64),b=block("b",64),gap=block("gap",64),frame=block(null,16);
        var display=new Sample(null,frame.item(),16,null,"gap");
        var gaps=new Model();
        var strip=new Lane(false,1,new Line(p,new Point(109,65,100)));
        gaps.lanes.put("L1",strip);
        strip.raw=new ArrayList<>(List.of(gap,display,gap,display,a,gap,b,a,display,gap));
        check(gaps.hiddenEntries().stream().map(Entry::index).toList().equals(List.of(0,2,9)));
        check(gaps.entries().stream().map(Entry::index).toList().equals(List.of(1,3,4,5,6,7,8)));
        gaps.setVisible(gaps.hiddenEntries().get(1),true);
        gaps.setVisible(gaps.entries().getFirst(),false);
        gaps.reverseNumbers=true;
        gaps.swapLaneSides();
        check(gaps.hiddenEntries().stream().map(Entry::id).toList().equals(List.of("R1/9","R1/1","R1/0")));
        check(gaps.entries().getLast().slot()==8);
        check(!strip.replace(1,display) && strip.hidden(1));
        check(strip.replace(1,a) && !strip.hidden(1) && !strip.hidden(0));
        check(!strip.replace(3,frame) && !strip.hidden(2));
        check(strip.replace(8,frame) && !strip.hidden(9));
        check(strip.replace(8,display) && strip.hidden(9));
        check(strip.replace(2,b) && strip.visibility.get(2)==null);
        check(model.entries().isEmpty());
        lane.raw=new ArrayList<>(List.of(gap,gap,a,gap,b,frame,frame,a,gap,gap,gap,b,gap,gap));
        var items=model.entries();
        check(items.stream().map(Entry::index).toList().equals(List.of(2,3,4,5,6,7,11)));
        check(items.getLast().group()==2 && items.getLast().slot()==2);
        check(items.get(3).key(Kind.LANE).equals("左 16 · 通道 2"));
        check(items.get(3).key(Kind.GROUP).equals("左 16 · 组 1"));
        check(items.get(3).key(Kind.SLOT).equals("左 16 · 个 6"));
        var firstBox=new Address(Kind.LANE,1,64,false);
        var secondBox=new Address(Kind.LANE,1,64,true);
        check(firstBox.key(false).equals(boxKey(false,64,Kind.LANE,1)));
        check(!secondBox.key(false).equals(firstBox.key(false)));
        check(!secondBox.key(false).equals(secondBox.key(true)));
        reject(()->new Address(Kind.LANE,1,16,-1));
        reject(()->new Address(Kind.GROUP,1,64,26));
        Set<String> keys=new HashSet<>();
        Model bound=new Model();
        for (boolean side:List.of(false,true)) for (Address addr:sequence(5,10)) {
            int x=bound.boxes.size();
            bound.boxes.put(addr.key(side),new Box(new Point(x,1,1),null));
        }
        for (boolean side:List.of(false,true)) for (int n=1;n<=5;n++) {
            var row=new Lane(side,n,new Line(p,new Point(1,65,100)));
            for (int i=0;i<100;i++) for (int limit:new int[]{16,64}) {
                Entry e=new Entry(row,i,block("x",limit));
                for (Address target:bound.targets(e)) keys.add(target.key(side));
                check(bound.targets(e).size()==(limit==64?4:3));
                check(e.group()*10+e.slot()-10==i+1);
            }
        }
        check(keys.size()==110);
        var layout=sequence(5,10);
        check(layout.size()==46);
        check(layout.get(0).equals(firstBox) && layout.get(1).equals(secondBox));
        check(layout.get(2).equals(new Address(Kind.LANE,1,16,false)));
        check(layout.get(14).equals(new Address(Kind.LANE,5,16,false)));
        check(layout.get(15).equals(new Address(Kind.GROUP,1,64,false)));
        check(layout.get(16).equals(new Address(Kind.GROUP,1,16,false)));
        for (int i=2;i<=10;i++) check(layout.get(15+i).equals(new Address(Kind.GROUP,i,64,false)));
        check(layout.get(26).equals(new Address(Kind.SLOT,1,64,false)));
        check(layout.getLast().equals(new Address(Kind.SLOT,10,16,false)));
        check(new HashSet<>(layout).size()==46);
        for (boolean right:List.of(false,true)) {
            for (var address:sequence(5,10)) check(keys.remove(address.key(right)));
            for (int i=0;i<100;i++) {
                Lane single=new Lane(right,1,new Line(p,new Point(1,65,100)));
                Entry e=new Entry(single,i,block("x",64));
                check(bound.targets(e).containsAll(List.of(firstBox,secondBox)));
                check(new Entry(single,i,frame).key(Kind.LANE).equals(layout.get(2).key(right)));
            }
        }
        // 16-stack group 2..10 can be bound individually but are absent from this physical layout.
        for (boolean right:List.of(false,true)) for (int group=2;group<=10;group++)
            check(keys.remove(boxKey(right,16,Kind.GROUP,group)));
        check(keys.isEmpty());
        for (int aCount=0;aCount<=5;aCount++) for (int bCount=0;bCount<=5;bCount++)
            for (boolean spaceA:List.of(true,false)) for (boolean spaceB:List.of(true,false)) {
                var pair=new StockCheck();
                check(pair.decide(2,3,0).part()==1);
                pair.observe(1,bCount,spaceB,1);
                check(pair.decide(2,3,1).part()==0);
                pair.observe(0,aCount,spaceA,2);
                var result=pair.decide(2,3,2);
                if (aCount==3 && bCount==0) check(result.action()==StockCheck.Result.ALREADY && result.part()==0);
                else if (aCount==0 && bCount==3) check(result.action()==StockCheck.Result.ALREADY && result.part()==1);
                else if (aCount+bCount>0) check(result.action()==StockCheck.Result.INVALID);
                else check((spaceA||spaceB)?result.action()==StockCheck.Result.PUT && result.part()==(spaceA?0:1):result.action()==StockCheck.Result.FULL);
                check(pair.decide(2,3,StockCheck.MAX_AGE+2).action()==StockCheck.Result.CHECK);
            }
        Point q=new Point(101,65,100);
        model.bind(Map.of("A",new Box(p,q)));
        check(model.boxes.get("A").contains(q) && model.boxes.get("A").slots()==54);
        reject(()->model.bind(Map.of("B",new Box(q,null),"C",new Box(new Point(0,0,0),null))));
        check(model.boxes.size()==1);
        Gson gson=new Gson();
        Model copy=gson.fromJson(gson.toJson(model),Model.class);
        check(copy.entries().size()==7 && copy.boxes.get("A").equals(new Box(p,q)));
        check(copy.count16==3 && copy.count64==3);
        copy.rotate(List.of("A","B"));
        check(copy.boxes.get("B").contains(q) && !copy.boxes.containsKey("A"));
        copy.undo();
        copy.bind(Map.of("B",new Box(new Point(200,1,2),null)));
        copy.retarget("B",new Box(p,q));
        check(copy.boxes.get("B").contains(q) && !copy.boxes.get("A").contains(q));
        copy.clearBoxes(List.of("A","B"));
        check(copy.boxes.isEmpty());
        copy.undo();
        check(copy.boxes.size()==2);
        check(copy.expected(64)==247 && copy.expected(16)==247);
        reject(()->change(0,2,3,64));
        check(change(1,1,3,64).equals(new Change(1,1,62)));
        for (int i=0;i<100;i++) check(decide(i,3)==(i==0?Action.PUT:i==3?Action.CORRECT:Action.WARN));
        reject(()->plan(new int[]{1,1},3));
        check(plan(new int[]{0,1,64},3).equals(List.of(new Move(1,1,1),new Move(2,2,64))));
        Random random=new Random(123);
        for (int t=0;t<1000;t++) {
            int[] inv=random.ints(36,0,17).toArray();
            int goal=random.nextInt(1,17);
            var moves=plan(inv,goal);
            check(moves.stream().mapToInt(Move::take).sum()==goal);
            for (var move:moves) check(move.total()==inv[move.slot()] && move.take()<=move.total());
        }
        vanilla(args);
        System.out.println("Storage Encoder: "+checks+" checks passed");
    }
    static void vanilla(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup=net.minecraft.data.registries.VanillaRegistries.createWorldLookup();
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup).forEach(c->c.apply());
        check(new ItemStack(Items.ENDER_PEARL).getMaxStackSize()==16);
        check(new ItemStack(Items.STONE).getMaxStackSize()==64);
        for (DyeColor color:DyeColor.values()) check(WorldIO.backing(Blocks.CARPET.pick(color).defaultBlockState())==Direction.DOWN);
        for (Block display:List.of(Blocks.MOSS_CARPET,Blocks.PALE_MOSS_CARPET,Blocks.SNOW,Blocks.PINK_PETALS,
                Blocks.WILDFLOWERS,Blocks.LEAF_LITTER,Blocks.CHORUS_FLOWER,Blocks.FIREFLY_BUSH,Blocks.SMALL_DRIPLEAF,
                Blocks.BIG_DRIPLEAF,Blocks.BIG_DRIPLEAF_STEM)) {
            for (var state:display.getStateDefinition().getPossibleStates()) check(WorldIO.backing(state)==Direction.DOWN);
        }
        for (Block ordinary:List.of(Blocks.SNOW_BLOCK,Blocks.POWDER_SNOW,Blocks.MOSS_BLOCK,Blocks.END_STONE,Blocks.CHORUS_PLANT))
            check(WorldIO.backing(ordinary.defaultBlockState())==null);
        for (Block layer:List.of(Blocks.GLOW_LICHEN,Blocks.SCULK_VEIN)) {
            Direction[] dirs=Direction.values();
            for (int mask=1;mask<(1<<dirs.length);mask++) {
                var state=layer.defaultBlockState();
                var active=EnumSet.noneOf(Direction.class);
                for (Direction dir:dirs) {
                    boolean set=(mask & (1<<dir.ordinal()))!=0;
                    if (set) active.add(dir);
                    state=state.setValue(MultifaceBlock.getFaceProperty(dir),set);
                }
                var sample=state;
                for (Direction dir:dirs) {
                    check(WorldIO.attachedTo(sample,dir)==active.contains(dir));
                    if (active.contains(dir)) check(WorldIO.backingForHit(sample,dir.getOpposite())==dir);
                    else if (active.size()==1) check(WorldIO.backingForHit(sample,dir.getOpposite())==active.iterator().next());
                    else reject(()->WorldIO.backingForHit(sample,dir.getOpposite()));
                }
            }
        }
        for (Block block:net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            var state=block.defaultBlockState();
            var support=WorldIO.backing(state);
            if (block instanceof BaseCoralPlantTypeBlock) {
                for (var variant:block.getStateDefinition().getPossibleStates()) {
                    Direction expected=block instanceof BaseCoralWallFanBlock
                            ? variant.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite() : Direction.DOWN;
                    check(WorldIO.backing(variant)==expected);
                }
            }
            if (block instanceof FlowerPotBlock || block instanceof BasePressurePlateBlock) check(support==Direction.DOWN);
            if (block instanceof BasePressurePlateBlock || block instanceof ButtonBlock) {
                for (var variant:block.getStateDefinition().getPossibleStates()) {
                    Direction expected=block instanceof ButtonBlock ? switch (variant.getValue(ButtonBlock.FACE)) {
                        case FLOOR -> Direction.DOWN;
                        case CEILING -> Direction.UP;
                        case WALL -> variant.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
                    } : Direction.DOWN;
                    check(WorldIO.backing(variant)==expected);
                }
            }
            if (block instanceof ChainBlock) {
                for (var variant:block.getStateDefinition().getPossibleStates())
                    check(WorldIO.backing(variant)==(variant.getValue(BlockStateProperties.AXIS)==Direction.Axis.Y?null:Direction.DOWN));
            }
            if (block instanceof TrapDoorBlock || block instanceof HangingSignBlock) check(support==Direction.UP);
            if (block instanceof ShelfBlock || block instanceof WallTorchBlock)
                check(support==state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
        }
        for (Direction face:Direction.Plane.HORIZONTAL) {
            for (Block display:List.of(Blocks.OAK_SHELF,Blocks.SHELF_MUSHROOM,Blocks.WALL_TORCH,
                    Blocks.SOUL_WALL_TORCH,Blocks.COPPER_WALL_TORCH,Blocks.REDSTONE_WALL_TORCH,Blocks.LADDER,
                    Blocks.OAK_WALL_SIGN,Blocks.WALL_BANNER.pick(DyeColor.BLACK),Blocks.SKELETON_WALL_SKULL,Blocks.TRIPWIRE_HOOK,
                    Blocks.DEAD_FIRE_CORAL_WALL_FAN))
                check(WorldIO.backing(display.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,face))==face.getOpposite());
            for (Block display:List.of(Blocks.END_ROD,Blocks.AMETHYST_CLUSTER))
                check(WorldIO.backing(display.defaultBlockState().setValue(BlockStateProperties.FACING,face))==face.getOpposite());
            for (Block display:List.of(Blocks.STONE_BUTTON,Blocks.LEVER,Blocks.GRINDSTONE)) {
                var mounted=display.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,face);
                check(WorldIO.backing(mounted.setValue(FaceAttachedHorizontalDirectionalBlock.FACE,AttachFace.WALL))==face.getOpposite());
                check(WorldIO.backing(mounted.setValue(FaceAttachedHorizontalDirectionalBlock.FACE,AttachFace.FLOOR))
                        ==(display instanceof ButtonBlock?Direction.DOWN:null));
                check(WorldIO.backing(mounted.setValue(FaceAttachedHorizontalDirectionalBlock.FACE,AttachFace.CEILING))==Direction.UP);
            }
            check(WorldIO.backing(Blocks.COCOA.defaultBlockState().setValue(CocoaBlock.FACING,face))==face);
            check(WorldIO.backing(Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING,face))==null);
            var state=Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,face);
            check(WorldIO.backing(state)==null);
            Direction left=ChestBlock.getConnectedDirection(state.setValue(ChestBlock.TYPE,ChestType.LEFT));
            Direction right=ChestBlock.getConnectedDirection(state.setValue(ChestBlock.TYPE,ChestType.RIGHT));
            check(left.getOpposite()==right);
        }
        Inventory bag=new Inventory(null,new EntityEquipment());
        FillTest.verify(bag);
        FillerTest.verify(bag);
        if (args.length>0) FillTest.profile(args[0],bag,lookup.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE));
        for (ChestMenu m:List.of(ChestMenu.threeRows(1,bag),ChestMenu.sixRows(2,bag))) {
            int n=m.getRowCount()*9;
            check(m.slots.size()==n+36);
            for (int i=0;i<m.slots.size();i++) check(m.getSlot(i).container==(i<n?m.getContainer():bag));
            for (int amount=1;amount<=64;amount++) for (int loose=0;loose<=64;loose++) {
                m.getContainer().setItem(n-1,new ItemStack(Items.SHEARS));
                m.getContainer().setItem(n-2,new ItemStack(Items.BARRIER,loose));
                m.getContainer().setItem(0,new ItemStack(Items.STONE,3));
                Slots test=new Slots(m);
                check(test.total()==64+loose+3);
                Change c=test.withdraw(amount,true);
                check(test.balance()==64+loose-amount && test.total()==67+loose-amount);
                check(c.bulkOut()==(loose>=amount?0:1));
                check(test.contents[0].getCount()==3 && test.count(test.fillers.bulk(),false)==c.bulkOut());
                check(test.staged<0 || test.contents[test.staged].isEmpty());
            }
            m.getContainer().setItem(n-2,ItemStack.EMPTY);
            reject(()->new Slots(m).withdraw(3,false));
            bag.setItem(1,new ItemStack(Items.BARRIER,64));
            Slots normal=new Slots(m);
            normal.withdraw(3,false);
            check(normal.balance()==61 && normal.count(normal.fillers.unit(),false)==3);
            bag.setItem(1,ItemStack.EMPTY);
            Slots transfer=new Slots(m);
            transfer.move(transfer.stage(new ItemStack(Items.ENDER_PEARL,3)),1,3);
            check(transfer.contents[1].getCount()==3 && transfer.contents[transfer.staged].isEmpty());
            for (int i=0;i<36;i++) bag.setItem(i,new ItemStack(Items.DIRT));
            reject(()->new Slots(m).withdraw(3,true));
            for (int i=0;i<36;i++) bag.setItem(i,ItemStack.EMPTY);
        }
    }
}
