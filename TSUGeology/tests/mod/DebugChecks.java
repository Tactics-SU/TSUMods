package tsu.geology.mod;

public final class DebugChecks {
    public static void main(String[] args) {
        boolean enabled = System.getProperty("tsugeology.qaPlayer") != null;
        if (Survey.autoDebug("exampleoperator", true, true) != enabled
                || Survey.autoDebug("SomeoneElse", true, true)
                || Survey.autoDebug("ExampleOperator", false, true)
                || Survey.autoDebug("ExampleOperator", true, false)) throw new AssertionError();
        System.out.println("DebugChecks PASS: operator QA opt-in=" + enabled);
    }
}
