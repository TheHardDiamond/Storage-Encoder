package dev.watersort;

import java.util.*;
import java.nio.file.*;
import com.google.gson.*;
import com.mojang.serialization.DynamicOps;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import static dev.watersort.Model.*;
import static dev.watersort.LogicTest.*;

final class FillTest {
    static List<ItemStack> empty(int n) { return new ArrayList<>(Collections.nCopies(n,ItemStack.EMPTY)); }
    static void verify(Inventory bag) {
        Model model=new Model();
        Point pt=new Point(1,2,3);
        Lane l=new Lane(false,1,new Line(pt,pt.add(new Point(1,0,0),3)));
        var a=block("stone",64);
        var b=block("dirt",64);
        var c=block(null,16);
        l.raw=new ArrayList<>(List.of(a,b,a,c));
        model.lanes.put("L1",l);
        var items=Map.of(a,new ItemStack(Items.STONE),b,new ItemStack(Items.DIRT),c,new ItemStack(Items.ENDER_PEARL));
        var group=new Address(Kind.GROUP,1,64,false);
        var pearl=new Address(Kind.GROUP,1,16,false);
        for (var addr:sequence(5,10)) check(Address.parse(addr.key(true)).equals(addr));
        var m=ChestMenu.sixRows(3,bag);
        m.getContainer().setItem(0,new ItemStack(Items.BARRIER,55));
        m.getContainer().setItem(1,new ItemStack(Items.SHEARS));
        var first=new Slots(m);
        var plan=new FillPlan(model,group,false,items::get);
        plan.layout(Arrays.asList(first.contents).subList(0,54),null);
        var finalState=plan.prepare(first).getLast();
        check(first.unchanged(m) && finalState.total()==247 && plan.covered.size()==3 && plan.missing==2);
        check(finalState.contents[0].getItem()==Items.STONE && finalState.contents[1].getItem()==Items.DIRT);
        check(finalState.contents[53].getCount()==49 && finalState.balance()==241);
        check(finalState.count(finalState.barrier,false)==55);
        var again=new FillPlan(model,group,false,items::get);
        again.layout(Arrays.asList(finalState.contents).subList(0,54),null);
        check(again.prepare(finalState).isEmpty());
        var err=empty(54);
        err.set(1,new ItemStack(Items.STONE,3));
        err.set(2,new ItemStack(Items.IRON_INGOT));
        err.set(3,new ItemStack(Items.STONE));
        var invalid=new FillPlan(model,group,false,items::get);
        invalid.layout(err,null);
        check(invalid.problems.size()==3);
        reject(()->invalid.prepare(first));
        model.looseOrder=true;
        err.set(2,ItemStack.EMPTY);
        err.set(3,ItemStack.EMPTY);
        var loose=new FillPlan(model,group,false,items::get);
        loose.layout(err,null);
        check(loose.problems.isEmpty() && loose.missing==1 && loose.target.getFirst().getItem()==Items.DIRT);
        var small=new FillPlan(model,pearl,false,items::get);
        small.layout(empty(54),null);
        check(small.markers==235 && small.target.getLast().getCount()==43 && small.target.stream().mapToInt(Slots::value).sum()==247);
        model.expected16=11;
        var over=new FillPlan(model,pearl,false,items::get);
        over.layout(empty(54),null);
        check(!over.problems.isEmpty());
        var addr=new Address(Kind.LANE,1,64,false);
        var pair=new FillPlan(model,addr,false,items::get);
        check(pair.capacity(54)==52);
        pair.layout(err,err);
        check(!pair.problems.isEmpty());
        model.expected64=3;
        var split=new FillPlan(model,addr,false,items::get);
        split.layout(empty(54),empty(54));
        check(split.missing==1 && split.target.getFirst().getItem()==Items.STONE);
        var second=new FillPlan(model,new Address(Kind.LANE,1,64,true),false,items::get);
        second.layout(split.target,empty(54));
        check(!second.needsA && second.missing==1 && second.target.getFirst().getItem()==Items.DIRT);
        l.raw.set(3,null);
        check(!new FillPlan(model,group,false,items::get).problems.isEmpty());
    }
    static void profile(String path,Inventory bag,DynamicOps<JsonElement> ops) {
        Model data;
        try { data=new Gson().fromJson(Files.readString(Path.of(path)),Model.class); }
        catch (Exception e) { throw new AssertionError(e); }
        var keys=new LinkedHashSet<>(data.boxes.keySet());
        for (Entry e:data.entries()) for (Address a:e.targets()) keys.add(a.key(e.lane().right));
        int count=0;
        for (String key:keys) {
            var addr=Address.parse(key);
            var p=new FillPlan(data,addr,key.startsWith("右"),s->ItemStack.CODEC.parse(ops,s.item()).getOrThrow());
            p.layout(empty(54),addr.kind()==Kind.LANE && addr.limit()==64?empty(54):null);
            if (!data.boxes.containsKey(key)) System.out.println("Unbound "+key+" "+p.products.size());
            if (p.problems.isEmpty()) {
                var m=ChestMenu.sixRows(3,bag);
                check(p.prepare(new Slots(m)).getLast().total()==p.goal);
                count++;
            } else System.out.println(key+" "+p.problems.getFirst().text());
        }
        System.out.println("Planned "+count+" of "+keys.size());
    }
}
