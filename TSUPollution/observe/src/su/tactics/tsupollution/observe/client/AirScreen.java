package su.tactics.tsupollution.observe.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import su.tactics.tsupollution.observe.AirDisplay;

final class AirScreen extends Screen {
    private final Screen parent;
    private AirPrefs draft=AirPrefs.read();
    private Gauge limit,intensity;
    private Button haze,ecoButton,waterButton,plantsButton;
    private boolean eco=AirDisplay.ECO.get(),water=AirDisplay.WATER.get(),plants=AirDisplay.PLANTS.get();

    AirScreen(Screen parent){super(text("title"));this.parent=parent;}
    private static Component text(String key,Object... values){
        return Component.translatable("screen.tsupollution."+key,values);
    }
    private Component modeLabel(){return text(switch(draft.mode()){
        case FULL -> "full"; case LIGHT -> "light"; case OFF -> "off";
    });}
    private void refresh(){
        ecoButton.setMessage(text(eco?"eco_on":"eco_off"));
        waterButton.setMessage(text(water?"water_on":"water_off"));
        plantsButton.setMessage(text(plants?"plants_on":"plants_off"));
        waterButton.active=plantsButton.active=eco;
        haze.active=limit.active=draft.clouds();
        haze.setMessage(text(draft.haze()?"haze_on":"haze_off"));
        intensity.active=draft.mode()!=AirPrefs.Mode.OFF;
    }
    @Override protected void init(){
        int x=width/2-110,y=height/2-76;
        addRenderableWidget(Button.builder(modeLabel(),b->{
            draft=draft.next();b.setMessage(modeLabel());refresh();
        }).bounds(x,y,220,20).build());
        haze=addRenderableWidget(Button.builder(Component.empty(),b->{
            draft=new AirPrefs(true,!draft.haze(),draft.limit(),draft.intensity());refresh();
        }).bounds(x,y+24,220,20).build());
        limit=addRenderableWidget(new Gauge(x,y+48,true));
        intensity=addRenderableWidget(new Gauge(x,y+72,false));
        ecoButton=addRenderableWidget(Button.builder(Component.empty(),b->{eco=!eco;refresh();}).bounds(x,y+96,220,20).build());
        waterButton=addRenderableWidget(Button.builder(Component.empty(),b->{water=!water;refresh();}).bounds(x,y+120,107,20).build());
        plantsButton=addRenderableWidget(Button.builder(Component.empty(),b->{plants=!plants;refresh();}).bounds(x+113,y+120,107,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"),b->onClose()).bounds(x,y+146,107,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->{
            AirDisplay.ECO.set(eco);AirDisplay.WATER.set(water);AirDisplay.PLANTS.set(plants);
            draft.update(); AirDisplay.CONFIG.save(); Atmosphere.apply(draft); onClose();
        }).bounds(x+113,y+146,107,20).build());
        refresh();
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        super.render(g,mx,my,partial);
        g.drawCenteredString(font,title,width/2,height/2-94,0xffffff);
    }
    private final class Gauge extends AbstractSliderButton {
        private final boolean count;
        Gauge(int x,int y,boolean count){
            super(x,y,220,20,Component.empty(),count?draft.limit()/500.:draft.intensity()/2);
            this.count=count;updateMessage();
        }
        @Override protected void updateMessage(){
            setMessage(count?text("limit",Math.round(value*500)):text("intensity",Math.round(value*200)));
        }
        @Override protected void applyValue(){
            draft=new AirPrefs(draft.clouds(),draft.haze(),count?(int)Math.round(value*500):draft.limit(),
                    count?draft.intensity():Math.round(value*200)/100.);
        }
    }
}
