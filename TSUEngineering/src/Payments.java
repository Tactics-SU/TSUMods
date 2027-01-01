package su.tactics.engineering;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import su.tactics.engineering.api.PowerPayment;
import static su.tactics.engineering.api.PowerPayment.*;

/** Server thread, one ledger per dimension. Do not retain levels through their BEs. */
final class Payments {
    private record Receipt(WeakReference<Object> terminal, WeakReference<Object> input,
                           int price, PowerPayment result) {}
    private long tick;
    private final Map<BlockPos,Receipt> terminals=new HashMap<>();
    private final Map<BlockPos,Receipt> inputs=new HashMap<>();

    boolean conflict(long now,BlockPos anchor,Object terminal,BlockPos pos,Object input){
        if(now!=tick)return false;
        var previous=terminals.get(anchor);
        return previous!=inputs.get(pos) || previous!=null &&
            (!previous.terminal.refersTo(terminal) || !previous.input.refersTo(input));
    }

    PowerPayment charge(long now,BlockPos anchor,Object terminal,BlockPos pos,Object input,
                        int amount,int available,IntConsumer commit){
        if(now!=tick){
            terminals.clear();
            inputs.clear();
            tick=now;
        }
        if(conflict(now,anchor,terminal,pos,input))return CONFLICT;
        var previous=terminals.get(anchor);
        if(previous!=null)return previous.price==amount?previous.result:CONFLICT;
        var result=available>=amount?PAID:INSUFFICIENT;
        var receipt=new Receipt(new WeakReference<>(terminal),new WeakReference<>(input),amount,result);
        terminals.put(anchor.immutable(),receipt);
        inputs.put(pos.immutable(),receipt);
        // Commit updates the field before notifying the world. Synchronous callbacks
        // during setChanged must already see the receipt.
        if(result==PAID)commit.accept(available-amount);
        return result;
    }
}
