package dev.storageencoder;

import java.util.*;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import static dev.storageencoder.Model.*;

final class FillSession {
    record Snapshot(List<ItemStack> items,long when) {}
    final StorageEncoder mod;
    final Minecraft mc;
    final ChestMenu menu;
    final Point pos;
    final Box box;
    final String key;
    final Address addr;
    final boolean right;
    final List<Address> series;
    Button fill,auto,prev,next;
    boolean synced,running,finished,halted;
    int age,index,delay,page,preview;
    long expires=Long.MAX_VALUE;
    FillPlan plan;
    List<Slots> steps=List.of();
    Slots current;
    String status="等待箱子同步";
    FillSession(StorageEncoder mod,ContainerScreen screen,Point pos,String key) {
        this.mod=mod;
        mc=mod.world.mc;
        this.pos=pos;
        this.key=key;
        right=key.startsWith("右");
        addr=Address.parse(key);
        series=mod.model().series(addr,right);
        box=mod.model().boxes.get(key);
        menu=screen.getMenu();
    }
    void attach(ContainerScreen screen,int width,int height) {
        int x=width/2+90,y=height/2-80,w=Math.min(112,width-x-2);
        int cols=Math.max(1,(w-4)/18),perPage=cols*8;
        int left=width/2-90-w;
        Button flip=Button.builder(Component.literal("下一页"),b->preview=(preview+1)%previewPages(perPage))
                .bounds(left,y+163,w,18).build();
        GuiCompat.visible(flip,false);
        Screens.getWidgets(screen).add(flip);
        fill=Button.builder(Component.literal("填充本箱"),b->begin()).bounds(x,y+69,w,20).build();
        auto=Button.builder(Component.empty(),b->{
            mod.autoFill=!mod.autoFill;
            if (mod.autoFill && !running && !finished) begin();
            buttons();
        }).bounds(x,y+92,w,20).build();
        prev=Button.builder(Component.literal("◀"),b->{page--;buttons();}).bounds(x,y+140,w/2-1,18).build();
        next=Button.builder(Component.literal("▶"),b->{page++;buttons();}).bounds(x+w/2+1,y+140,w/2-1,18).build();
        Screens.getWidgets(screen).addAll(List.of(fill,auto,prev,next,
                Button.builder(Component.literal("停止填充"),b->halt("已停止，重新开箱可继续核对"))
                        .bounds(x,y+115,w,19).build()));
        buttons();
        GuiCompat.afterExtract(screen,(g,mx,my)->{
            boolean inspect=inspectOnly();
            int size=previewSize();
            int pages=previewPages(perPage);
            preview=Math.min(preview,pages-1);
            GuiCompat.visible(flip,size>perPage);
            if (plan!=null) {
                int start=preview*perPage;
                int end=Math.min(start+perPage,size);
                int x0=left+(w-cols*18)/2;
                g.fill(left,y-4,left+w,y+16+18*((end-start+cols-1)/cols),0xea111c26);
                String header=inspect ? (series.size()>1?"跨箱识别 ":"已识别 ")+size+" 种" : "目标 "+(start+1)+"–"+end;
                if (inspect && pages>1) header+="  "+(preview+1)+"/"+pages;
                g.text(mc.font,mc.font.plainSubstrByWidth(header,w-4),left+2,y+1,inspect?0xff8fcfff:0xff7be6ca);
                for (int i=start;i<end;i++) {
                    var item=inspect ? plan.products.get(i).stack() : plan.target.get(i);
                    int px=x0+18*((i-start)%cols),py=y+14+18*((i-start)/cols);
                    boolean ok=!inspect && ItemStack.matches(item,menu.getSlot(i).getItem());
                    g.fill(px,py,px+17,py+17,inspect?0xff244665:item.isEmpty()?0xff263440:ok?0xff22544a:0xff77572e);
                    if (!item.isEmpty()) {
                        g.item(item,px,py);
                        if (mx>=px && mx<px+17 && my>=py && my<py+17) {
                            if (inspect) g.setComponentTooltipForNextFrame(mc.font,productTooltip(i),mx,my);
                            else g.setTooltipForNextFrame(mc.font,Component.literal("第 "+(i+1)+" 格  "+item.getHoverName().getString()
                                    +" ×"+item.getCount()+(ok?"  已符合":"  待填充")),mx,my);
                        }
                    }
                }
            }
            g.fill(x,y-4,x+w,y+67,0xeb111c26);
            var f=mc.font;
            String title=addr.label(right);
            g.text(f,side(right)+addr.limit()+" 堆叠",x+3,y+2,0xff7be6ca);
            g.text(f,title.substring(title.indexOf("·")+2),x+3,y+15,0xffeef3f8);
            g.text(f,mod.model().looseOrder?"原位补缺":"严格顺序",x+3,y+28,0xffb5c4d1);
            if (halted) g.text(f,"已停止",x+3,y+44,0xffff9077);
            else if (plan!=null && plan.problems.isEmpty()) {
                g.text(f,"待补 "+plan.missing+" 种",x+3,y+41,0xffeef3f8);
                g.text(f,"占位 "+plan.markers,x+3,y+54,0xffffda82);
            } else if (issues()>0) g.text(f,"异常 "+issues()+" 项",x+3,y+44,0xffff9077);
            String line=status;
            if (!halted && issues()>0) {
                var issue=plan.problems.get(page);
                line=(page+1)+"/"+issues()+"  "+issue.text();
                if (!issue.icon().isEmpty()) g.item(issue.icon(),x+w/2-8,y+163);
            }
            int span=Math.min(width-4,f.width(line)+10);
            g.fill((width-span)/2,1,(width+span)/2,15,0xf8101923);
            g.centeredText(f,f.plainSubstrByWidth(line,span-4),width/2,4,
                    issues()>0 || halted ? 0xffff987d : 0xffa0f6dd);
        });
    }
    // A blocked plan has no reliable slot assignments. Never use the catalog index as a slot.
    boolean inspectOnly() { return plan!=null && (halted || issues()>0 || plan.target.size()!=box.slots()); }
    int previewSize() { return plan==null ? 0 : inspectOnly() ? plan.products.size() : plan.target.size(); }
    int previewPages(int perPage) { return Math.max(1,(previewSize()+perPage-1)/perPage); }
    List<Component> productTooltip(int index) {
        var product=plan.products.get(index);
        var origins=product.entries();
        String source=origins.getFirst().label()+(origins.size()>1?" 等 "+origins.size()+" 处":"");
        int have=0;
        for (int slot=0;slot<menu.getContainer().getContainerSize();slot++) {
            var actual=menu.getSlot(slot).getItem();
            if (Slots.matches(actual,product.stack())) have+=actual.getCount();
        }
        return List.of(product.stack().getHoverName(),Component.literal(source),
                Component.literal("本箱 "+have+" 个 · 每种设定 "+product.stack().getCount()+" 个"),
                Component.literal("仅预览识别结果"));
    }
    int issues() { return plan==null ? 0 : plan.problems.size(); }
    void buttons() {
        page=Math.clamp(page,0,Math.max(0,issues()-1));
        GuiCompat.visible(prev,!halted && issues()>1);
        GuiCompat.visible(next,!halted && issues()>1);
        prev.active=page>0;
        next.active=page+1<issues();
        fill.active=!halted && !running && !finished && !steps.isEmpty() && issues()==0;
        auto.setMessage(Component.literal("自动填箱"+(mod.autoFill?"开":"关")));
        auto.active=mod.autoFill || fill.active || finished;
    }
    void validate() {
        if (mc.gameMode==null || mc.player==null || mc.player.isSpectator() || mc.player.containerMenu!=menu
                || mod.bulk!=this || !(mc.gui.screen() instanceof ContainerScreen s) || s.getMenu()!=menu
                || !mc.player.isWithinBlockInteractionRange(WorldIO.pos(pos),0.5)
                || !box.equals(mod.world.chest(pos)) || !box.equals(mod.model().boxes.get(key))
                || menu.getRowCount()*9!=box.slots() || menu.slots.size()!=box.slots()+36)
            throw new IllegalArgumentException("箱位、距离或容器结构变化");
        if (!menu.getCarried().isEmpty()) throw new IllegalArgumentException("请先放回鼠标上的物品");
        for (int i=0;i<menu.slots.size();i++)
            if (menu.getSlot(i).container!=(i<box.slots()?menu.getContainer():mc.player.getInventory()))
                throw new IllegalArgumentException("背包或箱子布局异常");
    }
    void remember() {
        if (series.size()>1) mod.recent.put(key,new Snapshot(List.copyOf(Arrays.asList(current.contents).subList(0,current.size)),StorageEncoder.now()));
    }
    void check() {
        plan=new FillPlan(mod.model(),addr,right,mod.world::stack);
        current=new Slots(menu,plan.fillers);
        remember();
        steps=List.of();
        List<ItemStack> here=Arrays.asList(current.contents).subList(0,current.size);
        List<List<ItemStack>> all=new ArrayList<>();
        StringJoiner missing=new StringJoiner("、");
        for (Address a:series) {
            if (a.equals(addr)) { all.add(here); continue; }
            String mate=a.key(right);
            Snapshot snap=mod.recent.get(mate);
            if (!mod.model().boxes.containsKey(mate)) plan.error("未绑定 "+a.label(right));
            else if (snap==null || StorageEncoder.now()-snap.when>StockCheck.MAX_AGE) missing.add(a.letter());
            else {
                expires=Math.min(expires,snap.when+StockCheck.MAX_AGE);
                all.add(snap.items);
            }
        }
        if (missing.length()>0) plan.error("已记录本箱，请开 "+missing+" 箱查重，60 秒内有效");
        if (all.size()==series.size()) {
            plan.layout(all);
            if (plan.needs>=0) plan.error("请先填完 "+Address.letter(plan.needs)+" 箱");
        }
        if (issues()==0) {
            try {
                steps=plan.prepare(current);
                if (steps.isEmpty()) done();
                else if (!mc.player.hasInfiniteMaterials()) {
                    steps=List.of();
                    plan.error("整箱填充需要创造模式");
                } else status="目标 "+plan.goal+"　待补 "+plan.missing+" 种，箱尾 "+plan.fillers.summary(plan.markers);
            } catch (IllegalArgumentException e) { plan.error(e.getMessage()); }
        }
        buttons();
    }
    void begin() {
        if (!fill.active) return;
        try {
            validate();
            if (!current.unchanged(menu)) throw new IllegalArgumentException("内容已变，请重新核对");
            running=true;
            buttons();
        } catch (RuntimeException e) { halt(e.getMessage()); }
    }
    void halt(String message) {
        running=false;
        halted=true;
        mod.autoFill=false;
        mod.recent.remove(key);
        status=message;
        steps=List.of();
        buttons();
        mod.tell(message);
    }
    void done() {
        finished=true;
        running=false;
        plan.missing=0;
        status="已核对 "+current.total()+" / "+plan.goal+(addr.part()+1<series.size()?"，请继续核对 "+Address.letter(addr.part()+1)+" 箱":"");
        boolean changed=false;
        for (Entry e:plan.covered) {
            int value=mod.mask(e) | (1<<addr.kind().ordinal());
            if (value!=mod.mask(e)) {
                mod.model().progress.put(e.id(),value);
                changed=true;
            }
        }
        if (changed) mod.save();
        buttons();
    }
    void tick() {
        if (halted) return;
        age++;
        if (!synced || age<5) {
            if (age>100) halt("未收到箱子数据");
            return;
        }
        try {
            if (running || finished) {
                validate();
                if (!current.unchanged(menu)) throw new IllegalArgumentException("箱子或背包变化，请重新打开核对");
                if (finished) { remember(); return; }
                if (StorageEncoder.now()>expires) throw new IllegalArgumentException("查重过期，请重新打开另一箱");
                if (delay>0) { delay--; return; }
                if (index==steps.size()) { remember(); done(); return; }
                Slots step=steps.get(index);
                step.execute(mc,menu);
                current=step;
                index++;
                status="填充 "+index+" / "+steps.size()+"　请勿关箱或移动物品";
                delay=index==steps.size()?10:1;
                return;
            }
            if (!menu.getCarried().isEmpty()) {
                if (current!=null) halt("已手动操作，请重新开箱核对");
                return;
            }
            validate();
            if (current==null) {
                check();
                if (mod.autoFill && fill.active) begin();
            } else if (!current.unchanged(menu)) halt("箱子或背包变化，请重新开箱核对");
            else if (StorageEncoder.now()>expires) halt("查重过期，请重新打开另一箱");
            else remember();
        } catch (RuntimeException ex) { halt(ex.getMessage()); }
    }
}
