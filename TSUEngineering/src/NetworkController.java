package su.tactics.engineering.api;

/** Terminal BE only, not MachineController. Return the currently selected layout
 * without inspecting the network or loading chunks. Called on the server thread. */
public interface NetworkController {
    CenterLayout centerLayout();
}
