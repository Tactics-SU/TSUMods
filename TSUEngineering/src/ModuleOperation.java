package su.tactics.engineering.api;

/** One shaft request and the configuration used to price it. Only result.work() grants work. */
public record ModuleOperation(WorkResult result, ModuleSnapshot modules) {}
