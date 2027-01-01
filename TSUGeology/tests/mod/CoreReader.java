package consumer;
import tsu.geology.mod.api.CoreSample;

/** No dependency on mod internals or a live server. */
public final class CoreReader {
    public static int firstY(CoreSample sample,String resource){
        for(var i:sample.intervals())if(i.material().equals("+"+resource))return sample.collar().getY()-i.from();
        return Integer.MIN_VALUE;
    }
}
