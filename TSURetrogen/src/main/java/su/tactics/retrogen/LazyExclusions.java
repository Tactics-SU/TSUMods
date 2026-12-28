package su.tactics.retrogen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import java.util.regex.Pattern;

/** A command selects from the original approved set, never from terrain or live tickets. */
final class LazyExclusions {
    enum Kind { CHUNKS, REGIONS }
    private static final Pattern PAIR=Pattern.compile("([+-]?[0-9]+)\\s+([+-]?[0-9]+)");
    private static final Pattern REGION=Pattern.compile("r\\.([+-]?[0-9]+)\\.([+-]?[0-9]+)\\.mca");
    private static final int MAX_INPUT=32767;

    record Request(Kind kind, LongOpenHashSet selectors) {
        Counts count(OldIndex index, LongPredicate eligible, LongPredicate done, LongPredicate excluded) {
            int[] prior=new int[2];
            var added=new LongOpenHashSet();
            LongConsumer count=key->{
                if(!eligible.test(key)) return;
                if(done.test(key)) prior[0]++;
                else if(excluded.test(key)) prior[1]++;
                else added.add(key);
            };
            if(kind==Kind.CHUNKS) selectors.forEach(count);
            else index.forEach(key->{
                // Anvil region coordinates floor-divide chunk coordinates by 32 on both axes.
                if(selectors.contains(ChunkPos.asLong(((int)key)>>5,((int)(key>>>32))>>5))) count.accept(key);
            });
            return new Counts(prior[0],prior[1],added);
        }
    }
    record Counts(int alreadyDone,int alreadyExcluded,LongOpenHashSet added) {
        String describe() {
            return "matched="+(alreadyDone+alreadyExcluded+added.size())+" alreadyDone="+alreadyDone+
                    " alreadyExcluded="+alreadyExcluded+" newExcluded="+added.size();
        }
    }
    static Request parse(Kind kind,String input) {
        String format=kind==Kind.CHUNKS?"X Z, X Z (integer chunk coordinates)":"r.X.Z.mca r.X.Z.mca (region filenames, space-separated)";
        if(input.length()>MAX_INPUT) throw new IllegalArgumentException("Exclusion list is too long; expected "+format);
        String[] parts=kind==Kind.CHUNKS?input.split(",",-1):input.strip().split("\\s+");
        var keys=new LongOpenHashSet();
        for(int i=0;i<parts.length;i++) {
            String text=parts[i].strip(); var m=(kind==Kind.CHUNKS?PAIR:REGION).matcher(text);
            if(m.matches()) {
                try { keys.add(ChunkPos.asLong(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)))); continue; }
                catch(NumberFormatException ignored) { /* include the offending entry and the expected syntax */ }
            }
            String quoted=text.isEmpty()?"<empty>":"'"+(text.length()<=80?text:text.substring(0,77)+"...")+"'";
            throw new IllegalArgumentException("Invalid "+(kind==Kind.CHUNKS?"chunk pair ":"region ")+(i+1)+" "+quoted+"; expected "+format);
        }
        return new Request(kind,keys);
    }
    private LazyExclusions() {}
}
