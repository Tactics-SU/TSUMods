package tsu.geology.mod;

import java.util.*;
import static tsu.geology.mod.DeepModel.*;

/** Integration data only. Counts refer to 481 reference chunks, not recipes. */
final class Craftoria {
    private static final String MC="minecraft:",MI="modern_industrialization:",NC="nuclearcraft:",MEK="mekanism:";
    private static Mineral ore(String id,String ns,String name,int n,double m,double e,double g){
        String stone=ns+name+"_ore";
        String slate=ns.equals(NC)?name.equals("lithium")?null:ns+name+"_deepslate_ore":
            ns.equals("occultism:")?stone+"_deepslate":ns+"deepslate_"+name+"_ore";
        return new Mineral(id,stone,slate,n,m,e,g);
    }
    static final List<Mineral> minerals=List.of(
        ore("Fe",MC,"iron",40187,1,.12,.8),ore("Cu",MC,"copper",32074,.06,1,.55),
        ore("Coal",MC,"coal",68656,0,.02,-.65),ore("Lignite",MI,"lignite_coal",87878,0,.04,-.75),
        ore("Sn",MI,"tin",34387,.04,.10,.85),ore("Pb",MI,"lead",58854,.02,.75,1.15),
        ore("Zn","create:","zinc",28237,.04,.28,.58),ore("Ni",MI,"nickel",18167,.65,1.3,1.05),
        ore("Co",NC,"cobalt",9026,.35,.8,.9),ore("Bauxite",MI,"bauxite",43617,.16,.05,-.18),
        ore("Ag","occultism:","silver",23963,.03,.95,.8),ore("Sb",MI,"antimony",20106,.02,.42,.55),
        ore("W",MI,"tungsten",6689,.15,.08,1.1),ore("Os",MEK,"osmium",26513,.52,.35,1.2),
        ore("Fluorite",MEK,"fluorite",20074,0,.02,.32),ore("U",MI,"uranium",9072,.06,.16,.98),
        ore("Th",NC,"thorium",8735,.04,.06,.85),ore("Li",NC,"lithium",3667,.01,.04,-.25),
        ore("B",NC,"boron",9081,0,.03,-.32),ore("Mg",NC,"magnesium",8902,.01,.08,-.17),
        ore("Salt",MI,"salt",7711,0,.02,-.45),ore("Monazite",MI,"monazite",322,.08,.04,.68));
    private static Family family(int group,String name,int w,int h,int thickness,int fill,int cover,double slope,
                                 int shallow,int zero,int weight,String... mix){
        var parts=new ArrayList<Part>();
        for(String id:mix){
            Mineral m=minerals.stream().filter(v->v.name().equals(id)).findFirst().orElseThrow();
            parts.add(new Part(m,id.equals("Cu")?(group==0?9083:22991):m.abundance()));
        }
        return new Family(name,group,w,h,thickness,fill,cover,slope,shallow,zero,weight,List.copyOf(parts));
    }
    static final List<Family> families=List.of(
        family(0,"Железистая пачка",288,176,60,55,12,.12,70,22,4710,"Fe"),
        family(0,"Сульфиды",256,176,44,65,14,.12,50,30,5470,"Ni","Co","Cu"),
        family(0,"Ультраосновной массив",240,160,52,54,16,.12,45,35,4808,"Os"),
        family(1,"Лигнит",320,272,26,80,8,.035,95,5,9242,"Lignite"),
        family(1,"Уголь",320,272,24,80,9,.045,85,13,7790,"Coal"),
        family(1,"Кора выветривания",304,240,32,65,6,.03,100,0,5523,"Bauxite"),
        family(2,"Полиметаллы",288,208,60,60,14,.12,55,30,10106,"Pb","Zn","Ag"),
        family(2,"Порфир",320,304,68,15,18,.12,65,25,4562,"Cu"),
        family(2,"Грейзен",272,176,52,52,16,.12,55,30,6195,"Sn","W"),
        family(2,"Сурьмяные жилы",224,144,48,52,12,.12,60,30,4880,"Sb"),
        family(2,"Флюорит",240,160,36,65,15,.10,40,40,4316,"Fluorite"),
        family(3,"Редкие минералы",216,160,44,50,18,.12,30,40,4643,"U","Th","Monazite"),
        family(3,"Бораты",240,176,30,55,9,.04,100,0,3500,"B","Li"),
        family(3,"Эвапориты",240,176,32,64,10,.04,80,18,3686,"Mg","Salt"));
}
