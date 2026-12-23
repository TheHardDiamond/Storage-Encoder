package dev.storageencoder;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import static dev.storageencoder.Model.*;
import static dev.storageencoder.LogicTest.*;

final class FillerTest {
    static void verify(Inventory bag) {
        check(Fillers.byId("stone").getItem()==Items.STONE);
        reject(()->Fillers.byId("bad id?"));
        reject(()->Fillers.byId("minecraft:air"));
        reject(()->Fillers.byId("absent:unknown"));
        reject(()->new Fillers(ItemStack.EMPTY,new ItemStack(Items.STONE)));
        reject(()->new Fillers(new ItemStack(Items.STONE),new ItemStack(Items.ENDER_PEARL)));
        ItemStack named=new ItemStack(Items.PAPER);
        named.set(DataComponents.CUSTOM_NAME,Component.literal("Unit"));
        var special=new Fillers(new ItemStack(Items.ENDER_PEARL),named);
        check(!special.isMarker(new ItemStack(Items.PAPER)) && special.isMarker(named.copyWithCount(2)));
        for (var pair:List.of(special,new Fillers(new ItemStack(Items.STICK),named),new Fillers(named,named),
                new Fillers(new ItemStack(Items.IRON_AXE),named))) {
            for (int amount=1;amount<=64;amount++) for (int units=0;units<=64;units++) {
                var menu=ChestMenu.threeRows(4,bag);
                menu.getContainer().setItem(25,pair.fullStack());
                menu.getContainer().setItem(26,pair.unit().copyWithCount(units));
                var slots=new Slots(menu,pair);
                check(slots.balance()==64+units);
                slots.withdraw(amount,true);
                check(slots.balance()==64+units-amount && slots.total()==slots.balance());
                check(slots.unchanged(menu)==false);
                check(new Slots(menu,pair).balance()==64+units);
            }
        }
        var model=new Model();
        var p=new Point(0,0,0);
        var lane=new Lane(false,1,new Line(p,p));
        var item=block("paper",64);
        lane.raw.set(0,item);
        model.lanes.put("L1",lane);
        model.bulkFiller=block("pearl",16);
        model.unitFiller=block("named",64);
        var decode=Map.of(item,new ItemStack(Items.PAPER),model.bulkFiller,special.bulk(),model.unitFiller,named);
        var addr=new Address(Kind.GROUP,1,64,0);
        var plan=new FillPlan(model,addr,false,decode::get);
        plan.layout(List.of(FillTest.empty(54)));
        var end=plan.prepare(new Slots(ChestMenu.sixRows(1,bag),special)).getLast();
        check(end.balance()==244 && end.total()==247 && end.contents[52].getCount()==16);
        check(end.count(named,true)==52 && end.count(new ItemStack(Items.PAPER),true)==3);
        model.unitFiller=item;
        check(!new FillPlan(model,addr,false,decode::get).problems.isEmpty());
        model.unitFiller=null;
        model.bulkFiller=null;
        var defaults=Fillers.load(model,decode::get);
        check(defaults.bulk().getItem()==Items.SHEARS && defaults.unit().getItem()==Items.BARRIER);
    }
}
