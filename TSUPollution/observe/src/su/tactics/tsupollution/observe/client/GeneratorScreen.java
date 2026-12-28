package su.tactics.tsupollution.observe.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import su.tactics.tsupollution.observe.Generator;
import su.tactics.tsupollution.observe.GeneratorSettings;

public final class GeneratorScreen extends Screen {
    private static final String[] MODES={"Всегда выкл.","Всегда вкл.","Вкл. при высоком","Вкл. при низком"};
    private static final String[] COLORS={"Белый","Серый","Чёрный","Бурый"};
    private static final int[] RGB={0xffffff,0x888888,0x181818,0x815031};
    private static long lastTick=Long.MIN_VALUE;
    private static final int LIMIT=24;
    private static int particles;
    private static long demand, previousDemand;
    private final BlockPos pos;
    private int color,mode;
    private String power,smoke;
    private int x,y;
    private Button save;
    private GeneratorScreen(BlockPos pos,GeneratorSettings s) {
        super(Component.translatable("block.tsupollution.pollution_generator"));
        this.pos=pos.immutable(); color=s.color(); mode=s.mode();
        power=""+s.power(); smoke=""+s.smoke();
    }
    public static void open(BlockPos pos,GeneratorSettings s) { Minecraft.getInstance().setScreen(new GeneratorScreen(pos,s)); }
    @Override public boolean isPauseScreen() { return false; }
    private Button button(int dx,int dy,int w,String text,Button.OnPress action) {
        return addRenderableWidget(Button.builder(Component.literal(text),action).bounds(x+dx,y+dy,w,20).build());
    }
    private EditBox number(int dy,String label,String value,int max) {
        var box=new EditBox(font,x+136,y+dy,76,18,Component.literal(label));
        box.setMaxLength(5);
        box.setFilter(v->v.isEmpty() || (v.matches("[0-9]{1,5}") && Integer.parseInt(v)<=max));
        box.setValue(value);
        return addRenderableWidget(box);
    }
    private void validate() { save.active=!power.isEmpty() && !smoke.isEmpty(); }
    @Override protected void init() {
        x=width/2-110; y=height/2-94;
        var pe=number(26,"Мощность, ПЭ",power,GeneratorSettings.MAX);
        var density=number(76,"Дым, %",smoke,100);
        int left=4;
        for(int preset:new int[]{1,10,64,100,500,1000}) {
            button(left,49,34,""+preset,b->pe.setValue(""+preset)); left+=36;
        }
        button(76,101,140,COLORS[color],b->{color=(color+1)%COLORS.length;b.setMessage(Component.literal(COLORS[color]));});
        button(76,125,140,MODES[mode],b->{mode=(mode+1)%MODES.length;b.setMessage(Component.literal(MODES[mode]));});
        button(4,159,104,"Отмена",b->onClose());
        save=button(112,159,104,"Применить",b->{
            var settings=new GeneratorSettings(Integer.parseInt(power),Integer.parseInt(smoke),color,mode);
            PacketDistributor.sendToServer(new Generator.Configure(pos,settings)); onClose();
        });
        pe.setResponder(v->{power=v;validate();}); density.setResponder(v->{smoke=v;validate();}); validate();
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {
        super.renderBackground(g,mx,my,partial);
        g.fill(x-4,y-4,x+224,y+188,0xff252c32);
        g.drawCenteredString(font,title,x+110,y+6,0xffcc66);
        g.drawString(font,"Мощность, ПЭ",x+8,y+31,0xffffff);
        g.drawString(font,"Дым, %",x+8,y+81,0xffffff);
        g.drawString(font,"Цвет:",x+8,y+107,0xffffff);
        g.drawString(font,"Редстоун:",x+8,y+131,0xffffff);
    }
    public static void smoke(Level level,BlockPos pos,GeneratorSettings s) {
        var mc=Minecraft.getInstance();
        if(lastTick!=level.getGameTime()) {
            previousDemand=demand; demand=0; particles=0; lastTick=level.getGameTime();
        }
        if(!mc.gameRenderer.getMainCamera().getPosition().closerThan(pos.getCenter(),96))return;
        // Thin out a crowded scene before applying the hard cap, so late tickers get a turn too.
        demand+=s.smoke();
        var random=level.random;
        if(particles>=LIMIT || random.nextDouble()*Math.max(100.,previousDemand/(LIMIT*.75))>=s.smoke())return;
        int rgb=RGB[s.color()];
        var p=mc.particleEngine.createParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                pos.getX()+.5+random.nextGaussian()*.08,pos.getY()+1.03,pos.getZ()+.5+random.nextGaussian()*.08,
                random.nextGaussian()*.009,.07+random.nextDouble()*.045,random.nextGaussian()*.009);
        if(p!=null) {
            p.setColor((rgb>>16)/255f,((rgb>>8)&255)/255f,(rgb&255)/255f); particles++;
        }
    }
}
