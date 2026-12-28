package su.tactics.tsupollution.observe.client;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;

/** Optional Iris V0. Resolve the API once, but not the pipeline: F7 changes it in-place. */
final class SmogContrast {
    private static Object iris;
    private static Method inUse;
    private static boolean resolved,active;

    static void refresh(){
        try {
            if(!resolved){
                resolved=true;
                var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                iris=api.getMethod("getInstance").invoke(null);
                inUse=api.getMethod("isShaderPackInUse");
            }
            active=inUse!=null && Boolean.TRUE.equals(inUse.invoke(iris));
        }catch(ClassNotFoundException absent){
            active=false;
        }catch(ReflectiveOperationException | LinkageError | RuntimeException incompatible){
            inUse=null;active=false;
            LogUtils.getLogger().warn("Iris API unavailable; using ordinary smog opacity",incompatible);
        }
    }

    static float opacity(float normal){return opacity(normal,active);}
    static float opacity(float normal,boolean shaders){
        // Complementary halves the alpha of dark smoke before the final 0.1 cutout.
        // Keep the original life envelope and leave the normal pipeline untouched.
        return shaders?Math.min(.98f,normal*2):normal;
    }
    private SmogContrast(){}
}
