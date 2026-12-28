package su.tactics.retrogen;

import java.util.Locale;

/** Operator display only; independent of the per-plan --debug replacement audit. */
final class CommandMessages {
    static boolean verbose() { return Boolean.getBoolean("tsuretrogen.debug"); }

    static String progress(String state,String dimension,int done,int total,int excluded) {
        if(total==0) return "No job — "+dimension;
        double percent=done==total?100:Math.min(99.99,100.0*done/total);
        String label=switch(state) {
            case "active" -> "Running";
            case "paused" -> "Paused";
            case "complete" -> "Complete";
            default -> throw new IllegalArgumentException("Unknown job state: "+state);
        };
        return label+" — "+dimension+": "+done+" / "+total+" chunks processed"+(excluded==0
                ?" ("+String.format(Locale.ROOT,"%.2f%%",percent)+")"
                :"; excluded="+excluded+"; remaining="+(total-done-excluded));
    }

    static String compactStatus(String state,String dimension,int done,int total,int excluded,boolean recordedActive) {
        if(total==0) return progress(state,dimension,done,total,excluded);
        String summary=progress(state,dimension,done,total,excluded)+"; done="+done;
        if(excluded==0) summary+="; excluded=0; remaining="+(total-done);
        if(state.equals("paused") && recordedActive) summary+="; recorded=active (not durably paused; see statusDetailed)";
        return summary;
    }

    static String reason(Exception error) {
        if(verbose()) return error.toString();
        return error.getMessage()==null?error.getClass().getSimpleName():error.getMessage();
    }
    private CommandMessages() {}
}
