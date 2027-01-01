package tsu.geology.mod;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import static org.lwjgl.glfw.GLFW.*;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class QuarryScreen extends AbstractContainerScreen<QuarryMenu> {
    private record Key(int field,int x,int delta){}
    private static final Key[] keys={new Key(0,8,-4),new Key(0,70,4),new Key(1,96,-1),new Key(1,158,1),
        new Key(2,184,-8),new Key(2,205,-1),new Key(2,268,1),new Key(2,289,8)};
    private static final String[] states={"Готов / пауза","Выемка","Дно достигнуто","Жду чанк","Препятствие / запрет","Нет FE","Выход заполнен","Нет оператора","Проверь корпус","Механизм / хранилище","Жидкость","Неразрушимый блок","Нужен другой уровень / инструмент","Установи ротор или ковш","Износ: замени рабочий орган","Ошибка сохранения слоя","Разложи опоры","Проверь место над корпусом и опоры","Нет основания под опорой","Остались осыпи: Пуск — повтор"};
    private final EditBox[] fields=new EditBox[3];
    private static final String[] labels={"Верх R, м","Дно R, м","Нижняя отметка Y"};
    private boolean ready,auto=true,loading;
    private int focus=-1;
    private static final int GOLD=0xffffbe49,MINT=0xff77ffce,RED=0xffff8888;
    @SubscribeEvent public static void register(RegisterMenuScreensEvent e){e.register(QuarryMenu.TYPE.get(),QuarryScreen::new);}
    private QuarryScreen(QuarryMenu m,Inventory inv,Component name){super(m,inv,name);imageWidth=316;imageHeight=232;}
    int d(int i){return menu.data.get(i);}
    protected void init(){
        super.init();focus=-1;
        int[] xs={29,117,226};
        for(int i=0;i<3;i++){
            String prior=fields[i]==null?"":fields[i].getValue();
            EditBox box=new EditBox(font,leftPos+xs[i],topPos+32,40,16,Component.literal(labels[i]));
            box.setMaxLength(12);box.setFilter(v->v.matches("[-−]?[0-9]*"));box.setValue(prior);
            fields[i]=addRenderableWidget(box);
        }
        fields[0].setResponder(v->{if(!loading&&auto&&value(0)>=Pit.MIN&&value(0)<=Pit.MAX)set(1,value(0)/2);});
        fields[1].setResponder(v->{if(!loading)auto=false;});
        refresh();
    }
    private void set(int i,int v){loading=true;fields[i].setValue(Integer.toString(v));loading=false;}
    private int value(int i){return Pit.parse(fields[i].getValue());}
    private boolean editable(int i){return ready&&d(8)==0&&(i==2||d(10)==0);}
    private void refresh(){
        if(!ready&&d(1)>=Pit.MIN){
            ready=true;set(0,d(1));set(1,d(11));set(2,d(2));auto=d(11)==d(1)/2;
        }
        for(int i=0;i<3;i++)fields[i].setEditable(editable(i));
        if(focus>=0&&!editable(focus))select(-1);
    }
    protected void containerTick(){refresh();}
    private void select(int i){
        focus=i;setFocused(i<0?null:fields[i]);
        if(i>=0){var b=fields[i];b.moveCursorToEnd(false);b.setHighlightPos(0);}
    }
    private boolean valid(){return ready&&(Pit.valid(value(0),value(1),value(2),d(12),Math.min(d(3),d(12)))||d(3)<d(2)&&!changed());}
    private int number(int i){return (d(i)&65535)|(d(i+1)<<16);}
    private String progress(){
        int layers=d(12)-value(2)+1;
        var shape=new Pit.Shape(value(0),value(1),d(10)==0?layers:d(13));
        int total=shape.volume(layers),done=d(3)>d(12)?0:shape.volume(d(12)-d(3))+d(14);
        if(d(3)>d(12))return "Расчистка над чашей · в слое осталось: "+(Pit.area(value(0))-d(14));
        return "Проект: "+total+" м³   Осталось: "+(total-done)+"   Дно R"+shape.radius(layers-1);
    }
    private String obstacle(){
        int id=number(19);
        String what=id<0?"Запрет":net.minecraft.core.registries.BuiltInRegistries.BLOCK.byId(id).getName().getString();
        return number(15)+" / "+d(26)+" / "+number(17)+"   "+what;
    }
    private boolean changed(){return value(0)!=d(1)||value(1)!=d(11)||value(2)!=d(2);}
    private void send(int op){
        if(!ready||d(8)==0&&!valid()&&!(op==2&&!changed()))return;
        PacketDistributor.sendToServer(new QuarryMenu.Order(menu.containerId,op,value(0),value(1),value(2)));
        select(-1);
    }
    public boolean keyPressed(int key,int scan,int mods){
        if(focus<0)return super.keyPressed(key,scan,mods);
        switch(key){
            case GLFW_KEY_ENTER,GLFW_KEY_KP_ENTER->send(0);
            case GLFW_KEY_ESCAPE->{ready=false;select(-1);refresh();}
            case GLFW_KEY_TAB->{for(int k=1;k<=3;k++){int i=Math.floorMod(focus+(hasShiftDown()?-k:k),3);if(editable(i)){select(i);break;}}}
            default->fields[focus].keyPressed(key,scan,mods);
        }
        return true; // never send inventory/hotbar actions while editing
    }
    public boolean charTyped(char c,int mods){return focus<0?super.charTyped(c,mods):fields[focus].charTyped(c,mods);}
    public boolean mouseClicked(double x,double y,int key){
        if(key==0&&menu.getCarried().isEmpty()){
            for(int i=0;i<3;i++)if(editable(i)&&fields[i].isMouseOver(x,y)){
                if(focus!=i)select(i);else fields[i].mouseClicked(x,y,key);return true;
            }
            for(var k:keys)if(editable(k.field)&&isHovering(k.x,32,19,16,x,y)){
                int i=k.field,lo=i==0?4:i==1?2:-64,hi=i==0?32:i==1?value(0):Math.min(d(3),d(12));
                if(hi<lo||value(i)==Integer.MIN_VALUE)return true;
                set(i,Math.clamp((long)value(i)+k.delta,lo,hi));
                if(i==0&&(auto||value(1)>value(0)))set(1,auto?value(0)/2:value(0));
                if(i==1)auto=false;
                if(valid())send(0);return true;
            }
            if(d(23)!=0&&d(8)==0&&isHovering(8,84,94,16,x,y)){send(3);return true;}
            if(isHovering(d(23)==0?8:105,84,d(23)==0?144:47,16,x,y)){send(1);return true;}
            if(isHovering(158,84,150,16,x,y)){send(2);return true;}
        }
        select(-1);return super.mouseClicked(x,y,key);
    }
    protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.fill(leftPos,topPos,leftPos+imageWidth,topPos+imageHeight,0xff152535);g.fill(leftPos,topPos,leftPos+imageWidth,topPos+2,GOLD);
        for(var slot:menu.slots){int u=leftPos+slot.x,v=topPos+slot.y;
            g.fill(u-1,v-1,u+17,v+17,slot.index<18?0xffdc932f:slot.index==18?MINT:0xff506372);g.fill(u,v,u+16,v+16,0xff091620);}
    }
    private void button(GuiGraphics g,int mx,int my,int x,int y,int w,String label,boolean on){
        g.fill(x,y,x+w,y+16,!on?0xff24313f:isHovering(x,y,w,16,mx,my)?0xff367d79:0xff365263);
        g.drawCenteredString(font,label,x+w/2,y+4,on?-1:0xff7992a2);
    }
    protected void renderLabels(GuiGraphics g,int mx,int my){
        if(!ready)return;
        boolean ek=d(23)!=0;
        String label=d(0)==1&&d(3)>d(12)?"Расчистка":d(0)==1&&d(25)!=0?"Зачистка осыпей":ek&&d(0)==13?(d(23)==2?"Установи ротор":"Установи ковш"):states[d(0)];
        g.drawString(font,(d(23)==2?"РК-1":ek?"ЭК-1":"РКК-1")+"   /   "+label,8,6,GOLD);
        g.drawString(font,labels[0],8,20,MINT);g.drawString(font,labels[1],96,20,GOLD);g.drawString(font,labels[2],184,20,0xffcadeea);
        for(var k:keys)button(g,mx,my,k.x,32,19,(k.delta<0?"-":"+")+Math.abs(k.delta),editable(k.field));
        boolean ok=valid();
        boolean blocked=d(0)==4||d(0)>=9&&d(0)<=12;
        var stack=menu.slots.get(18).getItem();var head=WorkHead.of(stack);
        g.drawString(font,head==null?"Головка":head==WorkHead.ROTOR?"Ротор":"Ковш 3 м",8,105,MINT);
        g.drawString(font,"Выход",249,106,GOLD);
        g.drawString(font,"Порты:",249,153,-1);
        g.drawString(font,"сзади и",249,164,-1);
        g.drawString(font,"снизу",249,175,-1);
        g.drawString(font,"Вход FE",249,190,MINT);
        g.drawString(font,"Выход",249,202,GOLD);
        g.drawString(font,"предметов",249,213,GOLD);
        g.drawString(font,"Пропуск",249,120,GOLD);
        g.drawString(font,""+(1000*d(22)+d(21)),249,131,-1);
        if(head!=null){
            g.drawString(font,head==WorkHead.ROTOR?"Алмаз":"Железо",8,136,MINT);
            g.drawString(font,""+(stack.getMaxDamage()-stack.getDamageValue())+"/"+stack.getMaxDamage(),8,147,-1);
            g.drawString(font,head.fe+" FE/м³",8,158,-1);
            g.drawString(font,"Тиков/шаг",8,173,GOLD);
            g.drawString(font,"Грунт: "+head.soft,8,184,-1);
            g.drawString(font,"Скала: "+head.rock,8,195,-1);
        }
        String info=!ok?"Верх 4…32, дно 2…верх, Y -64…"+d(3):blocked?obstacle():ek&&d(10)==0?"Снимет блоки до Y"+Math.min(319,d(12)+1+Pit.CLEAR_ABOVE)+" в верхнем контуре":changed()?"Enter — применить; Esc — отменить":d(13)==0?"Старый профиль 0.17.0":d(10)!=0?"Радиусы зафиксированы":"Бирюзовый — верх, оранжевый — дно";
        g.drawString(font,font.plainSubstrByWidth(info,300),8,51,ok&&!blocked?GOLD:RED);
        int y=d(25)!=0?d(26):Math.max(d(2),d(3));
        g.drawString(font,"Слой Y "+y+" → Y "+d(2)+"    Добыто: "+(1000*d(5)+d(4))+"    "+(1000*d(7)+d(6))+" FE",8,62,MINT);
        if(ok)g.drawString(font,progress(),8,73,0xffcadeea);
        if(ek)button(g,mx,my,8,84,94,d(24)==0?"Разложить":"Сложить",d(8)==0);
        button(g,mx,my,ek?105:8,84,ek?47:144,d(8)!=0?"Пауза":"Пуск",ok||d(8)!=0);
        button(g,mx,my,158,84,150,d(9)!=0&&!changed()?"Скрыть контур":"Показать контур",ok||!changed());
    }
    public void render(GuiGraphics g,int x,int y,float p){super.render(g,x,y,p);renderTooltip(g,x,y);}
}
