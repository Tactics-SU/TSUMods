package su.tactics.geocolonies;

public interface Desk {
    Project geoProject();
    void geoSet(Project project);
    String geoStatus();
    void geoStatus(String value);
    void geoSelect(int level);
}
