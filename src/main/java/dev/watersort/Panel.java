package dev.watersort;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import static dev.watersort.Model.*;

final class Panel extends Screen {
    private final WaterSort mod;
    private final Model data;
    private final Point aimed;
    int left,top,w,h;
    boolean heldOnly,removing;
    final List<String> selected=new ArrayList<>();
    List<Consumer<GuiGraphicsExtractor>> layers=new ArrayList<>();
    static final int TEXT=0xffeef3f8, ACCENT=0xff7be6ca, MUTED=0xffb5c4d1, GOLD=0xffffcf84;

    Panel(WaterSort mod) {
        super(Component.literal("水道分箱"));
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
        label("水道分箱   /   "+data.lanes.size()+" 道   "+data.boxes.size()+" 箱",2,6,ACCENT);
        button(w-159,1,57,data.hidden?"显示辅助":"隐藏辅助",()->{mod.toggleUi(); refresh();});
        button(w-99,1,65,"停止任务",()->{mod.stop("已停止"); refresh();});
        button(w-31,1,30,"关",this::onClose);
        String[] tabs={"物品","水道","箱位","设置","改绑"};
        for (int i=0;i<tabs.length;i++) {
            int n=i;
            button(i*w/5,24,w/5-2,tabs[i],()->{mod.tab=n; removing=false; refresh();}).active=i!=mod.tab;
        }
        if (data.hidden) {
            label("辅助界面已隐藏，分箱和标记已暂停。",6,70,TEXT);
            label("点击右上角显示辅助，或在游戏中按 "+mod.toggle.getTranslatedKeyMessage().getString(),6,92,ACCENT);
            return;
        }
        switch (mod.tab) {
            case 0 -> items();
            case 1 -> lanes();
            case 2 -> boxes();
            case 3 -> settings();
            case 4 -> editBindings();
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
        List<Entry> rows=data.entries();
        if (heldOnly) rows.removeIf(e->held.isEmpty() || !ItemStack.isSameItemSameComponents(held,mod.world.stack(e.sample())));
        int perPage=(h-116)/23;
        int pages=Math.max(1,(rows.size()+perPage-1)/perPage);
        mod.page=Math.clamp(mod.page,0,pages-1);
        int base=mod.page*perPage;
        button(0,48,74,heldOnly?"显示全部":"仅看手持",()->{heldOnly=!heldOnly;mod.page=0;refresh();});
        button(77,48,68,"未完成",()->{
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
        label(rows.size()+" 项 · "+rows.stream().filter(e->mod.mask(e)==7).count()+" 已完成",152,53,MUTED);
        if (rows.isEmpty()) {
            label(heldOnly?"未找到手持物品":"暂无物品，请先在水道页标记起点和终点",6,84,TEXT);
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
            layers.add(g->{
                g.fill(left,top+y,left+w-56,top+y+21,current?0xff204a46:0xff25303b);
                if (!stack.isEmpty()) g.item(stack,left+3,top+y+2);
            });
            label(row.label(),23,y+6,color,101);
            String item=error!=null?error:stack.getHoverName().getString();
            label(item,125,y+6,color,w-237);
            label((row.sample().limit()==0?"—":row.sample().limit())+"  "+Integer.bitCount(bits)+"/3",w-108,y+6,
                    bits==7?ACCENT:MUTED);
            button(w-54,y+1,54,current?"进行中":bits==7?"复查":"分箱",()->{
                mod.begin(row);
                onClose();
            }).active=error==null && !current;
            layers.add(g->{
                if (mouseX>=left && mouseX<left+w-56 && mouseY>=top+y && mouseY<top+y+21) {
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
        label("水道",57,55,MUTED);
        EditBox num=field(88,50,38,mod.number,"水道号");
        button(130,49,47,"查看",()->{mod.number=read(num,1,1000);removing=false;refresh();});
        button(181,49,w-181,"连续标起点 / 终点",()->{
            mod.number=read(num,1,1000);
            mod.cancel(); mod.mode=WaterSort.Mode.LINES; onClose();
        });
        String id=laneKey(mod.right,mod.number);
        Lane lane=data.lanes.get(id);
        label(side(mod.right)+mod.number+" 道   "+(lane==null?"未定义":lane.line.start()+" → "+lane.line.end()),2,79,TEXT);
        label(lane==null?"沿水平 X 或 Z 轴，起点算第 1 个":
                "长度 "+lane.raw.size()+" 格 · 待扫描 "+Collections.frequency(lane.raw,null)+" 格",2,94,MUTED);
        button(0,111,w/3-2,"扫描附近",()->{
            mod.cancel();mod.scan(true);refresh();
        });
        button(w/3,111,w/3-2,"走动补扫",()->{
            if (data.lanes.isEmpty()) throw new IllegalArgumentException("请先定义水道");
            mod.cancel();mod.walking=true;onClose();
        });
        button(2*w/3,111,w/3-2,removing?"确定删除":"删除本条",()->{
            if (!removing) {removing=true;refresh();return;}
            mod.cancel();data.lanes.remove(id);data.progress.keySet().removeIf(k->k.startsWith(id+"/"));
            mod.save();removing=false;refresh();
        }).active=lane!=null;
        label(mod.coverage()+"   ·   扫描半径 32 格",2,143,ACCENT);
        label("连续标记时按 "+mod.mark.getTranslatedKeyMessage().getString()+" 依次记录两端，水道号自动递增",2,160,TEXT);
        label("展示框标背板，坐垫和珊瑚按下方基座编号。",2,177,MUTED);
        label("长水道请走动补扫。连续占位隐藏，原编号不变。",2,193,MUTED);
    }
    private void boxes() {
        sideButton();
        EditBox num=field(161,50,37,mod.boxNumber,"箱号");
        button(53,49,47,"×"+mod.limit,()->{
            mod.boxNumber=read(num,1,1000);mod.cancel();mod.limit=mod.limit==64?16:64;
            mod.second=false;removing=false;refresh();
        });
        button(103,49,54,mod.kind==Kind.SLOT?"In · 个":mod.kind.name,()->{
            mod.boxNumber=read(num,1,1000);mod.cancel();mod.kind=Kind.values()[(mod.kind.ordinal()+1)%3];
            mod.second=false;removing=false;refresh();
        });
        button(202,49,40,"查看",()->{mod.boxNumber=read(num,1,1000);removing=false;refresh();});
        Box box=data.boxes.get(mod.currentBox());
        button(245,49,w-245,removing?"确认":"解绑",()->{
            if (!removing) { removing=true;refresh();return; }
            mod.cancel(); data.clearBoxes(List.of(mod.currentBox()));
            mod.save();removing=false;refresh();
        }).active=box!=null;
        label(mod.currentLabel()+"   "+(box==null?"未绑定":box),2,78,ACCENT,w-(mod.splitLane()?86:2));
        if (mod.splitLane()) button(w-82,72,82,mod.second?"切至 A 箱":"切至 B 箱",()->{
            mod.boxNumber=read(num,1,1000);mod.cancel();mod.second=!mod.second;removing=false;refresh();
        });
        button(0,96,w/2-2,"连续标箱 · "+mod.mark.getTranslatedKeyMessage().getString(),()->{
            mod.boxNumber=read(num,1,1000);
            mod.cancel(); mod.mode=WaterSort.Mode.BOXES; onClose();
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
        label("双箱步长按同一半计算",120,169,MUTED);
        label("水道",1,194,MUTED);
        EditBox lanes=field(28,190,28,5,"水道数");
        label("组数",63,194,MUTED);
        EditBox groups=field(91,190,28,10,"组数");
        var found=data.entries().stream().filter(e->e.lane().right==mod.right && e.sample().limit()==16)
                .map(Entry::group).distinct().toList();
        label("16 组号",124,194,MUTED);
        EditBox g16=field(167,190,28,found.size()==1?found.getFirst():1,"16 组号");
        button(201,189,w-201,w<365?"按序标箱":"按序标箱 · 道 → 组 → In",()->{
            var layout=sequence(read(lanes,1,100),read(groups,1,100),read(g16,1,100));
            mod.startOrder(layout);
            if (mod.mode==WaterSort.Mode.ORDERED) onClose();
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
        button(0,y,w/3-1,selected.size()>2?"按序轮换":"交换 / 移动",()->{
            data.rotate(selected);edited("已按选择顺序移动箱位");
        }).active=selected.size()>1;
        button(w/3,y,w/3-1,removing?"确认解绑所选":"批量解绑",()->{
            if (!removing) {removing=true;refresh();return;}
            data.clearBoxes(selected);edited("已解绑所选箱位");
        }).active=!selected.isEmpty();
        button(2*w/3,y,w-2*w/3,"改绑至准星箱",()->{
            data.retarget(selected.getFirst(),mod.world.chest(target()));edited("已更新准星箱绑定，原绑定如有则互换");
        }).active=selected.size()==1 && aimed!=null;
        if (h>260) {
            label("蓝色已绑定，灰色未绑定。悬停可查看坐标。",1,y+26,TEXT);
            label("选两个交换，选到空位可移动。多个按序轮换，末位回到首位。",1,y+42,MUTED);
        }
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
            mod.cancel();
            if (data.count64!=count64 || data.count16!=count16) data.progress.clear();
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
    @Override public void extractRenderState(GuiGraphicsExtractor g,int x,int y,float dt) {
        mouseX=x;mouseY=y;
        g.fill(left-6,top-4,left+w+6,top+h+4,0xf0131c26);
        g.fill(left-6,top-4,left+w+6,top-2,ACCENT);
        for (var layer:layers) layer.accept(g);
        String hint=mod.message.isEmpty()?"先定义水道和箱位，再选择物品分箱。":mod.message;
        if (mod.tab==4 && selected.isEmpty() && !data.hidden && !mod.message.contains("失败"))
            hint="蓝色已绑定，灰色为空。点两个编号即可交换或移动。";
        g.text(font,font.plainSubstrByWidth(hint,w-2),left+1,top+h-13,GOLD);
        super.extractRenderState(g,x,y,dt);
    }
}

