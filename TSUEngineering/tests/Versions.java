import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;

// FML 4.0.45 uses a single space (not an empty string) for IModInfo.UNBOUNDED.
public class Versions {
    public static void main(String[] args) throws Exception {
        for (String id : new String[]{"6.0.10","0.3.1"}) {
            var v=new DefaultArtifactVersion(id);
            if (VersionRange.createFromVersionSpec("").containsVersion(v)
                    || !VersionRange.createFromVersionSpec(" ").containsVersion(v))
                throw new AssertionError(id);
        }
        var loader=VersionRange.createFromVersionSpec("[21.1.249,21.2)");
        for (var id : new String[]{"21.1.249","21.1.262","21.1.269"})
            if (!loader.containsVersion(new DefaultArtifactVersion(id))) throw new AssertionError(id);
        for(String floor : new String[]{"0.6.0","0.7.0","0.8.0"}) {
            var range=VersionRange.createFromVersionSpec("["+floor+",)");
            for(String id : new String[]{"0.0.9","0.1.0","0.2.0","0.3.0","0.3.1","0.4.0","0.5.0","0.6.0","0.7.0","0.8.0"})
                if(range.containsVersion(new DefaultArtifactVersion(id)) != (id.compareTo(floor)>=0))
                    throw new AssertionError(floor+" vs "+id);
        }
        System.out.println("Maven version checks PASS");
    }
}
