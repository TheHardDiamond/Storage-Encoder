package dev.storageencoder;

import java.util.*;
import java.nio.file.*;
import com.google.gson.*;
import com.mojang.serialization.DynamicOps;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import static dev.storageencoder.Model.*;
import static dev.storageencoder.LogicTest.*;

final class FillTest {
    static List<ItemStack> empty(int n) { return new ArrayList<>(Collections.nCopies(n,ItemStack.EMPTY)); }
    static void verify(Inventory bag) {
        for (int size:List.of(27,54)) {
            var chest=new net.minecraft.world.SimpleContainer(size);
            for (int i=0;i<=size*64;i++) {
                if (i>0) chest.setItem((i-1)/64,new ItemStack(Items.STONE,1+(i-1)%64));
                check(Thresholds.signal(size,i)==net.minecraft.world.inventory.AbstractContainerMenu.getRedstoneSignalFromContainer(chest));
            }
            System.out.println(size+" slots: "+Thresholds.values(size));
            check(Thresholds.values(size).size()==15);
        }
        check(Thresholds.edge(54,247) && Thresholds.edge(54,494) && !Thresholds.edge(54,248));
        check(Thresholds.choose(54,247,true,26,12)==494);
        check(Thresholds.choose(54,247,false,26,12)<0);
        check(Thresholds.capacity(54,247,false,12)==20);
        check(Thresholds.choose(54,312,true,26,12)==494);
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
        model.setVisible(model.entries().get(1),false);
        for (Kind kind:Kind.values()) {
            var filtered=new FillPlan(model,new Address(kind,kind==Kind.SLOT?2:1,64,false),false,items::get);
            check(filtered.products.stream().noneMatch(product->product.stack().getItem()==Items.DIRT));
        }
        model.setVisible(model.hiddenEntries().getFirst(),true);
        check(new FillPlan(model,group,false,items::get).products.size()==2);
        var pearl=new Address(Kind.GROUP,1,16,false);
        for (var addr:sequence(5,10)) check(Address.parse(addr.key(true)).equals(addr));
        var m=ChestMenu.sixRows(3,bag);
        m.getContainer().setItem(0,new ItemStack(Items.BARRIER,55));
        m.getContainer().setItem(1,new ItemStack(Items.SHEARS));
        var first=new Slots(m);
        var plan=new FillPlan(model,group,false,items::get);
        plan.layout(List.of(Arrays.asList(first.contents).subList(0,54)));
        var finalState=plan.prepare(first).getLast();
        check(first.unchanged(m) && finalState.total()==247 && plan.covered.size()==3 && plan.missing==2);
        check(finalState.contents[0].getItem()==Items.STONE && finalState.contents[1].getItem()==Items.DIRT);
        check(finalState.contents[53].getCount()==49 && finalState.balance()==241);
        check(finalState.count(finalState.fillers.unit(),false)==55);
        var again=new FillPlan(model,group,false,items::get);
        again.layout(List.of(Arrays.asList(finalState.contents).subList(0,54)));
        check(again.prepare(finalState).isEmpty());
        var err=empty(54);
        err.set(1,new ItemStack(Items.STONE,3));
        err.set(2,new ItemStack(Items.IRON_INGOT));
        err.set(3,new ItemStack(Items.STONE));
        var invalid=new FillPlan(model,group,false,items::get);
        invalid.layout(List.of(err));
        check(invalid.problems.size()==3);
        check(invalid.target.isEmpty() && invalid.products.size()==2);
        check(invalid.products.getFirst().entries().size()==2 && invalid.products.getFirst().stack().getCount()==3);
        reject(()->invalid.prepare(first));
        model.looseOrder=true;
        err.set(2,ItemStack.EMPTY);
        err.set(3,ItemStack.EMPTY);
        var loose=new FillPlan(model,group,false,items::get);
        loose.layout(List.of(err));
        check(loose.problems.isEmpty() && loose.missing==1 && loose.target.getFirst().getItem()==Items.DIRT);
        var small=new FillPlan(model,pearl,false,items::get);
        small.layout(List.of(empty(54)));
        check(small.markers==235 && small.target.getLast().getCount()==43 && small.target.stream().mapToInt(Slots::value).sum()==247);
        model.expected16=11;
        var over=new FillPlan(model,pearl,false,items::get);
        over.layout(List.of(empty(54)));
        check(!over.problems.isEmpty());
        var addr=new Address(Kind.LANE,1,64,false);
        var pair=new FillPlan(model,addr,false,items::get);
        check(pair.capacity(54)==52);
        pair.layout(List.of(err,err));
        check(!pair.problems.isEmpty());
        model.count64=1;
        model.expected64=1;
        var split=new FillPlan(model,addr,false,items::get);
        split.layout(List.of(empty(54),empty(54)));
        check(split.missing==1 && split.target.getFirst().getItem()==Items.STONE);
        var second=new FillPlan(model,new Address(Kind.LANE,1,64,true),false,items::get);
        second.layout(List.of(split.target,empty(54)));
        check(second.needs<0 && second.missing==1 && second.target.getFirst().getItem()==Items.DIRT);
        model.reverseNumbers=true;
        check(model.entries().getFirst().index()==3 && model.entries().getFirst().slot()==1);
        check(model.entries().getLast().index()==0 && model.entries().getLast().slot()==4);
        model.reverseOrder.add(Kind.GROUP);
        var reversed=new FillPlan(model,group,false,items::get);
        check(reversed.products.getFirst().stack().getItem()==Items.DIRT);
        check(new FillPlan(model,addr,false,items::get).products.getFirst().stack().getItem()==Items.STONE);
        check(model.series(addr,false).size()==1);
        for (int i=0;i<3;i++) {
            check(Address.parse(group.at(i).key(false)).equals(group.at(i)));
            model.bind(Map.of(group.at(i).key(false),new Box(new Point(10+i,20,30),null)));
        }
        check(model.series(group,false).size()==3 && model.series(group,true).size()==1);
        var stocks=new StockCheck();
        stocks.observe(0,0,false,1);
        stocks.observe(1,0,false,2);
        check(stocks.decide(3,3,3).action()==StockCheck.Result.CHECK);
        stocks.observe(2,0,true,4);
        check(stocks.decide(3,3,4).part()==2 && stocks.decide(3,3,4).action()==StockCheck.Result.PUT);
        stocks.observe(2,3,true,5);
        check(stocks.decide(3,3,5).action()==StockCheck.Result.ALREADY);
        stocks.observe(0,3,false,6);
        check(stocks.decide(3,3,6).action()==StockCheck.Result.INVALID);
        var third=block("third",64);
        l.raw.set(2,third);
        var three=new FillPlan(model,group.at(2),false,s->s==third?new ItemStack(Items.SAND):items.get(s));
        var one=empty(27);one.set(0,new ItemStack(Items.STONE));
        var two=empty(27);two.set(0,new ItemStack(Items.DIRT));
        three.layout(List.of(one,two,empty(27)));
        check(three.problems.isEmpty() && three.needs<0 && three.target.getFirst().getItem()==Items.SAND);
        l.raw.set(3,null);
        var partial=new FillPlan(model,group,false,s->s==third?new ItemStack(Items.SAND):items.get(s));
        partial.layout(List.of(empty(54),empty(54),empty(54)));
        check(model.entries().isEmpty() && !partial.problems.isEmpty() && partial.target.isEmpty());
        check(partial.products.size()==3 && partial.products.getFirst().stack().getItem()==Items.STONE);
        check(partial.products.getFirst().entries().getFirst().slot()==4);
        reject(()->partial.prepare(first));
        l.raw.set(3,new Sample(null,null,0,"空展示框"));
        var broken=new FillPlan(model,group,false,s->s==third?new ItemStack(Items.SAND):items.get(s));
        check(!broken.problems.isEmpty() && broken.products.size()==3);
        reject(()->broken.prepare(first));
    }
    static void profile(String path,Inventory bag,DynamicOps<JsonElement> ops) {
        Model data;
        try { data=new Gson().fromJson(Files.readString(Path.of(path)),Model.class); }
        catch (Exception e) { throw new AssertionError(e); }
        try { LegacySettings.renameLanes(data); }
        catch (java.io.IOException e) { throw new AssertionError(e); }
        var keys=new LinkedHashSet<>(data.boxes.keySet());
        data.reverseNumbers=true;
        data.reverseOrder.add(Kind.LANE);
        data.raise16=true;
        for (Entry e:data.entries()) for (Address a:data.targets(e)) keys.add(a.key(e.lane().right));
        int count=0;
        for (String key:keys) {
            var addr=Address.parse(key);
            var p=new FillPlan(data,addr,key.startsWith("右"),s->ItemStack.CODEC.parse(ops,s.item()).getOrThrow());
            p.layout(data.series(addr,key.startsWith("右")).stream().map(x->empty(54)).toList());
            if (!data.boxes.containsKey(key)) System.out.println("Unbound "+key+" "+p.products.size());
            if (p.problems.isEmpty()) {
                if (p.goal!=data.expected(addr.limit())) System.out.println(key+" "+p.products.size()+" target "+p.goal+" markers "+p.markers);
                var m=ChestMenu.sixRows(3,bag);
                check(p.prepare(new Slots(m)).getLast().total()==p.goal);
                count++;
            } else System.out.println(key+" "+p.problems.getFirst().text());
        }
        System.out.println("Planned "+count+" of "+keys.size());
    }
}
