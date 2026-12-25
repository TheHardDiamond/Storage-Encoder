package dev.storageencoder;

import java.util.*;
import java.util.function.Function;
import net.minecraft.world.item.*;
import static dev.storageencoder.Model.*;

/** Pure layout calculation. Never changes the menu or the supplied stacks. */
final class FillPlan {
    record Issue(ItemStack icon,String text) {}
    record Product(ItemStack stack,List<Entry> entries) {}
    final List<Product> products=new ArrayList<>();
    final List<Issue> problems=new ArrayList<>();
    final List<ItemStack> target=new ArrayList<>();
    final List<Entry> covered=new ArrayList<>();
    final Fillers fillers;
    final int count,base,weight;
    final boolean raise;
    int goal,missing,markers,needs=-1;
    final boolean strict;
    final Address address;

    FillPlan(Model data,Address addr,boolean right,Function<Sample,ItemStack> decode) {
        address=addr;
        fillers=Fillers.load(data,decode);
        strict=!data.looseOrder;
        count=data.count(addr.limit());
        base=goal=data.expected(addr.limit());
        raise=data.raise(addr.limit());
        weight=addr.limit()==16?4:1;
        if (goal<1 || goal>3456) error("比较器目标无效");
        int sources=0;
        for (Lane l:data.lanes.values()) {
            if (l.right!=right || addr.kind()==Kind.LANE && l.number!=addr.number()) continue;
            sources++;
            if (!l.ready()) error(l.label()+" 尚未扫完");
        }
        if (sources==0) error("没有对应的通道数据");
        for (String key:data.boxes.keySet()) {
            if (!key.startsWith(side(right))) continue;
            Address a=Address.parse(key);
            if (a.kind()==Kind.LANE && (addr.kind()!=Kind.LANE || a.number()==addr.number())
                    && !data.lanes.containsKey(laneKey(right,a.number()))) error(side(right)+a.number()+" 道未定义");
        }
        // Unfinished source lanes already block writes above. Keep their known items for inspection.
        for (Entry e:data.entries(true)) {
            // An empty frame or missing display has a position but no valid stack size.
            if (e.lane().right!=right || e.number(addr.kind())!=addr.number()) continue;
            Sample s=e.sample();
            if (s.issue()!=null) { error(e.label()+" "+s.issue()); continue; }
            if (s.limit()!=addr.limit()) continue;
            ItemStack stack=decode.apply(s);
            if (stack.isEmpty() || stack.getMaxStackSize()!=addr.limit()) {
                error(e.label()+" 物品无效");
                continue;
            }
            if (marker(stack)) error(e.label()+" 与计数物品冲突");
            int idx=find(stack);
            if (idx<0) {
                idx=products.size();
                products.add(new Product(stack.copyWithCount(count),new ArrayList<>()));
            }
            products.get(idx).entries.add(e);
        }
        if (data.reverseOrder.contains(addr.kind())) Collections.reverse(products);
        if (products.isEmpty()) error("该箱没有对应展品，请检查编号、堆叠和扫描方向");
    }
    void error(String msg) { problems.add(new Issue(ItemStack.EMPTY,msg)); }
    boolean marker(ItemStack s) { return fillers.isMarker(s); }
    int find(ItemStack s) {
        for (int i=0;i<products.size();i++) if (Slots.matches(products.get(i).stack,s)) return i;
        return -1;
    }
    int capacity(int size) { return Thresholds.capacity(size,base,raise,count*weight); }

    // Inspect every bound container before selecting destinations. Index 0 is always A.
    void layout(List<List<ItemStack>> boxes) {
        int current=address.part(), n=products.size(), m=boxes.size();
        if (current>=m) { error("缺少对应分箱"); return; }
        int[] cap=new int[m],used=new int[m],start=new int[m];
        int total=0;
        for (int p=0;p<m;p++) {
            int size=boxes.get(p).size();
            cap[p]=capacity(size);
            if (cap[p]<0) {
                error(Address.letter(p)+" 箱的目标 "+base+" 不能减 1 降档，请在阈值页调整");
                return;
            }
            start[p]=total;
            total+=cap[p];
        }
        if (n>total) error(n+" 种折算 "+n*count*weight+"，当前最多 "+total+" 种，请调整阈值或手动加箱");
        int[] owner=new int[n],pos=new int[n];
        Arrays.fill(owner,-1);
        for (int p=0;p<m;p++) {
            var items=boxes.get(p);
            for (int i=0;i<items.size();i++) {
                ItemStack s=items.get(i);
                if (s.isEmpty() || marker(s)) continue;
                String where=Address.letter(p)+" 第"+(i+1)+"格 "+s.getHoverName().getString();
                int id=find(s);
                if (id<0) { problems.add(new Issue(s,where+" 不在清单或组件不符")); continue; }
                if (owner[id]!=-1) {
                    problems.add(new Issue(s,where+" 重复，已在"+Address.letter(owner[id])+"第"+(pos[id]+1)+"格"));
                    continue;
                }
                owner[id]=p;
                pos[id]=i;
                used[p]++;
                if (s.getCount()!=count) problems.add(new Issue(s,where+" 有 "+s.getCount()+" 个，应有 "+count+" 个"));
                if (strict && id<total) {
                    int want=0;
                    while (id>=start[want]+cap[want]) want++;
                    int slot=id-start[want];
                    if (p!=want || slot!=i) problems.add(new Issue(s,where+" 应在"+Address.letter(want)+"第"+(slot+1)+"格"));
                }
            }
            if (used[p]>cap[p]) error(Address.letter(p)+" 箱已有展品超出容量或目标");
        }
        if (!problems.isEmpty()) return;
        List<ItemStack> here=boxes.get(current);
        target.addAll(Collections.nCopies(here.size(),ItemStack.EMPTY));
        for (int i=0;i<n;i++) {
            if (owner[i]!=current) continue;
            target.set(pos[i],products.get(i).stack);
            covered.addAll(products.get(i).entries);
        }
        int free=0,dest=0;
        for (int i=0;i<n;i++) {
            if (owner[i]!=-1) continue;
            while (used[dest]>=cap[dest]) dest++;
            used[dest]++;
            if (dest<current && needs==-1) needs=dest;
            if (dest!=current) continue;
            while (!target.get(free).isEmpty()) free++;
            target.set(free,products.get(i).stack);
            covered.addAll(products.get(i).entries);
            missing++;
        }
        goal=Thresholds.choose(here.size(),base,raise,used[current],count*weight);
        if (goal<0) { error("当前展品数量无法达到所选比较器阈值"); return; }
        markers=goal-used[current]*count*weight;
        int left=markers;
        for (int i=target.size()-1;i>=0 && left>0;i--) {
            if (!target.get(i).isEmpty()) continue;
            int loose=left%64;
            target.set(i,loose==0?fillers.fullStack():fillers.unit().copyWithCount(loose));
            left-=loose==0?64:loose;
        }
        if (left!=0) error("没有足够的计数格");
    }

    // Simulate every click before the first write. Existing exhibits are never moved.
    List<Slots> prepare(Slots start) {
        if (!problems.isEmpty() || target.size()!=start.size) throw new IllegalArgumentException("清单不完整");
        List<Slots> steps=new ArrayList<>();
        Slots state=start;
        for (int i=0;i<target.size();i++) {
            ItemStack old=state.contents[i];
            if (old.isEmpty() || ItemStack.matches(old,target.get(i))) continue;
            if (!marker(old)) throw new IllegalArgumentException("第 "+(i+1)+" 格发生变化");
            int dest=-1;
            for (int j=target.size()-1;j>=0;j--)
                if (state.contents[j].isEmpty() && ItemStack.matches(old,target.get(j))) { dest=j; break; }
            if (dest<0) {
                for (int j=state.size;j<state.contents.length;j++)
                    if (state.contents[j].isEmpty()) { dest=j; break; }
            }
            if (dest<0) throw new IllegalArgumentException("请为取回的计数物品腾出背包空位");
            state=new Slots(state);
            state.move(i,dest,old.getCount());
            steps.add(state);
        }
        for (int i=0;i<target.size();i++) {
            ItemStack s=target.get(i);
            if (ItemStack.matches(s,state.contents[i])) continue;
            if (!state.contents[i].isEmpty() || s.isEmpty()) throw new IllegalArgumentException("规划冲突");
            state=new Slots(state);
            state.move(state.stage(s),i,s.getCount());
            steps.add(state);
        }
        if (state.total()!=goal) throw new IllegalArgumentException("比较器目标校验失败");
        return steps;
    }
}
