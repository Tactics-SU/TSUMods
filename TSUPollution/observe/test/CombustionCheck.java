package su.tactics.tsupollution.observe;

import com.google.gson.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import su.tactics.tsupollution.api.PollutionAPI.Kind;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.Opcodes;

public final class CombustionCheck {
    static ResourceLocation id(String key){return ResourceLocation.parse(key);}
    public static void main(String[] args) throws Exception {
        var rules=new HashMap<ResourceLocation,JsonElement>();
        for(String name:List.of("coal","coal_block","charcoal","lava_bucket")) {
            try(var in=CombustionCheck.class.getResourceAsStream("/data/tsupollution/tsupollution/combustion/"+name+".json")) {
                rules.put(id(name),JsonParser.parseString(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));
            }
        }
        rules.put(id("tag"),JsonParser.parseString("{\"fuel\":\"#c:coals\",\"kind\":\"item\",\"factor\":0.7}"));
        rules.put(id("gas"),JsonParser.parseString("{\"fuel\":\"#example:gases\",\"kind\":\"gas\",\"ticks\":6}"));
        rules.put(id("boiler"),JsonParser.parseString("{\"machine\":\"#c:boilers\",\"adapter\":\"mi_boiler\",\"enabled\":false}"));
        var a=FuelRules.parse(rules);
        assert !a.enabled("mi_boiler",id("example:a"),t->true,true);
        assert a.lookup(Kind.GAS,id("example:gas"),t->t.equals(id("example:gases"))).ticks()==6;
        assert a.lookup(Kind.FLUID,id("example:gas"),t->true)==null;
        double k=a.lookup(Kind.ITEM,id("coal"),t->true).factor();assert k==1.5;
        assert a.lookup(Kind.ITEM,id("example:coal"),t->true).factor()==.7;
        for(int duration:new int[]{800,1600,3200}) {
            double sum=0;for(int i=0;i<duration;i++)sum+=Combustion.dose(1.0/duration,1600,k);
            assert Math.abs(sum-4)<1e-10;
        }
        rules.remove(id("coal"));assert FuelRules.parse(rules).lookup(Kind.ITEM,id("coal"),t->true).factor()==.7;
        rules.put(id("bad"),JsonParser.parseString("{\"fuel\":\"coal\",\"kind\":\"item\",\"ticks\":-1}"));
        try{FuelRules.parse(rules);throw new AssertionError();}catch(IllegalArgumentException expected){}
        String root="aztech/modern_industrialization/machines/";
        var node=new ClassNode();
        new org.objectweb.asm.ClassReader(root+"components/FuelBurningComponent").accept(node,0);
        var tick=node.methods.stream().filter(m->m.name.equals("tick")).findFirst().orElseThrow();
        var modes=new ArrayList<Integer>();int fluid=0;
        for(var ins:tick.instructions)if(ins instanceof MethodInsnNode m){
            if(m.name.equals("consumeFuel"))modes.add(m.getPrevious().getOpcode());
            if(m.name.equals("decrement")&&m.owner.endsWith("/ConfigurableFluidStack")&&m.desc.equals("(J)V"))fluid++;
        }
        assert modes.equals(List.of(Opcodes.ICONST_1,Opcodes.ICONST_0)) && fluid==1;
        System.out.println("PASS profiles, tag priority, reload parse, gas, full item dose, MI simulation/commit and fluid decrement");
    }
}
