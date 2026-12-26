package dev.storageencoder;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.*;
import static dev.storageencoder.Model.*;

final class WorldIO {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    final Minecraft mc;
    final ClientLevel level;
    final Path file;
    final Model model;
    final Map<Sample,ItemStack> decoded = new IdentityHashMap<>();

    WorldIO(Minecraft mc) throws IOException {
        this.mc=mc;
        level=mc.level;
        String world;
        if (mc.getSingleplayerServer()!=null)
            world="save/"+mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        else if (mc.getCurrentServer()!=null) world="server/"+mc.getCurrentServer().ip;
        else world="connection/"+mc.getConnection().getConnection().getRemoteAddress();
        String key=world+"/"+level.dimension().identifier();
        file=FabricLoader.getInstance().getConfigDir().resolve(StorageEncoder.ID)
                .resolve(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8))+".json");
        model=loadProfile(file);
    }

    static Model loadProfile(Path file) throws IOException {
        Path source=LegacySettings.source(file);
        Model model=Files.exists(source) ? GSON.fromJson(Files.readString(source),Model.class) : new Model();
        if (model==null || model.count16<1 || model.count16>16 || model.count64<1 || model.count64>64)
            throw new IOException("分箱数量无效");
        for (Lane l:model.lanes.values()) {
            if (l.raw.size()!=l.line.size() || l.number<1) throw new IOException("通道配置无效");
        }
        LegacySettings.renameLanes(model);
        model.bindCheck();
        if (!source.equals(file) && Files.notExists(file)) saveProfile(file,model);
        return model;
    }

    void save() throws IOException {
        saveProfile(file,model);
    }

    private static void saveProfile(Path file,Model model) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp=file.resolveSibling(file.getFileName()+".tmp");
        Files.writeString(tmp,GSON.toJson(model));
        try {
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static BlockPos pos(Point p) { return new BlockPos(p.x(),p.y(),p.z()); }
    static Point point(BlockPos p) { return new Point(p.getX(),p.getY(),p.getZ()); }
    static BlockPos anchor(ItemFrame f) { return f.getPos().relative(f.getDirection().getOpposite()); }
    static BlockPos anchor(Cushion c) {
        // The entity is centred horizontally and its Y is the top face of the support.
        return BlockPos.containing(c.getX(),c.getY()-1.0e-5,c.getZ());
    }
    private static final Direction[] DISPLAY_FACES=Direction.values();
    // Horizontal chains in the display row rest on a support, regardless of X/Z alignment.
    private static boolean onTop(BlockState state) {
        Block block=state.getBlock();
        return block instanceof FlowerPotBlock || block instanceof BasePressurePlateBlock
                || block instanceof CarpetBlock || block instanceof MossyCarpetBlock
                || block instanceof SnowLayerBlock || block instanceof FlowerBedBlock || block instanceof LeafLitterBlock
                || block instanceof FireflyBushBlock || block instanceof ChorusFlowerBlock
                || block instanceof SmallDripleafBlock || block instanceof BigDripleafBlock || block instanceof BigDripleafStemBlock
                || block instanceof BaseCoralPlantTypeBlock && !(block instanceof BaseCoralWallFanBlock)
                || block instanceof ChainBlock && state.getValue(BlockStateProperties.AXIS).isHorizontal();
    }

    // Direction from the exhibit to its backing block. A facing property alone is not
    // enough: chests, observers and other machinery also have one.
    static Direction backing(BlockState state) {
        Block block=state.getBlock();
        if (onTop(state)) return Direction.DOWN;
        if (block instanceof HangingSignBlock || block instanceof TrapDoorBlock) return Direction.UP;
        if (block instanceof LanternBlock && state.getValue(LanternBlock.HANGING)) return Direction.UP;
        if (block instanceof FaceAttachedHorizontalDirectionalBlock)
            return switch (state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)) {
                case CEILING -> Direction.UP;
                case WALL -> state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
                case FLOOR -> block instanceof ButtonBlock ? Direction.DOWN : null;
            };
        if (block instanceof ShelfBlock || block instanceof ShelfMushroomBlock ||
                block instanceof WallTorchBlock || block instanceof RedstoneWallTorchBlock ||
                block instanceof LadderBlock || block instanceof WallSignBlock || block instanceof WallBannerBlock ||
                block instanceof WallSkullBlock || block instanceof TripWireHookBlock || block instanceof BaseCoralWallFanBlock)
            return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        if (block instanceof CocoaBlock) return state.getValue(CocoaBlock.FACING);
        if (block instanceof RodBlock || block instanceof AmethystClusterBlock) {
            Direction face=state.getValue(BlockStateProperties.FACING);
            return face==Direction.UP ? null : face.getOpposite();
        }
        return null;
    }
    // Lichen and sculk veins have an independent flag for each supporting face.
    static boolean attachedTo(BlockState state,Direction towardSupport) {
        return state.getBlock() instanceof MultifaceBlock
                ? MultifaceBlock.hasFace(state,towardSupport) : backing(state)==towardSupport;
    }
    static Direction backingForHit(BlockState state,Direction hitFace) {
        if (!(state.getBlock() instanceof MultifaceBlock)) return backing(state);
        Direction behind=hitFace.getOpposite();
        if (attachedTo(state,behind)) return behind;
        var faces=MultifaceBlock.availableFaces(state);
        if (faces.size()==1) return faces.iterator().next();
        throw new IllegalArgumentException("附着面不明确，请直接瞄准支撑方块");
    }
    Point aim() {
        if (mc.hitResult instanceof EntityHitResult e && e.getEntity() instanceof Cushion cushion)
            return point(anchor(cushion));
        if (mc.hitResult instanceof EntityHitResult e && e.getEntity() instanceof ItemFrame frame)
            return point(anchor(frame));
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK) {
            BlockPos at=hit.getBlockPos();
            var state=level.getBlockState(at);
            Direction face=backingForHit(state,hit.getDirection());
            // A tall plant has one lane position even when the crosshair hits its top.
            if (state.is(Blocks.SMALL_DRIPLEAF) && state.getValue(DoublePlantBlock.HALF)==DoubleBlockHalf.UPPER
                    && level.getBlockState(at.below()).is(Blocks.SMALL_DRIPLEAF)) at=at.below();
            if (state.is(Blocks.BIG_DRIPLEAF) || state.is(Blocks.BIG_DRIPLEAF_STEM)) {
                while (level.getBlockState(at.below()).is(Blocks.BIG_DRIPLEAF_STEM)) at=at.below();
            }
            if (state.getBlock() instanceof MossyCarpetBlock && !state.getValue(MossyCarpetBlock.BASE)
                    && level.getBlockState(at.below()).is(state.getBlock())) at=at.below();
            if (face!=null && !level.isEmptyBlock(at.relative(face))) at=at.relative(face);
            return point(at);
        }
        throw new IllegalArgumentException("请先用准星对准方块或展示框");
    }

    Box chest(Point p) {
        BlockPos at=pos(p);
        if (!level.isLoaded(at)) throw new IllegalArgumentException("箱子未加载 "+p);
        var state=level.getBlockState(at);
        if (!(state.getBlock() instanceof ChestBlock)) throw new IllegalArgumentException("此处不是箱子 "+p);
        ChestType type=state.getValue(ChestBlock.TYPE);
        if (type==ChestType.SINGLE) return new Box(p,null);
        BlockPos other=at.relative(ChestBlock.getConnectedDirection(state));
        if (!level.isLoaded(other)) throw new IllegalArgumentException("大箱子另一半未加载");
        var mate=level.getBlockState(other);
        if (mate.getBlock()!=state.getBlock() || mate.getValue(ChestBlock.TYPE)!=type.getOpposite()
                || !other.relative(ChestBlock.getConnectedDirection(mate)).equals(at))
            throw new IllegalArgumentException("大箱子结构异常 "+p);
        return type==ChestType.LEFT ? new Box(p,point(other)) : new Box(point(other),p);
    }

    ItemStack stack(Sample sample) {
        if (sample.item()==null) return ItemStack.EMPTY;
        return decoded.computeIfAbsent(sample,s -> ItemStack.CODEC.parse(
                level.registryAccess().createSerializationContext(JsonOps.INSTANCE),s.item())
                .result().orElse(ItemStack.EMPTY));
    }

    Sample template(ItemStack stack) {
        var ops=level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var item=ItemStack.CODEC.encodeStart(ops,stack.copyWithCount(1)).result()
                .orElseThrow(()->new IllegalArgumentException("无法保存此物品的组件"));
        var value=new Sample(null,item,stack.getMaxStackSize(),null);
        if (!Slots.matches(stack,stack(value))) throw new IllegalArgumentException("物品组件校验失败");
        return value;
    }

    Sample read(Point p) {
        BlockPos at=pos(p);
        var state=level.getBlockState(at);
        List<ItemFrame> frames=level.getEntitiesOfClass(ItemFrame.class,new AABB(at).inflate(1),
                f -> f.isAlive() && (anchor(f).equals(at) || state.isAir() && f.getPos().equals(at)));
        if (frames.size()>1) return new Sample(null,null,0,"多个展示框");
        List<Cushion> cushions=level.getEntitiesOfClass(Cushion.class,new AABB(at).expandTowards(0,1,0),
                c -> c.isAlive() && anchor(c).equals(at));
        BlockPos mounted=null;
        boolean multiface=state.getBlock() instanceof MultifaceBlock;
        if (!state.isAir() && !multiface && backing(state)==null) {
            for (Direction face:DISPLAY_FACES) {
                BlockPos other=at.relative(face);
                var exhibit=level.getBlockState(other);
                if (!attachedTo(exhibit,face.getOpposite())) continue;
                if (mounted!=null && exhibit.getBlock() instanceof MultifaceBlock
                        && level.getBlockState(mounted).getBlock()==exhibit.getBlock()) continue;
                if (mounted!=null) return new Sample(null,null,0,"同格多个展品");
                mounted=other;
            }
        }
        if (frames.size()+cushions.size()+(mounted!=null?1:0)>1)
            return new Sample(null,null,0,"同格多个展品");
        String block=null;
        ItemStack stack;
        boolean wetCoralBase=(state.getBlock() instanceof LeavesBlock || state.getBlock() instanceof MangroveRootsBlock)
                && state.getValue(BlockStateProperties.WATERLOGGED);
        if (!cushions.isEmpty()) {
            stack=cushions.getFirst().getPickResult();
            if (stack==null || stack.isEmpty()) return new Sample(null,null,0,"坐垫无法选取");
        } else if (wetCoralBase) {
            // Keep the row's original coordinate, but pick the exhibit one block above.
            // Never collapse adjacent coral exhibits into a run of placeholders.
            BlockPos above=at.above();
            var display=level.getBlockState(above);
            var plant=display.getBlock();
            if (!(plant instanceof CoralPlantBlock || plant instanceof CoralFanBlock
                    || plant instanceof CoralWallFanBlock || plant instanceof CoralBlock))
                return new Sample(null,null,0,"上方缺活珊瑚");
            stack=display.getCloneItemStack(level,above,false);
            if (stack.isEmpty()) stack=new ItemStack(plant);
            if (stack.isEmpty()) return new Sample(null,null,0,"珊瑚无法选取");
        } else if (frames.size()==1) {
            stack=frames.getFirst().getItem();
            if (stack.isEmpty()) return new Sample(null,null,0,"空展示框");
        } else if (mounted!=null || state.getBlock() instanceof FlowerPotBlock) {
            // Keep the support index and omit its placeholder ID. Shelves represent
            // the shelf item itself, never the contents of its block entity.
            BlockPos exhibit=mounted==null?at:mounted;
            var display=level.getBlockState(exhibit);
            if (display.getBlock() instanceof FlowerPotBlock pot) {
                // The pot's block item does not identify the plant inside it.
                stack=new ItemStack(pot.getPotted()==Blocks.AIR ? Blocks.FLOWER_POT : pot.getPotted());
            } else if (display.is(Blocks.BIG_DRIPLEAF_STEM)) {
                stack=new ItemStack(Blocks.BIG_DRIPLEAF);
            } else {
                stack=new ItemStack(display.getBlock());
                if (stack.isEmpty()) stack=display.getCloneItemStack(level,exhibit,false);
            }
            if (stack.isEmpty()) return new Sample(null,null,0,"附着展品无法选取");
        } else {
            if (state.isAir()) return new Sample(null,null,0,"空气 / 缺失");
            if (!multiface && !onTop(state) && !(state.getBlock() instanceof ButtonBlock))
                block=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            stack=state.getCloneItemStack(level,at,false);
            if (stack.isEmpty()) stack=new ItemStack(state.getBlock());
            if (stack.isEmpty()) return new Sample(block,null,0,"无物品形式");
        }
        int limit=stack.getMaxStackSize();
        var ops=level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonElement data=ItemStack.CODEC.encodeStart(ops,stack.copyWithCount(1)).result().orElse(null);
        String support=!state.isAir() && !wetCoralBase && (mounted!=null || !frames.isEmpty() || !cushions.isEmpty())
                ? BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString() : null;
        return new Sample(block,data,limit,data==null ? "组件无法保存" :
                limit==64 || limit==16 ? null : "不支持堆叠 "+limit,support);
    }

    // Accumulate only nearby cells. Long rows can cross entity tracking or chunk boundaries.
    int scan(Lane lane, boolean refresh) {
        return scan(lane,refresh,null);
    }
    int scan(Lane lane, boolean refresh, BitSet visited) {
        int changed=0;
        boolean resetProgress=false;
        for (int i=0;i<lane.raw.size();i++) {
            if (visited!=null && visited.get(i)) continue;
            if (!refresh && lane.raw.get(i)!=null) continue;
            Point p=lane.line.at(i);
            BlockPos at=pos(p);
            if (mc.player.distanceToSqr(Vec3.atCenterOf(at))>32*32 ||
                    !level.isLoaded(at.offset(-1,0,-1)) || !level.isLoaded(at.offset(1,0,1)) ||
                    !level.isLoaded(at.offset(1,0,-1)) || !level.isLoaded(at.offset(-1,0,1))) continue;
            Sample next=read(p);
            // An unchanged reading also counts, but distant or unloaded cells do not.
            if (visited!=null) visited.set(i);
            if (!next.equals(lane.raw.get(i))) {
                decoded.remove(lane.raw.get(i));
                resetProgress |= lane.replace(i,next);
                changed++;
            }
        }
        if (resetProgress) model.progress.keySet().removeIf(k->k.startsWith(laneKey(lane.right,lane.number)+"/"));
        return changed;
    }
}
