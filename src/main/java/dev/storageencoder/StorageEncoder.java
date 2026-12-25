package dev.storageencoder;

import java.util.*;
import java.io.IOException;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.gizmos.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.platform.InputConstants;
import org.slf4j.LoggerFactory;

import static dev.storageencoder.Model.*;
import static dev.storageencoder.WorldIO.*;

public final class StorageEncoder implements ClientModInitializer {
    static final String ID="storage_encoder";
    static StorageEncoder instance;
    KeyMapping open,mark,stopKey,toggle;
    WorldIO world;
    ClientLevel level;
    Entry active;
    Fillers activeFillers;
    final Map<Kind,StockCheck> checks=new EnumMap<>(Kind.class);
    StockCheck check(Kind kind) { return checks.computeIfAbsent(kind,k->new StockCheck()); }
    boolean auto;
    private final Map<Lane,BitSet> visited=new IdentityHashMap<>();
    Deposit deposit;
    FillSession bulk;
    boolean autoFill;
    final Map<String,FillSession.Snapshot> recent=new HashMap<>();
    Point pending;
    int timeout,ticks;
    String message="";
    int tab,number=1,limit=64,boxNumber=1,page;
    Kind kind=Kind.LANE;
    boolean right;
    int part;
    Point start;
    enum Mode { NONE, LINES, BOXES, ORDERED, FILL_GAPS, RESCAN }
    private boolean walking() { return mode==Mode.FILL_GAPS || mode==Mode.RESCAN; }
    List<Address> order=List.of();
    int cursor;
    Mode mode=Mode.NONE;
    Model model() { return world.model; }
    Address address(int n) { return new Address(kind,n,limit,part); }
    String currentBox() { return address(boxNumber).key(right); }
    String currentLabel() { return address(boxNumber).label(right); }

    private KeyMapping key(String name,int code) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key."+ID+"."+name,code,KeyMapping.Category.INVENTORY));
    }
    @Override public void onInitializeClient() {
        instance=this;
        open=key("open",InputConstants.KEY_U);
        mark=key("mark",InputConstants.KEY_I);
        stopKey=key("stop",InputConstants.KEY_K);
        toggle=key("toggle",InputConstants.KEY_J);
        try {
            var options=FabricLoader.getInstance().getGameDir().resolve("options.txt");
            var bindings=Map.of("open",open,"mark",mark,"stop",stopKey,"toggle",toggle);
            var previous=LegacySettings.keys(options);
            for (var entry:previous.entrySet()) {
                try { bindings.get(entry.getKey()).setKey(InputConstants.getKey(entry.getValue())); }
                catch (IllegalArgumentException ignored) { /* Keep the new default for unknown keys. */ }
            }
            if (!previous.isEmpty()) KeyMapping.resetMapping();
        } catch (IOException ex) {
            LoggerFactory.getLogger(ID).warn("Could not read previous key bindings",ex);
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        GuiCompat.registerHud(Identifier.fromNamespaceAndPath(ID,"targets"),this::hud);
        UseBlockCallback.EVENT.register((player,level,hand,hit)->{
            if (world!=null && world.level==level && player==world.mc.player && !model().hidden && mode==Mode.NONE) {
                pending=null;
                Point p=point(hit.getBlockPos());
                if (active==null) {
                    if (model().boxes.values().stream().anyMatch(box->box.contains(p))) { pending=p; timeout=40; }
                } else for (Address target:model().targets(active)) {
                    Box box=model().boxes.get(target.key(active.lane().right));
                    if (box!=null && box.contains(p)) { pending=p; timeout=40; }
                }
            }
            return InteractionResult.PASS;
        });
        ScreenEvents.AFTER_INIT.register((mc,screen,w,h)->{
            if (world==null || world.level!=mc.level || model().hidden) return;
            Point clicked=pending;
            pending=null;
            if (!(screen instanceof ContainerScreen container)) return;
            if (deposit!=null && deposit.menu==container.getMenu()) {
                deposit.attach(container,w,h);
                return;
            }
            if (bulk!=null && bulk.menu==container.getMenu()) {
                bulk.attach(container,w,h);
                return;
            }
            if (clicked==null || timeout<=0) return;
            if (active==null) {
                for (var e:model().boxes.entrySet()) if (e.getValue().contains(clicked)) {
                    try {
                        bulk=new FillSession(this,container,clicked,e.getKey());
                        bulk.attach(container,w,h);
                    } catch (IllegalArgumentException ex) { stop(ex.getMessage()); }
                    break;
                }
                return;
            }
            for (Address target:model().targets(active)) {
                Box b=model().boxes.get(target.key(active.lane().right));
                if (b!=null && b.contains(clicked)) {
                    deposit=new Deposit(this,container,clicked,target);
                    deposit.attach(container,w,h);
                    break;
                }
            }
        });
    }

    public static void onContents(int id) {
        if (instance==null) return;
        Deposit d=instance.deposit;
        FillSession f=instance.bulk;
        if (f!=null && f.menu.containerId==id && f.mc.player!=null && f.mc.player.containerMenu==f.menu)
            f.synced=true;
        if (d!=null && d.menu.containerId==id && d.mc.player!=null && d.mc.player.containerMenu==d.menu)
            d.synced=true;
    }

    void save() {
        try { world.save(); }
        catch (Exception ex) {
            LoggerFactory.getLogger(ID).error("Saving {}",world.file,ex);
            stop("配置保存失败，请检查日志");
        }
    }
    void tell(String text) {
        message=text;
        var player=Minecraft.getInstance().player;
        if (player!=null) player.sendOverlayMessage(Component.literal("[仓储编码] "+text));
    }
    void cancel() {
        active=null;
        activeFillers=null;
        checks.clear();
        mode=Mode.NONE;
        order=List.of();
        cursor=0;
        pending=start=null;
        visited.clear();
        deposit=null;
        bulk=null;
        recent.clear();
        autoFill=false;
    }
    void stop(String msg) { cancel(); tell(msg); }
    void toggleUi() {
        model().hidden=!model().hidden;
        if (model().hidden) cancel();
        save();
        message=model().hidden ? "辅助界面已隐藏，任务已停止" : "辅助界面已显示";
        world.mc.player.sendOverlayMessage(Component.literal(message));
    }

    void begin(Entry entry) {
        if (entry.sample().issue()!=null || world.stack(entry.sample()).isEmpty())
            throw new IllegalArgumentException("该格无法分箱，请重新扫描");
        var chosen=Fillers.load(model(),world::stack);
        if (chosen.isMarker(world.stack(entry.sample())))
            throw new IllegalArgumentException("目标和填充物相同，请更换或重命名填充物");
        for (Entry other:model().entries()) {
            if (entry.lane().right!=other.lane().right || entry.sample().limit()!=other.sample().limit()) continue;
            if (other.lane().number==entry.lane().number || other.group()==entry.group() || other.slot()==entry.slot())
                if (chosen.isMarker(world.stack(other.sample())))
                    throw new IllegalArgumentException(other.label()+" 与填充物冲突，请更换或改名");
        }
        for (Address target:model().targets(entry)) {
            if (!model().boxes.containsKey(target.key(entry.lane().right)))
                throw new IllegalArgumentException("缺少箱位："+target.label(entry.lane().right));
        }
        cancel();
        active=entry;
        activeFillers=chosen;
        model().progress.remove(entry.id());
        message="请打开高亮箱子";
    }
    int mask(Entry e) { return model().progress.getOrDefault(e.id(),0); }
    void complete(Entry entry,Kind k,String note) {
        int bits=mask(entry) | (1<<k.ordinal());
        model().progress.put(entry.id(),bits);
        if (bits==7) active=null;
        tell(entry.label()+" · "+k.name+note+" · "+Integer.bitCount(bits)+"/3"+(bits==7?"　本项完成":""));
        save();
    }

    void markNext() {
        Point p=world.aim();
        if (mode==Mode.LINES) {
            if (start==null) { start=p; tell("起点 "+p+"，请标终点"); return; }
            Lane lane=new Lane(right,number,new Line(start,p));
            String key=laneKey(right,number);
            if (model().lanes.containsKey(key)) throw new IllegalArgumentException("通道已存在，请先删除或改编号");
            model().lanes.put(key,lane);
            world.scan(lane,true);
            tell(lane.label()+" 已记录 "+lane.line.size()+" 格");
            start=null;
            number++;
        } else if (mode==Mode.ORDERED) {
            bindOrdered(p);
            return;
        } else if (mode==Mode.BOXES) {
            bindRow(p,new Point(0,0,0),1);
            return;
        } else throw new IllegalArgumentException("请先在面板选择连续标记");
        save();
    }
    void startOrder(List<Address> layout) {
        cancel();
        order=layout;
        mode=Mode.ORDERED;
        nextUnbound();
    }
    private void nextUnbound() {
        while (cursor<order.size() && model().boxes.containsKey(order.get(cursor).key(right))) cursor++;
        if (cursor>=order.size()) {
            stop(side(right)+"侧已标完 "+order.size()+" 个箱位");
            return;
        }
        Address next=order.get(cursor);
        kind=next.kind();
        boxNumber=next.number();
        limit=next.limit();
        part=next.part();
    }
    void bindOrdered(Point p) {
        if (mode!=Mode.ORDERED) throw new IllegalArgumentException("请先开启顺序标箱");
        Address address=order.get(cursor);
        String key=address.key(right);
        if (model().boxes.containsKey(key)) throw new IllegalArgumentException("箱位已绑定");
        model().bind(Map.of(key,world.chest(p)));
        tell(address.label(right)+" 已标记");
        save();
        if (mode==Mode.ORDERED) nextUnbound();
    }
    void bindRow(Point first,Point step,int count) {
        if (count<1 || count>100 || boxNumber+count>1001) throw new IllegalArgumentException("每批 1–100 个，箱号上限 1000");
        Map<String,Box> changes=new LinkedHashMap<>();
        for (int i=0;i<count;i++) {
            String key=address(boxNumber+i).key(right);
            if (model().boxes.containsKey(key)) throw new IllegalArgumentException(key+" 已有绑定，请先解绑");
            changes.put(key,world.chest(first.add(step,i)));
        }
        model().bind(changes);
        tell(currentLabel()+" 起已绑定 "+count+" 箱");
        boxNumber+=count;
        save();
    }
    void startWalk(boolean refresh) {
        if (model().lanes.isEmpty()) throw new IllegalArgumentException("请先定义通道");
        cancel();
        mode=refresh ? Mode.RESCAN : Mode.FILL_GAPS;
        ticks=0;
        scan(refresh);
    }
    void scan(boolean refresh) {
        int changed=0;
        boolean complete=true;
        for (Lane l:model().lanes.values()) {
            BitSet seen=mode==Mode.RESCAN ? visited.computeIfAbsent(l,k->new BitSet(k.raw.size())) : null;
            changed+=world.scan(l,refresh,seen);
            complete &= seen==null ? l.ready() : seen.cardinality()==l.raw.size();
        }
        if (refresh || changed>0) message="更新 "+changed+" 格 · "+coverage();
        if (changed>0) save();
        if (walking() && complete) stop(mode==Mode.RESCAN ? "全部通道已重扫" : "全部通道已扫描");
    }
    String coverage() {
        int n=0,total=0;
        for (Lane l:model().lanes.values()) {
            total+=l.raw.size();
            if (mode==Mode.RESCAN) {
                BitSet seen=visited.get(l);
                if (seen!=null) n+=seen.cardinality();
            } else n+=l.raw.size()-Collections.frequency(l.raw,null);
        }
        return (mode==Mode.RESCAN ? "本轮重扫 " : "已扫描 ")+n+" / "+total+" 格";
    }

    private void tick(Minecraft mc) {
        if (level!=mc.level) {
            cancel();
            level=mc.level;
            world=null;
            auto=right=false;
            part=0;
            limit=64;
            kind=Kind.LANE;
            number=boxNumber=1;
            tab=page=0;
            message="";
            if (level!=null) {
                try { world=new WorldIO(mc); }
                catch (Exception ex) {
                    LoggerFactory.getLogger(ID).error("Loading profile",ex);
                    message="无法读取分箱配置，已停用，请检查日志";
                }
            }
        }
        if (mc.player==null || mc.level==null) return;
        if (timeout>0 && --timeout==0) pending=null;
        while (toggle.consumeClick()) if (world!=null && mc.gui.screen()==null) toggleUi();
        while (stopKey.consumeClick()) stop("已停止");
        if (bulk!=null) {
            if (!(mc.gui.screen() instanceof ContainerScreen s) || s.getMenu()!=bulk.menu) {
                if (bulk.running) bulk.halt("已中止填充，请重新开箱核对");
                bulk=null;
            } else bulk.tick();
        }
        if (deposit!=null) {
            if (!(mc.gui.screen() instanceof ContainerScreen s) || s.getMenu()!=deposit.menu) {
                if (deposit.settle>0 && !deposit.finished) stop("已提前关箱，请重新打开核对数量");
                deposit=null;
            } else deposit.tick();
        }
        while (open.consumeClick()) {
            if (world==null) tell(message);
            else if (mc.gui.screen()==null) mc.gui.setScreen(new Panel(this));
        }
        if (world==null || model().hidden) {
            while (mark.consumeClick()) {}
            return;
        }
        try {
            while (mark.consumeClick()) if (mc.gui.screen()==null) markNext();
            if (walking() && ++ticks%20==0) scan(mode==Mode.RESCAN);
        } catch (RuntimeException e) { tell(e.getMessage()); }
        if (model().highlight && mc.gui.screen()==null) drawTargets();
    }

    static final int[] COLORS={0xff57efd1,0xffffc668,0xff86bdff};
    static long now() { return System.nanoTime()/1_000_000L; }
    private Address nextBox(Kind k) {
        Address a=active.address(k);
        int n=model().series(a,active.lane().right).size();
        if (n==1) return a;
        return a.at(check(k).decide(n,model().count(a.limit()),now()).part());
    }
    void drawTargets() {
        if (start!=null) Gizmos.cuboid(pos(start),GizmoStyle.stroke(COLORS[0],2)).setAlwaysOnTop();
        if (active==null) return;
        for (Kind k:Kind.values()) {
            if ((mask(active)&1<<k.ordinal())!=0) continue;
            Box b=model().boxes.get(nextBox(k).key(active.lane().right));
            int c=COLORS[k.ordinal()];
            GizmoStyle style=GizmoStyle.stroke(c,2.5f);
            Gizmos.cuboid(pos(b.first()),style).setAlwaysOnTop();
            if (b.second()!=null) Gizmos.cuboid(pos(b.second()),style).setAlwaysOnTop();
        }
    }

    void hud(GuiGraphicsExtractor g) {
        if (world==null || model().hidden || world.mc.gui.screen()!=null) return;
        var font=world.mc.font;
        if (active==null) {
            String msg=switch(mode) {
                case NONE -> autoFill?"自动填箱已开启":"";
                case FILL_GAPS, RESCAN -> coverage()+" · 沿通道行走";
                case LINES -> side(right)+number+" 道 · 记录"+(start==null?"起点":"终点");
                case BOXES -> currentLabel()+" · 标记箱子";
                case ORDERED -> (cursor+1)+"/"+order.size()+"  下一箱  "+currentLabel();
            };
            if (!msg.isEmpty()) g.text(font,msg+"　"+(mode==Mode.NONE || walking()?"":mark.getTranslatedKeyMessage().getString()+" 标记 / ")
                    +stopKey.getTranslatedKeyMessage().getString()+" 停止",7,7,0xff92ffe4);
            return;
        }
        ItemStack item=world.stack(active.sample());
        g.fill(4,4,255,69,0xb518212c);
        g.item(item,8,7);
        g.text(font,font.plainSubstrByWidth(item.getHoverName().getString(),112),29,11,0xffffffff);
        g.text(font,(auto?"自动":"手动")+" ×"+model().count(active.sample().limit()),147,11,0xffcdf9ed);
        for (Kind k:Kind.values()) {
            Address target=nextBox(k);
            String key=target.key(active.lane().right);
            boolean done=(mask(active)&1<<k.ordinal())!=0;
            String label=target.label(active.lane().right);
            int n=model().series(target,active.lane().right).size();
            if (n>1 && !done) {
                var decision=check(k).decide(n,model().count(target.limit()),now());
                label=(decision.action()==StockCheck.Result.CHECK?"查重 ":"放入 ")+label;
            }
            g.text(font,label+"   "+(done?"已核对":model().boxes.get(key)),10,27+13*k.ordinal(),
                    done?0xffa1adae:COLORS[k.ordinal()]);
        }
    }
}
