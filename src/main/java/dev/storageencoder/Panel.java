package dev.storageencoder;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import static dev.storageencoder.Model.*;

final class Panel extends GuiCompat {
    private final StorageEncoder mod;
    private final Model data;
    private final Point aimed;
    int left,top,w,h;
    boolean heldOnly,showHidden,removing,parts,doubleLane=true;
    int otherPage;
    private enum Swap { LANES, BOXES, SELECTED }
    private Swap pendingSwap;
    int previewSize=54,thresholdLimit=16;
    final List<String> selected=new ArrayList<>();
    List<Consumer<GuiGraphicsExtractor>> layers=new ArrayList<>();
    static final int TEXT=0xffeef3f8, ACCENT=0xff7be6ca, MUTED=0xffb5c4d1, GOLD=0xffffcf84;

    Panel(StorageEncoder mod) {
        super(Component.literal("仓储编码"));
        this.mod=mod;
        data=mod.model();
        Point p=null;
        try { p=mod.world.aim(); } catch (IllegalArgumentException ignored) {}
        aimed=p;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override protected void init() {
        layers.clear();
        w=Math.min(width-20,424);
        h=Math.min(height-12,324);
        left=(width-w)/2;
        top=(height-h)/2;
        label("仓储编码   /   "+data.lanes.size()+" 道   "+data.boxes.size()+" 箱",2,6,ACCENT);
        button(w-159,1,57,data.hidden?"显示辅助":"隐藏辅助",()->{mod.toggleUi(); refresh();});
        button(w-99,1,65,"停止任务",()->{mod.stop("已停止"); refresh();});
        button(w-31,1,30,"关",this::onClose);
        if (pendingSwap!=null && !data.hidden) {
            confirmSwap();
            return;
        }
        pendingSwap=null;
        String[] tabs={"物品","通道","箱位","设置","改绑","方向","阈值","填充物"};
        for (int i=0;i<tabs.length;i++) {
            int n=i;
            button(i*w/tabs.length,24,w/tabs.length-2,tabs[i],()->{mod.tab=n; removing=parts=false; refresh();}).active=i!=mod.tab;
        }
        if (data.hidden) {
            label("辅助界面已隐藏，分箱和标记已暂停。",6,70,TEXT);
            label("点击右上角显示辅助，或在游戏中按 "+mod.toggle.getTranslatedKeyMessage().getString(),6,92,ACCENT);
            return;
        }
        switch (mod.tab) {
            case 0 -> items();
            case 1 -> lanes();
            case 2 -> { if (parts) parts(); else boxes(); }
            case 3 -> settings();
            case 4 -> editBindings();
            case 5 -> direction();
            case 6 -> thresholds();
            case 7 -> fillerSettings();
        }
    }
    private void refresh() { rebuildWidgets(); }
    private void label(String text,int x,int y,int color) { label(text,x,y,color,w-x-2); }
    private void label(String text,int x,int y,int color,int max) {
        layers.add(g->g.text(font,font.plainSubstrByWidth(text,max),left+x,top+y,color));
    }
    private Button button(int x,int y,int width,String title,Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(title),b->{
            try { action.run(); }
            catch (IllegalArgumentException e) { mod.message=e.getMessage(); }
        }).bounds(left+x,top+y,width,19).build());
    }
    private EditBox field(int x,int y,int width,int value,String name) {
        EditBox f=addRenderableWidget(new EditBox(font,left+x,top+y,width,17,Component.literal(name)));
        f.setMaxLength(5);
        f.setValue(""+value);
        return f;
    }
    private int read(EditBox field,int min,int max) {
        try {
            int n=Integer.parseInt(field.getValue());
            if (n>=min && n<=max) return n;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException(field.getMessage().getString()+" 需在 "+min+" 至 "+max+" 之间");
    }
    private Point target() {
        if (aimed==null) throw new IllegalArgumentException("先瞄准方块，再按打开面板键");
        return aimed;
    }

    private void items() {
        ItemStack held=mod.world.mc.player.getMainHandItem();
        List<Entry> rows=showHidden?data.hiddenEntries():data.entries();
        if (heldOnly) rows.removeIf(e->held.isEmpty() || !ItemStack.isSameItemSameComponents(held,mod.world.stack(e.sample())));
        int perPage=(h-116)/23;
        int pages=Math.max(1,(rows.size()+perPage-1)/perPage);
        mod.page=Math.clamp(mod.page,0,pages-1);
        int base=mod.page*perPage;
        button(0,48,63,heldOnly?"显示全部":"仅看手持",()->{heldOnly=!heldOnly;mod.page=otherPage=0;refresh();});
        button(66,48,66,showHidden?"返回物品":"已隐藏",()->{
            showHidden=!showHidden;
            int previous=mod.page;
            mod.page=otherPage;
            otherPage=previous;
            refresh();
        });
        if (!showHidden) button(135,48,54,"未完成",()->{
            for (int j=1;j<=rows.size();j++) {
                int i=(base+perPage-1+j)%rows.size();
                if (mod.mask(rows.get(i))!=7 && rows.get(i).sample().issue()==null) {
                    mod.page=i/perPage;
                    refresh();
                    return;
                }
            }
            mod.message="没有待处理物品";
        });
        if (showHidden) label("已隐藏 "+rows.size()+" 项 · 恢复后按原编号分箱",137,53,GOLD);
        else label(rows.size()+" 项 · "+rows.stream().filter(e->mod.mask(e)==7).count()+" 已完成",194,53,MUTED);
        if (rows.isEmpty()) {
            label(heldOnly?"未找到手持物品":showHidden?"暂无隐藏项":"暂无物品，请检查通道或已隐藏列表",6,84,TEXT);
            label(mod.coverage()+" · 整条扫完才会列出",6,103,MUTED);
        }
        for (int i=0;i<perPage && base+i<rows.size();i++) {
            Entry row=rows.get(base+i);
            ItemStack stack=mod.world.stack(row.sample());
            int y=71+i*23, bits=mod.mask(row);
            boolean current=mod.active!=null && mod.active.id().equals(row.id());
            String error=row.sample().issue();
            if (error==null && stack.isEmpty()) error="需重扫";
            int color=error!=null?GOLD:current?ACCENT:TEXT;
            int end=w-(showHidden?47:91);
            layers.add(g->{
                g.fill(left,top+y,left+end,top+y+21,current?0xff204a46:0xff25303b);
                if (!stack.isEmpty()) g.item(stack,left+3,top+y+2);
            });
            label(row.label(),23,y+6,color,101);
            String item=error!=null?error:stack.getHoverName().getString();
            label(item,125,y+6,color,end-179);
            if (showHidden) {
                boolean manual=row.lane().visibility!=null && Boolean.FALSE.equals(row.lane().visibility.get(row.index()));
                label(manual?"手动移除":"自动占位",end-46,y+6,manual?GOLD:MUTED);
            } else label((row.sample().limit()==0?"—":row.sample().limit())+"  "+Integer.bitCount(bits)+"/3",end-50,y+6,
                        bits==7?ACCENT:MUTED);
            if (!showHidden) button(end+2,y+1,42,current?"进行中":bits==7?"复查":"分箱",()->{
                mod.begin(row);
                onClose();
            }).active=error==null && !current;
            button(w-45,y+1,45,showHidden?"恢复":"移除",()->{
                data.setVisible(row,showHidden);
                mod.cancel();
                mod.message=row.label()+(showHidden?" 已恢复":" 已移除，可在“已隐藏”中恢复");
                mod.save();
                refresh();
            });
            layers.add(g->{
                if (mouseX>=left && mouseX<left+end && mouseY>=top+y && mouseY<top+y+21) {
                    String tip=(stack.isEmpty()?item:stack.getHoverName().getString())+" · "+row.lane().line.at(row.index())
                            +(row.sample().blockId()==null?"":" · "+row.sample().blockId());
                    g.setTooltipForNextFrame(font,Component.literal(tip),mouseX,mouseY);
                }
            });
        }
        button(0,h-41,59,"上一页",()->{mod.page--;refresh();}).active=mod.page>0;
        label((mod.page+1)+" / "+pages,66,h-35,MUTED);
        button(120,h-41,59,"下一页",()->{mod.page++;refresh();}).active=mod.page+1<pages;
        button(w-111,h-41,111,mod.auto?"自动确认 · 开":"自动确认 · 关",()->{mod.auto=!mod.auto;refresh();});
    }

    private void sideButton() {
        button(0,49,50,mod.right?"右侧":"左侧",()->{mod.cancel(); mod.right=!mod.right; removing=false;refresh();});
    }
    private void lanes() {
        sideButton();
        label("通道",57,55,MUTED);
        EditBox num=field(88,50,38,mod.number,"通道号");
        button(130,49,47,"查看",()->{mod.number=read(num,1,1000);removing=false;refresh();});
        button(181,49,w-181,"连续标起点 / 终点",()->{
            mod.number=read(num,1,1000);
            mod.cancel(); mod.mode=StorageEncoder.Mode.LINES; onClose();
        });
        String id=laneKey(mod.right,mod.number);
        Lane lane=data.lanes.get(id);
        label(side(mod.right)+mod.number+" 道   "+(lane==null?"未定义":lane.line.start()+" → "+lane.line.end()),2,79,TEXT);
        label(lane==null?"沿水平 X 或 Z 轴，起点算第 1 个":
                "长度 "+lane.raw.size()+" 格 · 待扫描 "+Collections.frequency(lane.raw,null)+" 格",2,94,MUTED);
        button(0,111,w/4-2,"扫描附近",()->{
            mod.cancel();mod.scan(true);refresh();
        });
        button(w/4,111,w/4-2,"走动补扫",()->{mod.startWalk(false);onClose();});
        button(w/2,111,w/4-2,"走动重扫",()->{mod.startWalk(true);onClose();});
        button(3*w/4,111,w/4-2,removing?"确定删除":"删除本条",()->{
            if (!removing) {removing=true;refresh();return;}
            mod.cancel();data.lanes.remove(id);data.progress.keySet().removeIf(k->k.startsWith(id+"/"));
            mod.save();removing=false;refresh();
        }).active=lane!=null;
        label(mod.coverage()+"   ·   扫描半径 32 格",2,143,ACCENT);
        label("连续标记时按 "+mod.mark.getTranslatedKeyMessage().getString()+" 依次记录两端，通道号自动递增",2,160,TEXT);
        label("壁挂展品标背板，坐垫和珊瑚标基座，悬挂牌和活板门标上方支撑。",2,177,MUTED);
        label("补扫只补空缺，重扫覆盖沿途旧记录。两者扫完自动停止。",2,193,MUTED);
    }
    private void boxes() {
        sideButton();
        EditBox num=field(161,50,37,mod.boxNumber,"箱号");
        button(53,49,47,"×"+mod.limit,()->{
            mod.boxNumber=read(num,1,1000);mod.cancel();mod.limit=mod.limit==64?16:64;
            mod.part=0;removing=false;refresh();
        });
        button(103,49,54,mod.kind==Kind.SLOT?"In · 个":mod.kind.name,()->{
            mod.boxNumber=read(num,1,1000);mod.cancel();mod.kind=Kind.values()[(mod.kind.ordinal()+1)%3];
            mod.part=0;removing=false;refresh();
        });
        button(202,49,40,"查看",()->{mod.boxNumber=read(num,1,1000);removing=false;refresh();});
        Box box=data.boxes.get(mod.currentBox());
        button(245,49,w-245,removing?"确认":"解绑",()->{
            if (!removing) { removing=true;refresh();return; }
            mod.cancel(); data.clearBoxes(List.of(mod.currentBox()));
            mod.save();removing=false;refresh();
        }).active=box!=null;
        label(mod.currentLabel()+"   "+(box==null?"未绑定":box),2,78,ACCENT,w-96);
        button(w-94,72,94,"选箱 / 加箱",()->{
            mod.boxNumber=read(num,1,1000);mod.cancel();parts=true;removing=false;refresh();
        });
        button(0,96,w/2-2,"连续标箱 · "+mod.mark.getTranslatedKeyMessage().getString(),()->{
            mod.boxNumber=read(num,1,1000);
            mod.cancel(); mod.mode=StorageEncoder.Mode.BOXES; onClose();
        });
        button(w/2,96,w/2,"绑定准星箱",()->{
            mod.boxNumber=read(num,1,1000);
            mod.cancel();mod.bindRow(target(),new Point(0,0,0),1);refresh();
        });
        label("批量绑定   /   准星位置 "+(aimed==null?"未选中":aimed),2,125,TEXT);
        label("步长 X",1,144,MUTED);label("Y",78,144,MUTED);label("Z",132,144,MUTED);label("箱数",189,144,MUTED);
        EditBox dx=field(38,140,34,1,"X"),dy=field(90,140,34,0,"Y"),dz=field(145,140,34,0,"Z"),
                count=field(216,140,38,10,"箱数");
        button(0,164,112,"从准星批量绑定",()->{
            mod.boxNumber=read(num,1,1000);
            mod.cancel();
            mod.bindRow(target(),new Point(read(dx,-256,256),read(dy,-256,256),read(dz,-256,256)),read(count,1,100));
            refresh();
        });
        button(118,164,w-118,doubleLane?"按序标记 · 每道 64 两箱":"按序标记 · 每道 64 一箱",()->{
            doubleLane=!doubleLane;refresh();
        });
        label("通道",1,194,MUTED);
        EditBox lanes=field(28,190,28,5,"通道数");
        label("组数",63,194,MUTED);
        EditBox groups=field(91,190,28,10,"组数");
        var found=data.entries().stream().filter(e->e.lane().right==mod.right && e.sample().limit()==16)
                .map(Entry::group).distinct().toList();
        label("16 组号",124,194,MUTED);
        EditBox g16=field(167,190,28,found.size()==1?found.getFirst():1,"16 组号");
        button(201,189,w-201,w<365?"按序标箱":"按序标箱 · 道 → 组 → In",()->{
            var layout=sequence(read(lanes,1,100),read(groups,1,100),read(g16,1,100));
            if (!doubleLane) layout=layout.stream().filter(a->a.part()==0).toList();
            mod.startOrder(layout);
            if (mod.mode==StorageEncoder.Mode.ORDERED) onClose();
        });
    }

    private void parts() {
        Address base=mod.address(mod.boxNumber).at(0);
        String title=base.label(mod.right);
        label(title.substring(0,title.length()-2)+"  /  选择分箱",1,52,ACCENT);
        button(w-57,47,57,"返回",()->{parts=false;refresh();});
        int first=0;
        while (first<26 && data.boxes.containsKey(base.at(first).key(mod.right))) first++;
        final int free=first;
        for (int i=0;i<26;i++) {
            Address a=base.at(i);
            Box b=data.boxes.get(a.key(mod.right));
            int col=i%9;
            Button pick=button(col*w/9,71+i/9*22,w/9-2,(b==null?"":"§b")+a.letter(),()->{
                mod.part=a.part();parts=false;removing=false;refresh();
            });
            pick.active=b!=null || i==first;
            pick.setTooltip(Tooltip.create(Component.literal(a.label(mod.right)+" · "+(b==null?"未绑定":b))));
        }
        label("蓝色已绑定。点击字母可查看、解绑或重新指定。",1,142,TEXT);
        label("仅使用手动绑定的箱子，查重后按 A → B → C 分配。",1,158,MUTED);
        if (free<26) button(0,178,w,aimed==null?"瞄准新箱后按 U，再进入此页":"将准星所指的箱子绑定为 "+Address.letter(free),()->{
            Address dest=base.at(free);
            if (data.boxes.containsKey(dest.key(mod.right))) throw new IllegalArgumentException("已有绑定");
            data.bind(Map.of(dest.key(mod.right),mod.world.chest(target())));
            mod.part=free;
            edited("已绑定 "+dest.label(mod.right));
        }).active=aimed!=null;
    }

    private void direction() {
        label("编号方向   /   影响所有通道的组号和 In 编号",1,52,ACCENT);
        button(0,68,117,data.reverseNumbers?"从终点开始编号":"从起点开始编号",()->{
            mod.cancel();
            data.reverseNumbers=!data.reverseNumbers;
            data.progress.clear();
            mod.page=0;
            mod.save();
            mod.message="编号已更新，原坐标与箱位不变";
            refresh();
        });
        label(data.reverseNumbers?"末格为 1 组 1 个":"首格为 1 组 1 个",124,73,TEXT);
        label("装箱顺序   /   仅影响各类箱子的清单先后",1,101,ACCENT);
        for (Kind k:Kind.values()) {
            int col=k.ordinal();
            String title=(k==Kind.SLOT?"In":k.name)+"箱 · "+(data.reverseOrder.contains(k)?"倒序":"正序");
            button(col*w/3,117,w/3-2,title,()->{
                mod.cancel();
                if (!data.reverseOrder.remove(k)) data.reverseOrder.add(k);
                data.progress.replaceAll((id,bits)->bits & ~(1<<k.ordinal()));
                mod.save();
                mod.message="已更新装箱顺序，现有箱内物品保持原位";
                refresh();
            });
        }
        label("正序按通道号、道内编号排列。倒序反转整份清单。",1,142,TEXT);
        var left=data.entries().stream().filter(e->!e.lane().right && e.sample().limit()==16).map(Entry::group).distinct().toList();
        var right=data.entries().stream().filter(e->e.lane().right && e.sample().limit()==16).map(Entry::group).distinct().toList();
        label("当前 16 堆叠组号    左 "+left+"    右 "+right,1,157,GOLD);
        button(0,175,w/2-2,"对调左右通道",()->askSwap(Swap.LANES)).active=!data.lanes.isEmpty();
        button(w/2,175,w-w/2,"对调左右箱位",()->askSwap(Swap.BOXES)).active=!data.boxes.isEmpty();
        if (h>=233) label("通道和箱位分别切边，保留编号方向和装箱顺序。",1,201,MUTED);
    }
    private void askSwap(Swap swap) {
        removing=false;
        pendingSwap=swap;
        refresh();
    }
    private void confirmSwap() {
        boolean lanes=pendingSwap==Swap.LANES;
        String scope=switch (pendingSwap) {
            case LANES -> "全部通道（"+data.lanes.size()+" 条）";
            case BOXES -> "全部箱位（"+data.boxes.size()+" 个绑定）";
            case SELECTED -> "所选箱位（"+selected.stream().map(Address::parse).distinct().count()+" 对）";
        };
        label("确认左右对调   /   "+scope,2,40,ACCENT);
        label(lanes?"左 1 道 ↔ 右 1 道，依此类推。箱位绑定不变。":
                "左右同类型、同编号、同分箱互换。通道不变。",2,63,TEXT);
        label(lanes?"保留端点和扫描结果。再对调一次即可换回。":
                "对侧为空时移到对侧。可在「改绑」页撤销。",2,81,TEXT);
        label("编号和装箱顺序不变，箱内物品不动。",2,103,MUTED);
        label("将停止任务、关闭自动填箱并清空核对进度。",2,122,GOLD);
        button(0,149,w/2-2,"取消",()->{pendingSwap=null;refresh();});
        button(w/2,149,w-w/2,"确认切边",()->{
            if (lanes) data.swapLaneSides();
            else data.swapBoxSides(pendingSwap==Swap.BOXES?data.boxes.keySet():selected);
            pendingSwap=null;
            mod.page=0;
            edited("已对调"+scope+"，请重新核对");
        });
    }

    private void thresholds() {
        button(0,47,98,previewSize==54?"大箱 · 54 格":"单箱 · 27 格",()->{
            previewSize=previewSize==54?27:54;refresh();
        });
        label("减 1 单位，比较器信号下降 1 级",104,52,ACCENT);
        label("点击阈值填入所选堆叠的目标，保存后生效",1,73,MUTED);
        button(0,89,67,"×"+thresholdLimit,()->{thresholdLimit=thresholdLimit==64?16:64;refresh();});
        EditBox custom=field(72,90,48,data.expected(thresholdLimit),"目标值");
        boolean[] raise={data.raise(thresholdLimit)};
        Button[] strategy=new Button[1];
        strategy[0]=button(126,89,w-126,raise[0]?"按需升档":"固定阈值",()->{
            raise[0]=!raise[0];
            strategy[0].setMessage(Component.literal(raise[0]?"按需升档":"固定阈值"));
        });
        int col=0;
        for (int t:Thresholds.values(previewSize)) {
            int x=(col%8)*w/8;
            Button b=button(x,111+(col/8)*21,w/8-2,""+t,()->custom.setValue(""+t));
            b.setTooltip(Tooltip.create(Component.literal("信号 "+Thresholds.signal(previewSize,t)+" → "+Thresholds.signal(previewSize,t-1))));
            col++;
        }
        button(0,156,83,"保存阈值",()->{
            int t=read(custom,1,previewSize*64);
            if (!raise[0] && !Thresholds.edge(previewSize,t))
                throw new IllegalArgumentException("减 1 不会降档，请选有效阈值或切换按需升档");
            mod.cancel();
            if (thresholdLimit==64) { data.expected64=t;data.raise64=raise[0]; }
            else { data.expected16=t;data.raise16=raise[0]; }
            data.progress.clear();
            mod.save();
            mod.message="已保存 ×"+thresholdLimit+" 目标 "+t+(raise[0]?"，按需升档":"，固定阈值");
            refresh();
        });
        layers.add(g->{
            try {
                int n=read(custom,1,previewSize*64);
                int max=Thresholds.capacity(previewSize,n,raise[0],data.count(thresholdLimit)*(thresholdLimit==16?4:1));
                String msg="信号 "+Thresholds.signal(previewSize,n)+" → "+Thresholds.signal(previewSize,n-1)
                        +(max<0?"  无效阈值":"  最多 "+max+" 种");
                g.text(font,msg,left+89,top+161,max<0?GOLD:ACCENT);
            } catch (IllegalArgumentException ex) { g.text(font,"检查输入",left+90,top+161,GOLD); }
            g.text(font,font.plainSubstrByWidth(raise[0]?"以输入值为下限，逐箱选择能容纳展品的最低有效档。":
                    "保持输入的阈值，超出容量时请手动加箱或升档。",w-3),left+1,top+188,MUTED);
        });
    }

    private void edited(String note) {
        mod.cancel();
        mod.message=note;
        mod.save();
        selected.clear();
        removing=false;
        refresh();
    }
    private void editBindings() {
        button(0,46,46,mod.right?"右侧":"左侧",()->{mod.cancel();mod.right=!mod.right;removing=false;refresh();});
        button(49,46,57,"取消选择",()->{selected.clear();removing=false;refresh();});
        button(109,46,46,"撤销",()->{data.undo();edited("已撤销上次绑定更改");}).active=!data.history.isEmpty();
        label("已选 "+selected.size(),161,51,ACCENT);
        button(w-90,46,90,"选中本侧绑定",()->{
            for (String key:data.boxes.keySet()) if (key.startsWith(side(mod.right)) && !selected.contains(key))
                selected.add(key);
            removing=false;refresh();
        });
        String[] titles={"道64 A","道64 B","道16","组64","组16","In64","In16"};
        int rowHeight=Math.min(23,(h-106)/7);
        for (int r=0;r<7;r++) {
            int y=67+r*rowHeight;
            label(titles[r],1,y+4,MUTED);
            int cols=r<3?5:10;
            for (int j=0;j<cols;j++) {
                var addr=new Address(r<3?Kind.LANE:r<5?Kind.GROUP:Kind.SLOT,j+1,r==2||r==4||r==6?16:64,r==1);
                String key=addr.key(mod.right);
                Box box=data.boxes.get(key);
                int idx=selected.indexOf(key);
                int x=42+(w-42)*j/cols,cell=42+(w-42)*(j+1)/cols-x-1;
                Button b=button(x,y,cell,idx>=0?"§e#"+(idx+1):(box==null?"§8":"§b")+(j+1),()->{
                    if (!selected.remove(key)) selected.add(key);
                    mod.message=addr.label(mod.right)+" · "+(box==null?"未绑定":box);
                    removing=false;
                    refresh();
                });
                b.setHeight(Math.min(rowHeight-1,19));
                b.setTooltip(Tooltip.create(Component.literal(addr.label(mod.right)+" · "+(box==null?"未绑定":box))));
            }
        }
        int y=67+7*rowHeight;
        button(0,y,w/4-1,selected.size()>2?"按序轮换":"交换 / 移动",()->{
            data.rotate(selected);edited("已按选择顺序移动箱位");
        }).active=selected.size()>1;
        button(w/4,y,w/4-1,"所选切边",()->askSwap(Swap.SELECTED)).active=!selected.isEmpty();
        button(w/2,y,w/4-1,removing?"确认解绑所选":"批量解绑",()->{
            if (!removing) {removing=true;refresh();return;}
            data.clearBoxes(selected);edited("已解绑所选箱位");
        }).active=!selected.isEmpty();
        button(3*w/4,y,w-3*w/4,"改绑至准星箱",()->{
            data.retarget(selected.getFirst(),mod.world.chest(target()));edited("已更新准星箱绑定，原绑定如有则互换");
        }).active=selected.size()==1 && aimed!=null;
        if (h>260) {
            label("蓝色已绑定，灰色未绑定。所选切边会与另一侧同号箱位互换。",1,y+26,TEXT);
            label("选两个交换，选到空位可移动。多个按序轮换，末位回到首位。",1,y+42,MUTED);
        }
    }
    private void fillerSettings() {
        var defaults=Fillers.defaults();
        var draft=new ItemStack[]{
                data.bulkFiller==null?defaults.bulk():mod.world.stack(data.bulkFiller),
                data.unitFiller==null?defaults.unit():mod.world.stack(data.unitFiller)};
        EditBox[] fields=new EditBox[2];
        for (int row=0;row<2;row++) {
            int r=row,y=48+row*50;
            label(row==0?"整组":"零头",2,y+5,ACCENT);
            var input=addRenderableWidget(new EditBox(font,left+2,top+y+21,w-83,18,Component.literal("物品 ID")));
            fields[r]=input;
            input.setMaxLength(256);
            input.setValue(draft[r].isEmpty()?"":Fillers.id(draft[r]));
            input.setResponder(value->{
                try { draft[r]=Fillers.byId(value); }
                catch (IllegalArgumentException invalid) { draft[r]=ItemStack.EMPTY; }
            });
            button(w-77,y+20,77,"读取主手",()->{
                var held=mod.world.mc.player.getMainHandItem();
                if (held.isEmpty()) throw new IllegalArgumentException("请先将填充物拿在主手");
                input.setValue(Fillers.id(held));
                draft[r]=held.copyWithCount(1);
                mod.message="已读取主手物品及组件，点击保存后生效";
            });
            layers.add(g->{
                ItemStack stack=draft[r];
                if (stack.isEmpty()) {
                    g.text(font,"请输入有效物品 ID 或读取主手",34+left,top+y+5,GOLD);
                    return;
                }
                g.item(stack,left+31,top+y);
                int limit=stack.getMaxStackSize();
                String name=stack.getHoverName().getString();
                String note=(r==0?"每组 "+limit+" 个":"上限 "+limit)+(stack.getComponentsPatch().isEmpty()?"":" · 含组件");
                g.text(font,font.plainSubstrByWidth(name,w-168),left+52,top+y+5,TEXT);
                g.text(font,note,left+w-111,top+y+5,MUTED);
            });
        }
        button(0,149,94,"保存填充物",()->{
            var chosen=new Fillers(draft[0],draft[1]);
            var bulk=mod.world.template(chosen.bulk());
            var unit=mod.world.template(chosen.unit());
            mod.cancel();
            data.bulkFiller=bulk;
            data.unitFiller=unit;
            data.progress.clear();
            mod.message="填充物已保存，已有箱内物品保持原位";
            mod.save();refresh();
        });
        button(99,149,96,"恢复默认",()->{
            fields[0].setValue(Fillers.id(defaults.bulk()));
            fields[1].setValue(Fillers.id(defaults.unit()));
            draft[0]=defaults.bulk();draft[1]=defaults.unit();
            mod.message="已选剪刀和屏障，点击保存后生效";
        });
        label("整组占满一格，零头需能堆叠 64 个。可用同一种物品。",2,177,MUTED);
        label("输入 ID 使用普通物品。主手读取保留名称和组件。",2,194,MUTED);
    }
    private void settings() {
        label("堆叠",2,52,MUTED);
        label("每箱",43,52,MUTED);
        label("整组 × 64 + 零头",87,52,MUTED);
        label("比较器目标",206,52,ACCENT);
        EditBox[] a=quantityRow(64,68), b=quantityRow(16,92);
        button(0,118,81,"保存数量",()->{
            int count64=read(a[0],1,64),count16=read(b[0],1,16);
            int sum64=expected(a),sum16=expected(b);
            if (!data.raise64 && !Thresholds.edge(27,sum64) && !Thresholds.edge(54,sum64) ||
                    !data.raise16 && !Thresholds.edge(27,sum16) && !Thresholds.edge(54,sum16))
                throw new IllegalArgumentException("减 1 不会降档，请在阈值页选择有效档位或启用按需升档");
            mod.cancel();
            if (data.count64!=count64 || data.count16!=count16 || data.expected16!=sum16 || data.expected64!=sum64)
                data.progress.clear();
            data.count64=count64;data.count16=count16;
            data.expected64=sum64;data.expected16=sum16;
            mod.message="已保存 · 64 堆叠 "+sum64+" / 16 堆叠 "+sum16;
            mod.save();refresh();
        });
        button(85,118,96,data.highlight?"高亮 · 开":"高亮 · 关",()->{
            data.highlight=!data.highlight;mod.save();refresh();
        });
        button(185,118,106,mod.auto?"自动确认 · 开":"自动确认 · 关",()->{mod.auto=!mod.auto;refresh();});
        button(0,143,125,mod.autoFill?"自动填箱 · 开":"自动填箱 · 关",()->{
            boolean enable=!mod.autoFill;
            mod.cancel();
            mod.autoFill=enable;
            refresh();
        });
        label("仅对已绑定、检查通过的箱生效",130,148,TEXT);
        button(0,166,125,data.looseOrder?"顺序 · 原位补缺":"顺序 · 严格检查",()->{
            mod.cancel();data.looseOrder=!data.looseOrder;mod.save();refresh();
        });
        label(data.looseOrder?"保留展品原位，依次补空格":"位置有误时只提示，不填箱",130,171,MUTED);
        label(mod.stopKey.getTranslatedKeyMessage().getString()+" 停止任务　"+mod.toggle.getTranslatedKeyMessage().getString()+" 显示或隐藏辅助",2,192,MUTED);
    }
    private EditBox[] quantityRow(int limit,int y) {
        int total=data.expected(limit);
        label("×"+limit,2,y+4,TEXT);
        label("×64 +",127,y+4,MUTED);
        EditBox[] f={field(40,y,35,data.count(limit),"每箱数量"),field(87,y,35,total/64,"整组"),
                field(159,y,35,total%64,"零头")};
        layers.add(g->{
            try {
                int sum=expected(f);
                g.text(font,"= "+sum,left+207,top+y+4,ACCENT);
            } catch (IllegalArgumentException ex) {
                g.text(font,"检查输入",left+207,top+y+4,GOLD);
            }
        });
        return f;
    }
    private int expected(EditBox[] f) {
        int sum=read(f[1],0,54)*64+read(f[2],0,63);
        if (sum<1 || sum>3456) throw new IllegalArgumentException("折算总数需为 1–3456");
        return sum;
    }

    int mouseX,mouseY;
    @Override void drawPanel(GuiGraphicsExtractor g,int x,int y) {
        mouseX=x;mouseY=y;
        g.fill(left-6,top-4,left+w+6,top+h+4,0xf0131c26);
        g.fill(left-6,top-4,left+w+6,top-2,ACCENT);
        for (var layer:layers) layer.accept(g);
        String hint=mod.message.isEmpty()?"先定义通道和箱位，再选择物品分箱。":mod.message;
        if (mod.tab==4 && selected.isEmpty() && !data.hidden && !mod.message.contains("失败"))
            hint="蓝色已绑定，灰色为空。点两个编号即可交换或移动。";
        g.text(font,font.plainSubstrByWidth(hint,w-2),left+1,top+h-13,GOLD);
    }
}
