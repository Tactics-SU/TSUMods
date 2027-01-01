package su.tactics.tsupollution.observe.client;

import java.util.ArrayList;
import java.util.function.Consumer;
import static su.tactics.tsupollution.observe.AirDisplay.*;

/** Presets are views of the original four client keys, never a competing setting. */
record AirPrefs(boolean clouds, boolean haze, int limit, double intensity) {
    enum Mode { FULL, LIGHT, OFF }
    Mode mode(){return clouds ? Mode.FULL : haze ? Mode.LIGHT : Mode.OFF;}
    int budget(){return clouds && intensity>0 ? limit : 0;}
    AirPrefs next(){
        return switch(mode()){
            case FULL -> new AirPrefs(false,true,limit,intensity);
            case LIGHT -> new AirPrefs(false,false,limit,intensity);
            case OFF -> new AirPrefs(true,true,limit,intensity);
        };
    }
    static AirPrefs read(){return new AirPrefs(CLOUDS.get(),HAZE.get(),LIMIT.get(),INTENSITY.get());}
    void update(){
        CLOUDS.set(clouds); HAZE.set(haze); LIMIT.set(limit); INTENSITY.set(intensity);
    }
    static <T> void trim(ArrayList<T> active,int cap,Consumer<T> remove){
        while(active.size()>cap)remove.accept(active.removeLast());
    }
}
