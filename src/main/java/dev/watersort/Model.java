package dev.watersort;

import com.google.gson.JsonElement;
import java.util.*;

final class Model {
    enum Kind {
        LANE("水道"), GROUP("组"), SLOT("个");
        final String name;
        Kind(String name) { this.name = name; }
    }

    record Point(int x, int y, int z) {
        Point add(Point step, int n) { return new Point(x+step.x*n, y+step.y*n, z+step.z*n); }
        Point minus(Point p) { return new Point(x-p.x, y-p.y, z-p.z); }
        @Override public String toString() { return x+" "+y+" "+z; }
    }

    record Line(Point start, Point end) {
        int size() {
            Point d = end.minus(start);
            if (d.y != 0 || d.x != 0 && d.z != 0) throw new IllegalArgumentException("两端必须在同一条水平 X 或 Z 轴线上");
            long length = 1L + Math.abs((long)d.x) + Math.abs((long)d.z);
            if (length > 1000) throw new IllegalArgumentException("单条水道最多 1000 格");
            return (int)length;
        }
        Point at(int index) {
            Point d = end.minus(start);
            return start.add(new Point(Integer.signum(d.x),0,Integer.signum(d.z)), index);
        }
    }

    record Box(Point first, Point second) {
        boolean contains(Point p) { return first.equals(p) || p.equals(second); }
        boolean overlaps(Box b) { return contains(b.first) || b.second != null && contains(b.second); }
        int slots() { return second == null ? 27 : 54; }
        @Override public String toString() { return first + (second == null ? "" : " 双"); }
    }

    // Frames, cushions and coral above waterlogged supports have no placeholder block ID.
    record Sample(String blockId, JsonElement item, int limit, String issue) {}
    static final class Lane {
        boolean right;
        int number;
        Line line;
        List<Sample> raw;
        Lane(boolean right, int n, Line line) {
            this.right=right;
            number=n;
            this.line=line;
            raw=new ArrayList<>(Collections.nCopies(line.size(), null));
        }
        String label() { return side(right)+number+" 道"; }
        boolean ready() { return !raw.contains(null); }
    }
    record Entry(Lane lane, int index, Sample sample) {
        int group() { return index/10+1; }
        int slot() { return index%10+1; }
        String label() { return lane.label()+" · "+group()+" 组 "+slot()+" 个"; }
        Address address(Kind kind) {
            int n = switch (kind) { case LANE -> lane.number; case GROUP -> group(); case SLOT -> slot(); };
            return new Address(kind,n,sample.limit,false);
        }
        boolean paired() { return sample.limit==64; }
        Address laneBox(boolean second) { return new Address(Kind.LANE,lane.number,sample.limit,second); }
        List<Address> targets() {
            return paired() ? List.of(laneBox(false),laneBox(true),address(Kind.GROUP),address(Kind.SLOT))
                    : List.of(laneBox(false),address(Kind.GROUP),address(Kind.SLOT));
        }
        String key(Kind kind) { return address(kind).key(lane.right); }
        String destination(Kind kind) { return address(kind).label(lane.right); }
        String id() { return laneKey(lane.right,lane.number)+"/"+index; }
    }

    static String side(boolean right) { return right ? "右 " : "左 "; }
    static String laneKey(boolean right, int number) { return (right ? "R":"L")+number; }
    static String boxKey(boolean right, int limit, Kind kind, int n) {
        return side(right)+limit+" · "+kind.name+" "+n;
    }
    // One logical destination is a whole chest, even when it spans two blocks.
    record Address(Kind kind, int number, int limit, boolean second) {
        Address {
            if (second && (kind!=Kind.LANE || limit!=64))
                throw new IllegalArgumentException("仅 64 堆叠水道箱可以分箱");
        }
        String key(boolean right) {
            return boxKey(right,limit,kind,number)+(second?" B":"");
        }
        String label(boolean right) {
            if (kind==Kind.SLOT) return side(right)+limit+" · In"+number;
            return key(right)+(kind==Kind.LANE && limit==64 && !second ? " A" : "");
        }
        static Address parse(String key) {
            String[] parts=key.split(" ");
            if (parts.length<5) throw new IllegalArgumentException("无法读取箱位 "+key);
            for (Kind k:Kind.values()) if (k.name.equals(parts[3])) {
                var result=new Address(k,Integer.parseInt(parts[4]),Integer.parseInt(parts[1]),parts.length==6);
                if (result.key(key.startsWith("右")).equals(key)) return result;
            }
            throw new IllegalArgumentException("无法读取箱位 "+key);
        }
    }
    static List<Address> sequence(int laneCount,int groupCount) {
        return sequence(laneCount,groupCount,1);
    }
    static List<Address> sequence(int laneCount,int groupCount,int group16) {
        if (group16<1 || group16>groupCount) throw new IllegalArgumentException("16 组号不能超过组数");
        List<Address> list=new ArrayList<>();
        for (int i=1;i<=laneCount;i++) {
            list.add(new Address(Kind.LANE,i,64,false));
            list.add(new Address(Kind.LANE,i,64,true));
            list.add(new Address(Kind.LANE,i,16,false));
        }
        for (Kind k:List.of(Kind.GROUP,Kind.SLOT)) {
            for (int i=1;i<=(k==Kind.GROUP?groupCount:10);i++) {
                list.add(new Address(k,i,64,false));
                if (k==Kind.SLOT || i==group16) list.add(new Address(k,i,16,false));
            }
        }
        return List.copyOf(list);
    }
    static boolean placeholder(List<Sample> row, int i) {
        Sample current = row.get(i);
        if (current == null || current.blockId == null) return false;
        return sameBlock(current, row, i-1) || sameBlock(current, row, i+1);
    }
    private static boolean sameBlock(Sample s,List<Sample> row,int i) {
        return i>=0 && i<row.size() && row.get(i)!=null && s.blockId.equals(row.get(i).blockId);
    }

    Map<String,Lane> lanes = new LinkedHashMap<>();
    Map<String,Box> boxes = new LinkedHashMap<>();
    final transient Deque<Map<String,Box>> history=new ArrayDeque<>();
    Map<String,Integer> progress = new HashMap<>();
    int count64=3, count16=3, expected64=247, expected16=247;
    int expected(int limit) { return limit==16 ? expected16 : expected64; }
    boolean highlight=true, hidden=false, looseOrder=false;
    int count(int limit) { return limit==16 ? count16 : count64; }
    List<Entry> entries() {
        List<Entry> out=new ArrayList<>();
        lanes.values().stream().filter(Lane::ready)
                .sorted(Comparator.comparing((Lane l)->l.right).thenComparingInt(l->l.number))
                .forEach(l->{
                    for (int i=0;i<l.raw.size();i++)
                        if (!placeholder(l.raw,i)) out.add(new Entry(l,i,l.raw.get(i)));
                });
        return out;
    }

    void bind(Map<String,Box> changes) {
        Map<String,Box> next=new LinkedHashMap<>(boxes);
        next.putAll(changes);
        replaceBoxes(next);
    }
    void replaceBoxes(Map<String,Box> next) {
        checkUnique(next);
        if (next.equals(boxes)) return;
        history.push(new LinkedHashMap<>(boxes));
        if (history.size()>128) history.removeLast();
        boxes=new LinkedHashMap<>(next);
        progress.clear();
    }
    void undo() {
        if (history.isEmpty()) throw new IllegalArgumentException("没有可撤销的绑定");
        boxes=history.pop();
        progress.clear();
    }
    void clearBoxes(Collection<String> keys) {
        var next=new LinkedHashMap<>(boxes);
        keys.forEach(next::remove);
        replaceBoxes(next);
    }
    void rotate(List<String> keys) {
        if (keys.size()<2 || new HashSet<>(keys).size()!=keys.size())
            throw new IllegalArgumentException("请选择至少两个不同箱位");
        var next=new LinkedHashMap<>(boxes);
        keys.forEach(next::remove);
        for (int i=0;i<keys.size();i++) {
            Box src=boxes.get(keys.get(i));
            if (src!=null) next.put(keys.get((i+1)%keys.size()),src);
        }
        replaceBoxes(next);
    }
    void retarget(String key,Box target) {
        for (var e:boxes.entrySet()) if (e.getValue().equals(target)) {
            if (!key.equals(e.getKey())) rotate(List.of(key,e.getKey()));
            return;
        }
        bind(Map.of(key,target));
    }
    void bindCheck() { checkUnique(boxes); }
    static void checkUnique(Map<String,Box> next) {
        Map<Point,String> taken = new HashMap<>();
        next.forEach((key,box)->{
            for (Point pos : box.second==null ? List.of(box.first) : List.of(box.first,box.second)) {
                String previous=taken.put(pos,key);
                if (previous!=null) throw new IllegalArgumentException("重复箱位："+previous+" / "+key);
            }
        });
    }
    enum Action { PUT, CORRECT, WARN }
    // Observations only belong to the current item. Closed chests cannot be read remotely.
    static final class LaneCheck {
        record Stock(int have, boolean fits, long time) {}
        enum Result { CHECK_A, CHECK_B, PUT_A, PUT_B, ALREADY_A, ALREADY_B, FULL, INVALID }
        private Stock a,b;
        static final long MAX_AGE=60_000;
        void observe(boolean second,int count,boolean fits,long now) {
            Stock value=new Stock(count,fits,now);
            if (second) b=value; else a=value;
        }
        Result decide(int goal,long now) {
            if (b==null || now-b.time>MAX_AGE) return Result.CHECK_B;
            if (a==null || now-a.time>MAX_AGE) return Result.CHECK_A;
            if (a.have>0 || b.have>0) {
                if (a.have==goal && b.have==0) return Result.ALREADY_A;
                if (b.have==goal && a.have==0) return Result.ALREADY_B;
                return Result.INVALID;
            }
            return a.fits ? Result.PUT_A : b.fits ? Result.PUT_B : Result.FULL;
        }
        String counts() { return "A 箱 "+a.have+" 个，B 箱 "+b.have+" 个"; }
    }
    static Action decide(int have,int target) {
        if (target<1 || target>64 || have<0) throw new IllegalArgumentException();
        if (have==0) return Action.PUT;
        return have==target ? Action.CORRECT : Action.WARN;
    }

    record Move(int slot,int take,int total) {}
    record Change(int shearsOut, int barriersOut, int barriersIn) {}
    static Change change(int shears, int barriers, int value) {
        if (value<1 || value>64 || shears<0 || barriers<0) throw new IllegalArgumentException("计数无效");
        if (barriers>=value) return new Change(0,value,0);
        if (shears==0) throw new IllegalArgumentException("占位物品不足，当前仅 "+barriers);
        return new Change(1,barriers,64+barriers-value);
    }
    static List<Move> plan(int[] inventory, int count) {
        List<Move> result=new ArrayList<>();
        for (int i=0;i<inventory.length && count>0;i++) {
            if (inventory[i]<=0) continue;
            int take=Math.min(inventory[i], count);
            result.add(new Move(i,take,inventory[i]));
            count-=take;
        }
        if (count!=0) throw new IllegalArgumentException("背包中同组件物品不足，还差 "+count+" 个");
        return result;
    }
}
