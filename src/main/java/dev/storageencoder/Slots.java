package dev.storageencoder;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import static dev.storageencoder.Model.*;

/** Plans complete cursor moves on a copy of a vanilla chest menu before sending input. */
final class Slots {
    record Step(int source,int dest,ItemStack before,ItemStack target,int amount) {}
    final int size;
    final ItemStack[] contents;
    int staged=-1;
    ItemStack supply=ItemStack.EMPTY;
    final List<Step> steps=new ArrayList<>();
    final Fillers fillers;

    Slots(ChestMenu menu) { this(menu,Fillers.defaults()); }
    Slots(ChestMenu menu,Fillers fillers) {
        this.fillers=fillers;
        size=menu.getRowCount()*9;
        contents=new ItemStack[menu.slots.size()];
        for (int i=0;i<contents.length;i++) contents[i]=menu.getSlot(i).getItem().copy();
    }
    Slots(Slots previous) {
        fillers=previous.fillers;
        size=previous.size;
        contents=previous.contents.clone();
    }
    boolean unchanged(ChestMenu menu) {
        if (contents.length!=menu.slots.size()) return false;
        for (int i=0;i<contents.length;i++)
            if (!ItemStack.matches(contents[i],menu.getSlot(i).getItem())) return false;
        return true;
    }
    static int value(ItemStack item) {
        if (item.isEmpty()) return 0;
        return item.getCount()*(64/item.getMaxStackSize());
    }
    static boolean matches(ItemStack a,ItemStack b) {
        return !a.isEmpty() && ItemStack.isSameItemSameComponents(a,b);
    }
    int count(ItemStack type, boolean inBox) {
        int n=0;
        for (int i=inBox?0:size;i<(inBox?size:contents.length);i++)
            if (matches(contents[i],type)) n+=contents[i].getCount();
        return n;
    }
    int bulkCount() { return fillers.shared()?0:count(fillers.bulk(),true); }
    int balance() { return bulkCount()*fillers.bulkValue()+count(fillers.unit(),true); }
    int total() {
        int total=0;
        for (int i=0;i<size;i++) total+=value(contents[i]);
        return total;
    }

    // Stage only in a free player slot. The server still checks creative permissions.
    int stage(ItemStack stack) {
        if (staged!=-1 || stack.isEmpty() || stack.getCount()>stack.getMaxStackSize())
            throw new IllegalArgumentException("创造物品数量无效");
        for (int i=contents.length-1;i>=size;i--) {
            if (contents[i].isEmpty()) {
                staged=i;
                supply=stack.copy();
                contents[i]=stack.copy();
                return i;
            }
        }
        throw new IllegalArgumentException("创造模式需要空背包格，请先腾出空间");
    }

    void move(int from,int to,int amount) {
        ItemStack src=contents[from],dest=contents[to];
        if (amount<1 || src.getCount()<amount || !dest.isEmpty() && !matches(dest,src)
                || dest.getCount()+amount>src.getMaxStackSize())
            throw new IllegalArgumentException("无法移动指定数量");
        steps.add(new Step(from,to,src.copy(),dest.copy(),amount));
        contents[to]=src.copyWithCount(dest.getCount()+amount);
        contents[from]=src.copyWithCount(src.getCount()-amount);
    }

    private void relocate(ItemStack type, int amount, boolean out) {
        int low=out?size:0, high=out?contents.length:size;
        for (int i=(out?size:contents.length)-1;i>=(out?0:size) && amount>0;i--) {
            if (!matches(contents[i],type)) continue;
            for (int pass=0;pass<2 && amount>0 && !contents[i].isEmpty();pass++) {
                for (int j=high-1;j>=low && amount>0 && !contents[i].isEmpty();j--) {
                    ItemStack dst=contents[j];
                    if (pass==0 ? !matches(dst,type) : !dst.isEmpty()) continue;
                    int n=Math.min(amount,Math.min(contents[i].getCount(),type.getMaxStackSize()-dst.getCount()));
                    if (n>0) {
                        move(i,j,n);
                        amount-=n;
                    }
                }
            }
        }
        if (amount>0) throw new IllegalArgumentException(out?"背包空间不足":"箱子空间不足");
    }

    Change withdraw(int amount, boolean creative) {
        int before=balance();
        ItemStack unit=fillers.unit();
        Change change=change(bulkCount(),count(unit,true),amount,fillers.bulkValue());
        int need=change.unitsIn()-change.unitsOut();
        if (creative && need>0) stage(unit.copyWithCount(need));
        if (need>count(unit,false))
            throw new IllegalArgumentException("找零还差 "+unit.getHoverName().getString()+" ×"+(need-count(unit,false)));
        // Move only the net difference, leaving as many existing units in place as possible.
        relocate(fillers.bulk(),change.bulkOut(),true);
        if (need>0 && creative) {
            int dest=-1;
            for (int i=size-1;i>=0;i--) {
                if (matches(contents[i],unit)) { dest=i; break; }
                if (dest<0 && contents[i].isEmpty()) dest=i;
            }
            if (dest<0) throw new IllegalArgumentException("无法找零，请检查箱子空间");
            move(staged,dest,need);
        } else if (need>0) relocate(unit,need,false);
        if (need<0) relocate(unit,-need,true);
        if (balance()!=before-amount) throw new IllegalArgumentException("占位余额校验失败");
        return change;
    }

    void execute(Minecraft mc,ChestMenu menu) {
        if (mc.player.containerMenu!=menu || !menu.getCarried().isEmpty())
            throw new IllegalArgumentException("请先放回鼠标物品");
        for (Step s:steps) {
            Slot from=menu.getSlot(s.source), to=menu.getSlot(s.dest);
            if (!from.mayPickup(mc.player) || !to.mayPlace(s.before) || !from.isActive() || !to.isActive()
                    || to.getMaxStackSize(s.before)<s.target.getCount()+s.amount)
                throw new IllegalArgumentException("容器限制了此操作");
        }
        if (staged!=-1) {
            Slot bag=menu.getSlot(staged);
            int index=bag.getContainerSlot();
            int creativeSlot=index<9 ? index+36 : index;
            Slot playerSlot=mc.player.inventoryMenu.getSlot(creativeSlot);
            if (!mc.player.hasInfiniteMaterials() || index<0 || index>=36 || bag.hasItem() ||
                    bag.container!=mc.player.getInventory() || playerSlot.container!=bag.container ||
                    playerSlot.getContainerSlot()!=index)
                throw new IllegalArgumentException("创造模式或空格检查失败");
            playerSlot.set(supply.copy());
            mc.gameMode.handleCreativeModeItemAdd(supply.copy(),creativeSlot);
        }
        for (Step s:steps) {
            if (mc.player.containerMenu!=menu || !menu.getCarried().isEmpty() ||
                    !ItemStack.matches(menu.getSlot(s.source).getItem(),s.before) ||
                    !ItemStack.matches(menu.getSlot(s.dest).getItem(),s.target))
                throw new IllegalArgumentException("物品数量发生变化，请核对");
            click(mc,menu,s.source,0);
            if (!ItemStack.matches(menu.getCarried(),s.before)) throw new IllegalArgumentException("取出异常，请检查鼠标物品");
            int back=s.before.getCount()-s.amount;
            if (back<s.amount) {
                for (int i=0;i<back;i++) click(mc,menu,s.source,1);
                click(mc,menu,s.dest,0);
            } else {
                for (int i=0;i<s.amount;i++) click(mc,menu,s.dest,1);
                click(mc,menu,s.source,0);
            }
            if (!menu.getCarried().isEmpty() ||
                    !ItemStack.matches(menu.getSlot(s.source).getItem(),s.before.copyWithCount(back)) ||
                    !ItemStack.matches(menu.getSlot(s.dest).getItem(),s.before.copyWithCount(s.target.getCount()+s.amount)))
                throw new IllegalArgumentException("移动异常，请检查鼠标和箱子");
        }
    }
    private void click(Minecraft mc, ChestMenu menu,int slot,int button) {
        mc.gameMode.handleContainerInput(menu.containerId,slot,button,ContainerInput.PICKUP,mc.player);
    }
}
