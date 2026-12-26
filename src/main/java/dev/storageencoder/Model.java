package dev.storageencoder;

import com.google.gson.JsonElement;
import java.util.*;

final class Model {
    enum Kind {
        LANE("通道"), GROUP("组"), SLOT("个");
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
            if (length > 1000) throw new IllegalArgumentException("单条通道最多 1000 格");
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

    // Only a bare block can be a gap. A mounted exhibit retains its backing for its neighbours.
    record Sample(String blockId, JsonElement item, int limit, String issue, String supportId) {
        Sample(String blockId, JsonElement item, int limit, String issue) {
            this(blockId,item,limit,issue,null);
        }
        boolean sameReading(Sample other) {
            return other!=null && Objects.equals(blockId,other.blockId) && Objects.equals(item,other.item)
                    && limit==other.limit && Objects.equals(issue,other.issue);
        }
    }
    static final class Lane {
        boolean right;
        int number;
        Line line;
        List<Sample> raw;
        // Physical indices survive reversed numbering and swapping sides. Absent on legacy lanes.
        Map<Integer,Boolean> visibility;
        Lane(boolean right, int n, Line line) {
            this.right=right;
            number=n;
            this.line=line;
            raw=new ArrayList<>(Collections.nCopies(line.size(), null));
        }
        String label() { return side(right)+number+" 道"; }
        boolean ready() { return !raw.contains(null); }
        boolean hidden(int i) {
            if (i<0 || i>=raw.size() || raw.get(i)==null) return false;
            Boolean show=visibility==null ? null : visibility.get(i);
            return show==null ? placeholder(raw,i) : !show;
        }
        // Return whether the effective list changed. Learning a backing on upgrade alone
        // must not reset the lane's deposit progress.
        boolean replace(int i,Sample next) {
            boolean left=hidden(i-1),right=hidden(i+1);
            Sample old=raw.set(i,next);
            if (!next.sameReading(old)) {
                if (visibility!=null) visibility.remove(i);
                return true;
            }
            return left!=hidden(i-1) || right!=hidden(i+1);
        }
    }
    record Entry(Lane lane, int index, Sample sample,boolean reversed) {
        Entry(Lane lane,int index,Sample sample) { this(lane,index,sample,false); }
        int ordinalIndex() { return reversed?lane.raw.size()-1-index:index; }
        int group() { return ordinalIndex()/10+1; }
        int slot() { return ordinalIndex()%10+1; }
        String label() { return lane.label()+" · "+group()+" 组 "+slot()+" 个"; }
        int number(Kind kind) {
            return switch (kind) { case LANE -> lane.number; case GROUP -> group(); case SLOT -> slot(); };
        }
        Address address(Kind kind) { return new Address(kind,number(kind),sample.limit,false); }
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
    record Address(Kind kind, int number, int limit, int part) {
        Address {
            if (part<0 || part>25 || number<1 || limit!=16 && limit!=64)
                throw new IllegalArgumentException("箱位无效");
        }
        Address(Kind kind,int number,int limit,boolean second) { this(kind,number,limit,second?1:0); }
        Address at(int p) { return new Address(kind,number,limit,p); }
        String letter() { return letter(part); }
        static String letter(int p) { return Character.toString('A'+p); }
        String key(boolean right) {
            return boxKey(right,limit,kind,number)+(part==0?"":" "+letter());
        }
        String label(boolean right) {
            String stem=side(right)+limit+" · "+(kind==Kind.SLOT?"In":kind.name+" ")+number;
            return stem+" "+letter();
        }
        static Address parse(String key) {
            String[] parts=key.split(" ");
            if (parts.length<5) throw new IllegalArgumentException("无法读取箱位 "+key);
            for (Kind k:Kind.values()) if (k.name.equals(parts[3])) {
                int p=parts.length==6?parts[5].charAt(0)-'A':0;
                var result=new Address(k,Integer.parseInt(parts[4]),Integer.parseInt(parts[1]),p);
                if (result.key(key.startsWith("右")).equals(key)) return result;
            }
            throw new IllegalArgumentException("无法读取箱位 "+key);
        }
    }
    List<Address> series(Address address,boolean right) {
        int last=0;
        for (int i=25;i>last;i--) if (boxes.containsKey(address.at(i).key(right))) {last=i;break;}
        List<Address> out=new ArrayList<>();
        for (int i=0;i<=last;i++) out.add(address.at(i));
        return List.copyOf(out);
    }
    List<Address> targets(Entry e) {
        List<Address> out=new ArrayList<>();
        for (Kind kind:Kind.values()) out.addAll(series(e.address(kind),e.lane.right));
        return out;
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
        if (current == null || current.blockId == null || current.issue!=null) return false;
        return sameBlock(current, row, i-1) || sameBlock(current, row, i+1);
    }
    private static boolean sameBlock(Sample s,List<Sample> row,int i) {
        if (i<0 || i>=row.size()) return false;
        Sample neighbor=row.get(i);
        return neighbor!=null && (s.blockId.equals(neighbor.blockId) || s.blockId.equals(neighbor.supportId));
    }

    Map<String,Lane> lanes = new LinkedHashMap<>();
    Map<String,Box> boxes = new LinkedHashMap<>();
    final transient Deque<Map<String,Box>> history=new ArrayDeque<>();
    Map<String,Integer> progress = new HashMap<>();
    int count64=3, count16=3, expected64=247, expected16=247;
    Sample bulkFiller,unitFiller;
    boolean raise16,raise64,reverseNumbers;
    Set<Kind> reverseOrder=new HashSet<>();
    boolean raise(int limit) { return limit==16?raise16:raise64; }
    int expected(int limit) { return limit==16 ? expected16 : expected64; }
    boolean highlight=true, hidden=false, looseOrder=false;
    int count(int limit) { return limit==16 ? count16 : count64; }
    List<Entry> entries() { return entries(false); }
    List<Entry> entries(boolean includePartial) { return entries(includePartial,false); }
    List<Entry> hiddenEntries() { return entries(false,true); }
    void setVisible(Entry e,boolean show) {
        Lane lane=e.lane;
        if (lanes.get(laneKey(lane.right,lane.number))!=lane || !e.sample.equals(lane.raw.get(e.index)))
            throw new IllegalArgumentException("扫描结果已变化，请重新打开列表");
        if (lane.visibility==null) lane.visibility=new HashMap<>();
        lane.visibility.put(e.index,show);
        progress.remove(e.id());
    }
    private List<Entry> entries(boolean includePartial,boolean hiddenOnly) {
        List<Entry> out=new ArrayList<>();
        lanes.values().stream().filter(l->includePartial || l.ready())
                .sorted(Comparator.comparing((Lane l)->l.right).thenComparingInt(l->l.number))
                .forEach(l->{
                    for (int n=0;n<l.raw.size();n++) {
                        int i=reverseNumbers?l.raw.size()-1-n:n;
                        if (l.raw.get(i)!=null && l.hidden(i)==hiddenOnly) out.add(new Entry(l,i,l.raw.get(i),reverseNumbers));
                    }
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
    void swapLaneSides() {
        var next=new LinkedHashMap<String,Lane>();
        for (Lane lane:lanes.values()) {
            if (next.put(laneKey(!lane.right,lane.number),lane)!=null)
                throw new IllegalArgumentException("通道编号重复，未切边");
        }
        for (Lane lane:next.values()) lane.right=!lane.right;
        lanes=next;
        progress.clear();
    }
    void swapBoxSides(Collection<String> keys) {
        // Both halves of a selected pair identify the same address, including its A–Z part.
        var pairs=new LinkedHashSet<Address>();
        for (String key:keys) pairs.add(Address.parse(key));
        var next=new LinkedHashMap<>(boxes);
        for (Address address:pairs) {
            String left=address.key(false),right=address.key(true);
            Box a=next.remove(left),b=next.remove(right);
            if (a!=null) next.put(right,a);
            if (b!=null) next.put(left,b);
        }
        if (next.equals(boxes)) throw new IllegalArgumentException("所选箱位两侧都未绑定");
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
    static final class StockCheck {
        record Stock(int have, boolean fits, long time) {}
        enum Result { CHECK, PUT, ALREADY, FULL, INVALID }
        record Decision(Result action,int part) {}
        private final Map<Integer,Stock> stock=new TreeMap<>();
        static final long MAX_AGE=60_000;
        void observe(int part,int count,boolean fits,long now) {
            stock.put(part,new Stock(count,fits,now));
        }
        Decision decide(int boxes,int goal,long now) {
            int found=-1,space=-1;
            for (int p=boxes-1;p>=0;p--) {
                var s=stock.get(p);
                if (s==null || now-s.time>MAX_AGE) return new Decision(Result.CHECK,p);
            }
            for (int p=boxes-1;p>=0;p--) {
                var s=stock.get(p);
                if (s.have!=0) {
                    if (s.have!=goal || found!=-1) return new Decision(Result.INVALID,p);
                    found=p;
                }
                if (s.fits) space=p;
            }
            if (found!=-1) return new Decision(Result.ALREADY,found);
            return space!=-1 ? new Decision(Result.PUT,space) : new Decision(Result.FULL,0);
        }
        String counts() {
            StringJoiner msg=new StringJoiner("，");
            stock.forEach((p,s)->msg.add(Address.letter(p)+" 箱 "+s.have+" 个"));
            return msg.toString();
        }
    }
    static Action decide(int have,int target) {
        if (target<1 || target>64 || have<0) throw new IllegalArgumentException();
        if (have==0) return Action.PUT;
        return have==target ? Action.CORRECT : Action.WARN;
    }

    record Move(int slot,int take,int total) {}
    record Change(int bulkOut,int unitsOut,int unitsIn) {}
    static Change change(int bulk,int units,int value,int worth) {
        if (value<1 || value>64 || bulk<0 || units<0 || worth<1 || 64%worth!=0)
            throw new IllegalArgumentException("计数无效");
        if (units>=value) return new Change(0,value,0);
        int remove=(value-units+worth-1)/worth;
        if (bulk<remove) throw new IllegalArgumentException("占位物品不足，当前仅 "+(units+bulk*worth));
        return new Change(remove,units,units+remove*worth-value);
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
