package dev.watersort;

import java.util.*;
import java.util.function.Function;
import net.minecraft.world.item.*;
import static dev.watersort.Model.*;

/** Pure layout calculation. Never changes the menu or the supplied stacks. */
final class FillPlan {
    record Issue(ItemStack icon,String text) {}
    record Product(ItemStack stack,List<Entry> entries) {}
    final List<Product> products=new ArrayList<>();
    final List<Issue> problems=new ArrayList<>();
    final List<ItemStack> target=new ArrayList<>();
    final List<Entry> covered=new ArrayList<>();
    final ItemStack shears=new ItemStack(Items.SHEARS), barrier=new ItemStack(Items.BARRIER);
    final int count,goal,weight;
    int missing,markers;
    boolean needsA;
    final boolean strict;
    final Address address;

    FillPlan(Model data,Address addr,boolean right,Function<Sample,ItemStack> decode) {
        address=addr;
        strict=!data.looseOrder;
        count=data.count(addr.limit());
        goal=data.expected(addr.limit());
        weight=addr.limit()==16?4:1;
        if (goal<1 || goal>3456) error("比较器目标无效");
        int sources=0;
        for (Lane l:data.lanes.values()) {
            if (l.right!=right || addr.kind()==Kind.LANE && l.number!=addr.number()) continue;
            sources++;
            if (!l.ready()) error(l.label()+" 尚未扫完");
        }
        if (sources==0) error("没有对应的水道数据");
        for (String key:data.boxes.keySet()) {
            if (!key.startsWith(side(right))) continue;
            Address a=Address.parse(key);
            if (a.kind()==Kind.LANE && (addr.kind()!=Kind.LANE || a.number()==addr.number())
                    && !data.lanes.containsKey(laneKey(right,a.number()))) error(side(right)+a.number()+" 道未定义");
        }
        for (Entry e:data.entries()) {
            if (e.lane().right!=right || e.address(addr.kind()).number()!=addr.number()) continue;
            Sample s=e.sample();
            if (s.issue()!=null) { error(e.label()+" "+s.issue()); continue; }
            if (s.limit()!=addr.limit()) continue;
            ItemStack stack=decode.apply(s);
            if (stack.isEmpty() || stack.getMaxStackSize()!=addr.limit() || marker(stack)) {
                error(e.label()+" 物品无效或与计数物品冲突");
                continue;
            }
            int idx=find(stack);
            if (idx<0) {
                idx=products.size();
                products.add(new Product(stack.copyWithCount(count),new ArrayList<>()));
            }
            products.get(idx).entries.add(e);
        }
        if (products.isEmpty()) error("该箱没有对应展品，请检查编号、堆叠和扫描方向");
    }
    void error(String msg) { problems.add(new Issue(ItemStack.EMPTY,msg)); }
    boolean marker(ItemStack s) { return Slots.matches(s,shears) || Slots.matches(s,barrier); }
    int find(ItemStack s) {
        for (int i=0;i<products.size();i++) if (Slots.matches(products.get(i).stack,s)) return i;
        return -1;
    }
    int capacity(int size) {
        for (int n=size;n>=0;n--) {
            int rest=goal-n*count*weight;
            if (rest>=0 && n+(rest+63)/64<=size) return n;
        }
        return -1;
    }

    // A and B are in physical order regardless of which one the player opened first.
    void layout(List<ItemStack> a,List<ItemStack> b) {
        boolean pair=b!=null;
        int capA=capacity(a.size()), capB=pair?capacity(b.size()):0;
        if (capA<0 || capB<0) { error("目标超出箱子容量"); return; }
        int n=products.size();
        if (n>capA+capB) {
            int used=n*count*weight;
            error(used>goal*(pair?2:1) ? n+" 种折算 "+used+"，超过目标 "+goal*(pair?2:1)
                    : "含箱尾计数物品最多放 "+(capA+capB)+" 种，需要 "+n+" 种");
        }
        int[] owner=new int[n];
        int[] pos=new int[n];
        int[] used=new int[3];
        for (int box=1;box<=(pair?2:1);box++) {
            var items=box==1?a:b;
            for (int i=0;i<items.size();i++) {
                ItemStack s=items.get(i);
                if (s.isEmpty() || marker(s)) continue;
                String where=(pair?(box==1?"A":"B"):"")+"第"+(i+1)+"格 "+s.getHoverName().getString();
                int id=find(s);
                if (id<0) { problems.add(new Issue(s,where+" 不在清单或组件不符")); continue; }
                if (owner[id]!=0) {
                    problems.add(new Issue(s,where+" 重复，已在"+(pair?(owner[id]==1?"A":"B"):"")+"第"+(pos[id]+1)+"格"));
                    continue;
                }
                owner[id]=box;
                pos[id]=i;
                used[box]++;
                if (s.getCount()!=count) problems.add(new Issue(s,where+" 有 "+s.getCount()+" 个，应有 "+count+" 个"));
                if (strict) {
                    int want=id<capA?1:2, slot=id<capA?id:id-capA;
                    if (box!=want || slot!=i) problems.add(new Issue(s,where+" 应在"+(pair?(want==1?"A":"B"):"")+"第"+(slot+1)+"格"));
                }
            }
        }
        if (used[1]>capA || used[2]>capB) error("已有展品超出单箱容量或比较器目标");
        if (!problems.isEmpty()) return;
        int current=address.second()?2:1;
        List<ItemStack> here=current==1?a:b;
        target.addAll(Collections.nCopies(here.size(),ItemStack.EMPTY));
        for (int i=0;i<n;i++) {
            if (owner[i]!=current) continue;
            target.set(pos[i],products.get(i).stack);
            covered.addAll(products.get(i).entries);
        }
        int free=0;
        for (int i=0;i<n;i++) {
            if (owner[i]!=0) continue;
            int dest=strict ? (i<capA?1:2) : (used[1]<capA?1:2);
            used[dest]++;
            if (current==2 && dest==1) needsA=true;
            if (dest!=current) continue;
            while (!target.get(free).isEmpty()) free++;
            target.set(free,products.get(i).stack);
            covered.addAll(products.get(i).entries);
            missing++;
        }
        markers=goal-used[current]*count*weight;
        int left=markers;
        for (int i=target.size()-1;i>=0 && left>0;i--) {
            if (!target.get(i).isEmpty()) continue;
            int loose=left%64;
            target.set(i,loose==0?shears.copy():barrier.copyWithCount(loose));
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
