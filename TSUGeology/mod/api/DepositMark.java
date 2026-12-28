package tsu.geology.mod.api;

/** Planned Overworld center and nominal X/Z spans in blocks, not remaining reserves.
 * Resources are slash-separated, highest weight first. Immutable on either side. */
public record DepositMark(int x,int z,int width,int length,String resources,boolean quarry) {
    public String primary(){return resources.split("/",2)[0];}
}
