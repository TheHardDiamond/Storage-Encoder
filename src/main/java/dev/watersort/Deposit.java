package dev.watersort;

import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.watersort.Model.*;
import static dev.watersort.WorldIO.pos;

/** One physical chest opening. Never reuse a menu id across screens. */
final class Deposit {
    final WaterSort mod;
    final Minecraft mc;
    final Entry entry;
    final Address target;
    final boolean paired;
    final int boxCount;
    final StockCheck check;
    final Kind kind;
    final Box box;
    final Point clicked;
    final ChestMenu menu;
    final ItemStack wanted;
    final int goal, size, cost;
    boolean synced,finished,canConfirm;
    int age, settle;
    String status="等待同步";
    Button confirm,withdraw;
    boolean withdrawn, stopped;
    int expectedBalance=-1, balance, total;
    int expectedLocal=-1;
    boolean allowCounter;
    final ItemStack shear=new ItemStack(Items.SHEARS), barrier=new ItemStack(Items.BARRIER);
    String notice="";

    Deposit(WaterSort mod, ContainerScreen screen, Point clicked, Address target) {
        this.mod=mod;
        this.clicked=clicked;
        this.target=target;
        kind=target.kind();
        mc=mod.world.mc;
        entry=mod.active;
        wanted=mod.world.stack(entry.sample());
        boxCount=mod.model().series(target,entry.lane().right).size();
        paired=boxCount>1;
        check=mod.check(kind);
        allowCounter=!paired;
        box=mod.model().boxes.get(target.key(entry.lane().right));
        goal=mod.model().count(entry.sample().limit());
        cost=goal*(entry.sample().limit()==16?4:1);
        size=box.slots();
        menu=screen.getMenu();
    }

    void attach(ContainerScreen screen,int width,int height) {
        int x=width/2+90, y=height/2-72, w=Math.min(112,width-x-2);
        confirm=Button.builder(Component.literal("确认放进箱子"), b->attempt(true))
                .bounds(x,y+73,w,20).build();
        confirm.active=canConfirm;
        Screens.getWidgets(screen).add(confirm);
        withdraw=Button.builder(Component.literal("取出"+cost+"个占位物品"),b->withdraw())
                .bounds(x,y+96,w,20).build();
        withdraw.active=canWithdraw();
        Screens.getWidgets(screen).add(withdraw);
        Screens.getWidgets(screen).add(Button.builder(Component.literal("停止任务"), b->{
            if (settle==0) {
                mod.stop("任务已停止");
                finished=true;
                status="已停止";
                confirm.active=false;
                stopped=true;
                withdraw.active=false;
            }
        }).bounds(x,y+119,w,18).build());
        ScreenEvents.afterExtract(screen).register((s,g,mx,my,d)->{
            g.fill(x,y-3,x+w,y+71,0xce101923);
            g.item(wanted,x+2,y);
            String boxLabel=kind.name+(paired ? target.letter():"");
            g.text(mc.font,boxLabel+" ×"+goal,x+20,y+4,0xff81f5da);
            g.text(mc.font,mc.font.plainSubstrByWidth(wanted.getHoverName().getString(),w-4),x+2,y+19,0xffffffff);
            g.text(mc.font,mc.font.plainSubstrByWidth(status,w-3),x+2,y+32,0xffffda82);
            if (synced) {
                int expected=threshold(false);
                if (expected<0) expected=mod.model().expected(entry.sample().limit());
                g.text(mc.font,"占位 "+balance,x+2,y+45,0xffc7dae9);
                g.text(mc.font,(total==expected?"":"! ")+total+"/"+expected,x+2,y+58,
                        total==expected?0xff82efb8:0xffff8369);
            }
            if (!notice.isEmpty()) {
                int span=Math.min(width-6,mc.font.width(notice)+8);
                g.fill((width-span)/2,1,(width+span)/2,14,0xf41c2431);
                g.centeredText(mc.font,mc.font.plainSubstrByWidth(notice,span-4),width/2,3,0xffffda82);
            }
        });
    }

    private void validate() {
        if (stopped || (!finished && mod.active!=entry) || mc.gameMode==null || mc.player==null || mc.player.isSpectator()
                || mc.player.containerMenu!=menu || !(mc.gui.screen() instanceof ContainerScreen s)
                || s.getMenu()!=menu || menu.getRowCount()*9!=size || menu.slots.size()!=size+36
                || !mc.player.isWithinBlockInteractionRange(pos(clicked),0.5)
                || !mod.world.chest(clicked).equals(box))
            throw new IllegalArgumentException("箱位、交互距离或容器结构变化");
        if (!menu.getCarried().isEmpty()) throw new IllegalArgumentException("鼠标上有物品，请先放回");
        if (wanted.isEmpty() || wanted.getMaxStackSize()!=entry.sample().limit())
            throw new IllegalArgumentException("物品数据变化，请重新扫描");
    }
    private boolean same(ItemStack item) {
        return !item.isEmpty() && ItemStack.isSameItemSameComponents(wanted,item);
    }
    int existing() {
        int n=0;
        for (int i=0;i<size;i++) {
            Slot slot=menu.getSlot(i);
            if (slot.container!=menu.getContainer()) throw new IllegalArgumentException("非原版箱子布局");
            if (same(slot.getItem())) n+=slot.getItem().getCount();
        }
        return n;
    }

    void tick() {
        if (synced) {
            balance=total=0;
            for (int i=0;i<menu.getRowCount()*9;i++) {
                ItemStack item=menu.getSlot(i).getItem();
                boolean bundle=Slots.matches(item,shear);
                int value=Slots.value(item);
                total+=value;
                if (bundle || Slots.matches(item,barrier)) balance+=value;
            }
        }
        withdraw.active=canWithdraw();
        if (!stopped && expectedBalance>=0 && balance!=expectedBalance) {
            warn("服务器返回的占位数量变化，请检查");
            return;
        }
        if (finished && !stopped && existing()!=expectedLocal) {
            mod.model().progress.computeIfPresent(entry.id(),(id,bits)->bits & ~(1<<kind.ordinal()));
            mod.save();
            warn("已核对的物品数量变化，请重新开箱");
            return;
        }
        if (finished) return;
        age++;
        if (!synced) {
            if (age>100) warn("未收到箱子数据");
            return;
        }
        if (settle>0) {
            try {
                validate();
                if (existing()!=goal) warn("放入后数量异常，当前 "+existing()+"，期望 "+goal);
                else if (--settle==0) complete("已放入");
            } catch (RuntimeException ex) { warn(ex.getMessage()); }
        } else if ((!canConfirm || paired) && age>=4) attempt(mod.auto);
    }

    private boolean canWithdraw() {
        return allowCounter && synced && !withdrawn && !stopped && settle==0;
    }

    private boolean selectBox(int have) {
        long now=WaterSort.now();
        check.observe(target.part(),have,emptySlot()>=0 && threshold(true)>0,now);
        var decision=check.decide(boxCount,goal,now);
        String label=Address.letter(decision.part());
        allowCounter=false;
        canConfirm=confirm.active=withdraw.active=false;
        switch (decision.action()) {
            case CHECK -> {
                status="请查 "+label+" 箱";
                notice="本箱有 "+have+" 个，关箱后打开 "+label+" 箱查重";
            }
            case ALREADY -> {
                notice=check.counts()+"，无需再放";
                allowCounter=target.part()==decision.part();
                complete(label+" 已达标");
            }
            case INVALID -> warn(check.counts()+"，目标仅一箱有 "+goal+" 个，请检查");
            case FULL -> warn("已绑定的箱子均无可用空间或已达阈值，未放入");
            case PUT -> {
                if ((mod.mask(entry)&1<<kind.ordinal())!=0) {
                    warn("已核对的物品消失，请重新核对");
                } else if (decision.part()==target.part()) {
                    allowCounter=true;
                    withdraw.active=canWithdraw();
                    if (!withdrawn) notice="查重通过，使用 "+label+" 箱";
                    return true;
                } else {
                    status="请开 "+label+" 箱";
                    notice="查重通过，请打开 "+label+" 箱放入";
                }
            }
        }
        return false;
    }

    void attempt(boolean put) {
        if (!synced || finished || settle>0) return;
        try {
            validate();
            int have=existing();
            if (paired && !selectBox(have)) return;
            switch (decide(have,goal)) {
                case WARN -> warn("已有 "+have+" 个，目标 "+goal+"，请手动检查");
                case CORRECT -> complete("已达标");
                case PUT -> {
                    if (threshold(true)<0) throw new IllegalArgumentException("超过阈值或没有足够占位格，请调整阈值或手动加箱");
                    if (!put) {
                        canConfirm=confirm.active=true;
                        status="现有 0 个";
                        return;
                    }
                    confirm.active=canConfirm=false;
                    transfer();
                    settle=10;
                    withdraw.active=false;
                    status="检查数量";
                }
            }
        } catch (RuntimeException ex) { warn(ex.getMessage()); }
    }

    private int threshold(boolean adding) {
        int kinds=adding?1:0,units=adding?cost:0;
        for (int i=0;i<size;i++) {
            ItemStack stack=menu.getSlot(i).getItem();
            if (stack.isEmpty() || Slots.matches(stack,shear) || Slots.matches(stack,barrier)) continue;
            kinds++;
            units+=Slots.value(stack);
        }
        int limit=target.limit();
        return Thresholds.forContent(size,mod.model().expected(limit),mod.model().raise(limit),kinds,units);
    }
    private int emptySlot() {
        for (int i=0;i<size;i++) {
            Slot slot=menu.getSlot(i);
            if (!slot.hasItem() && slot.isActive() && slot.mayPlace(wanted) && slot.getMaxStackSize(wanted)>=goal) {
                return i;
            }
        }
        return -1;
    }
    private void transfer() {
        int dest=emptySlot();
        if (dest<0) throw new IllegalArgumentException("箱内没有可用空格");
        int[] inventory=new int[36];
        for (int i=0;i<36;i++) {
            Slot slot=menu.getSlot(size+i);
            if (slot.container!=mc.player.getInventory()) throw new IllegalArgumentException("背包布局异常");
            if (same(slot.getItem()) && slot.mayPickup(mc.player)) inventory[i]=slot.getItem().getCount();
        }
        Slots transaction=new Slots(menu);
        if (mc.player.hasInfiniteMaterials()) {
            int source=transaction.stage(wanted.copyWithCount(goal));
            transaction.move(source,dest,goal);
        } else {
            List<Move> moves=plan(inventory,goal);
            for (Move move:moves) transaction.move(size+move.slot(),dest,move.take());
        }
        transaction.execute(mc,menu);
        if (existing()!=goal) throw new IllegalArgumentException("数量校验失败，请重新打开检查");
    }
    private void withdraw() {
        if (!canWithdraw()) return;
        try {
            validate();
            if (Slots.matches(wanted,barrier))
                throw new IllegalArgumentException("屏障与计数物品相同，请手动处理");
            Slots t=new Slots(menu);
            Change change=t.withdraw(cost,mc.player.hasInfiniteMaterials());
            withdrawn=true;
            withdraw.active=false;
            t.execute(mc,menu);
            expectedBalance=t.balance();
            notice=change.shearsOut()==0 ? "已取出 "+cost+" 个屏障" :
                    "已取出 1 把剪刀，剩余 "+change.barriersIn()+" 个屏障";
        } catch (RuntimeException ex) {
            if (withdrawn) warn(ex.getMessage());
            else notice=ex.getMessage();
        }
    }
    private void complete(String message) {
        expectedLocal=existing();
        if (paired) {
            check.observe(target.part(),expectedLocal,emptySlot()>=0,WaterSort.now());
            if (settle==0 && expectedLocal==goal && !withdrawn)
                notice=check.counts()+"，已核对";
        }
        status=message;
        finished=true;
        settle=0;
        withdraw.active=canWithdraw();
        confirm.active=false;
        mod.complete(entry,kind,message);
    }
    void warn(String reason) {
        status="异常，已停";
        notice=reason;
        stopped=true;
        withdraw.active=false;
        finished=true;
        confirm.active=false;
        mod.stop(target.label(entry.lane().right)+" · "+wanted.getHoverName().getString()+" · "+reason);
    }
}

