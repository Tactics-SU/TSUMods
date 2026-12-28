package dk.tracks;

import com.simibubi.create.content.trains.track.BezierConnection;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Optional;
import java.util.LinkedHashMap;
import java.util.Map;

/** One profile per span/drop. Always plan from the upper end so reversing
 * a connection cannot swap unequal transitions or change a rounding decision. */
public final class SmartGrade {
    public interface Metrics { void longTracks$apply(SmartGrade grade); }

    public interface Owner {
        SmartGrade longTracks$grade();
        void longTracks$enable(int version, GradeSettings settings);
    }

    public static SmartGrade of(BezierConnection curve) {
        return ((Owner) curve).longTracks$grade();
    }

    private record Key(int version,double span,int drop,GradeSettings settings, HorizontalTurn.Shape shape) {}
    private static final Map<Key, Optional<SmartGrade>> CACHE = java.util.Collections.synchronizedMap(
            new LinkedHashMap<>(256, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<Key, Optional<SmartGrade>> entry) {
                    return size() > 256;
                }
            });
    public final int drop, entrance, before, version;
    public final double span, exit, after;
    private final int first, last;
    public final GradeSettings settings;
    public final double grade, length;
    private final Ramp top, bottom;
    private final double straightScale;
    private final HorizontalTurn turn;

    public static SmartGrade plan(BezierConnection c, int version, GradeSettings settings) {
        if (c.smoothing != null) return null;
        Vec3 a=c.starts.getFirst(), b=c.starts.getSecond();
        Vec3 from=c.axes.getFirst(), to=c.axes.getSecond();
        double drop=Math.abs(a.y-b.y);
        if (version==4 && from.y==0 && to.y==0 && drop>=3 && drop==Math.rint(drop)
                && settings.valid() && settings.geometry().permits(c.bePositions.getFirst(),c.bePositions.getSecond())) {
            double cosine=-from.normalize().dot(to.normalize());
            if (Math.abs(cosine)<1e-6 || Math.abs(cosine-Math.sqrt(.5))<1e-6) {
                // Use the same Create handles even for asymmetric turns read backwards.
                var highFirst=a.y>b.y ? c : c.secondary();
                var shape=HorizontalTurn.shape(highFirst);
                if (shape==null) return null;
                var key=new Key(4,0,(int)drop,settings.modern().geometry(),shape);
                return CACHE.computeIfAbsent(key,k -> Optional.ofNullable(choose(k))).orElse(null);
            }
        }
        return plan(a,b,from,to,version,settings);
    }

    public static SmartGrade plan(Vec3 a, Vec3 b, Vec3 from, Vec3 to) {
        return plan(a,b,from,to,4,GradeSettings.DEFAULT);
    }

    public static SmartGrade plan(Vec3 a, Vec3 b, Vec3 from, Vec3 to, int version, GradeSettings settings) {
        if (version < 1 || version > 4 || !settings.valid()) return null;
        Vec3 delta = b.subtract(a);
        double run = delta.horizontalDistance(), rise = Math.abs(delta.y);
        boolean diagonal = delta.x != 0 && delta.z != 0;
        if (diagonal && (version != 4 || Math.abs(delta.x) != Math.abs(delta.z))) return null;
        // Create starts at the block edge (corner on a diagonal).
        double steps = diagonal ? Math.abs(delta.x) : run;
        double centersSquared = (diagonal ? 2 : 1)*(steps+1)*(steps+1);
        if ((version == 1 && run < 47) || run < 9 || run > 362 || rise < 3 || rise * 3 > run || centersSquared+rise*rise > 131072
                || steps != Math.rint(steps) || rise != Math.rint(rise)) return null;
        Vec3 axis = new Vec3(delta.x/run, 0, delta.z/run);
        if (!from.closerThan(axis, 1e-6) || !to.closerThan(axis.scale(-1), 1e-6)) return null;
        return CACHE.computeIfAbsent(new Key(version,run,(int)rise,version<3?GradeSettings.V2:version==4?settings.modern().geometry():settings.geometry(),null),
                k -> Optional.ofNullable(version == 1 ? legacy((int)run,(int)rise) : choose(k))).orElse(null);
    }

    private record Fit(int a, int b, int first, int last, double slope, double score) {}

    HorizontalTurn.Shape turnShape() { return turn==null ? null : turn.shape; }

    public int firstDrop() { return first; }
    public int lastDrop() { return last; }
    public int middleRun() { return (int)Math.round(span - entrance - exit); }
    public int middleDrop() { return drop - firstDrop() - lastDrop(); }

    public String ratio() {
        int divisor = gcd(middleDrop(),middleRun());
        return (middleDrop()/divisor)+":"+(middleRun()/divisor);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int r = a % b;
            a = b;
            b = r;
        }
        return a;
    }

    public double entryBend() { return top.width; }
    public double exitBend() { return bottom.width; }

    // y'' <= 1.5 * grade / width for symmetric smoothstep. This also
    // bounds geometric curvature, including the horizontal joins.
    public static double minimumBend(double grade) {
        return 1.5*GradeSettings.DEFAULT.radius()*grade;
    }

    private static SmartGrade choose(Key key) {
        // Fit integral tangent points, keeping the fractional XZ remainder
        // on the lower flat so neither the grade nor the radius changes.
        HorizontalTurn turn=key.shape==null ? null : new HorizontalTurn(key.shape);
        double span=turn==null ? key.span : turn.length();
        int d=(int)span, h=key.drop;
        if (d<9 || h*3>span) return null;
        GradeSettings s=key.settings;
        boolean modern=key.version==4;
        if(modern && s.preferred()!=0){
            int p=s.preferred()==GradeSettings.FIVE_IN_32?5:1;
            int q=p==5?32:s.preferred();
            // The tangent meets each horizontal at half the bend width.
            // Round that offset up to a whole block, then center the profile.
            int half=(3*s.radius()*p+4*q-1)/(4*q);
            int spare=d-h*q/p-2*half;
            if(h%p==0 && spare>=0 && h*q/p>2*half){
                int periods=(half+q-1)/q;
                // Short profiles only have integral points on the extended tangent.
                if(2*periods*p>=h)periods=0;
                int a=half+periods*q, y=periods*p;
                return new SmartGrade(span,h,new Fit(a,a,y,y,(double)p/q,0),4,s,spare,turn);
            }
        }
        boolean old=key.version==2;
        // Widths fit inside the span, hence grade <= 2h/d.
        double maxDeficit=old?36:Math.min(d*.5,Math.max(2*s.minBend(),Math.max(16,6.0*s.radius()*h/d)));
        Fit best = null;
        // A symmetric bend of width w rises by grade*w/2. For a control
        // point (a,y) on the tangent this gives w=2*(a-y/grade).
        // Enumerate integral control points, never snap the actual bend.
        for (int rise=1; rise<=h-2; rise++) {
            int sideRise = h-rise;
            int minRun = Math.max(1, (int)Math.ceil((d-maxDeficit)*rise/h));
            int maxRun = (d-(modern?0:s.minBend()))*rise/h;
            for (int run=minRun; run<=maxRun; run++) {
                double slope = (double)rise/run;
                double minWidth = Math.max(modern?0:s.minBend(),1.5*s.radius()*slope);
                double maxWidth = Math.max(16, old ? Math.min(36,2*minWidth) : 2*minWidth);
                double deficit = d - (double)h*run/rise;
                if (deficit < minWidth-1e-9 || deficit > maxWidth+1e-9 || slope>1) continue;
                int divisor = gcd(rise,run);
                int p = rise/divisor, q = run/divisor;
                double ideal = modern?minWidth:Math.max(2.5, (s.factor()*s.radius()/100.0)*slope);
                double base = 3*Math.log(q) + (p==1 ? 0 : 11+Math.log(p))
                        + Math.abs(deficit-ideal)*.65;
                if(!modern && s.preferred()!=0 && (p!=1 || q!=s.preferred())) base+=1000;
                if (best!=null && base >= best.score) continue;
                // Moving a join by one rational period leaves the bend
                // unchanged. Only the first usable pair can maximize run.
                if (sideRise > 2*(int)Math.ceil(maxWidth*slope/2)+2*p) continue;
                for (int y=1; y<sideRise; y++) {
                    int z = sideRise-y;
                    double u = (double)y*run/rise, v = (double)z*run/rise;
                    int sum = d-run;
                    // Widths are positive, fit inside their respective roads
                    // and their sum is fixed. Closest to equality wins.
                    int lo = (int)Math.ceil(Math.max(Math.max(u+minWidth/2,sum-v-maxWidth/2),
                            sum-2*v)-1e-9);
                    int hi = (int)Math.floor(Math.min(Math.min(u+maxWidth/2,sum-v-minWidth/2),
                            2*u)+1e-9);
                    if (lo>hi) continue;
                    int a = Math.clamp(Math.round(u+deficit/2),lo,hi);
                    int b = sum-a;
                    double imbalance = Math.abs((a-u)-(b-v))*2;
                    double score = base + .12*sum + .35*imbalance + .04*Math.abs(a-b);
                    if (best==null || score < best.score)
                        best = new Fit(a,b,y,z,slope,score);
                }
            }
        }
        if(best==null)return null;
        if(!modern)return new SmartGrade(d,h,best,key.version,s);
        double half=.75*s.radius()*best.slope;
        int a=(int)Math.ceil(best.first/best.slope+half-1e-9);
        int b=(int)Math.ceil(best.last/best.slope+half-1e-9);
        return new SmartGrade(span,h,new Fit(a,b,best.first,best.last,best.slope,0),4,s,best.a+best.b-a-b,turn);
    }

    // Saved 0.2.0 curves must retain their exact profile.
    private static SmartGrade legacy(int d, int h) {
        Fit best = null;
        // Enumerate integral joins. Bound the mean grade of each ramp so its
        // curvature never changes sign. Longer ramps soften steeper descents.
        int max = Math.min(d/3, Math.max(32,(int)Math.ceil(2.0*d/h)));
        double ideal = Math.max(13,Math.min(30, 42.0*h/d));
        for (int a=10; a<=max; a++) for (int b=a; b<=max; b++) {
            int run = d-a-b;
            if (run < d/3) continue;
            // Each ramp rises at most 60% of the central grade, which is <= 1.
            int limit = Math.min(h-2, (int)(.6*a*Math.min(1,(double)h/run)));
            for (int y=1; y<=limit; y++) {
                int lo = Math.max(1,(int)Math.ceil(.4*b*(h-y)/(run+.4*b)-1e-9));
                int hi = Math.min(h-y-1,(int)Math.floor(.6*b*(h-y)/(run+.6*b)+1e-9));
                for (int z=lo; z<=hi; z++) {
                    int rise = h-y-z;
                    double slope = (double)rise/run;
                    double r = y/(a*slope), s = z/(b*slope);
                    if (slope > 1 || Math.min(r,s)<.4-1e-9 || Math.max(r,s)>.6+1e-9) continue;
                    if (a < 28*slope || b < 28*slope) continue;
                    int divisor = gcd(run,rise);
                    int period = run/divisor;
                    // Prefer 1:N over more complex ratios when transitions are comparable.
                    double score = Math.abs(a-ideal)+Math.abs(b-ideal)+1.5*(b-a)
                            + 350*((r-.5)*(r-.5)+(s-.5)*(s-.5)) + 4*Math.log(period)
                            + (rise == divisor ? 0 : 14 + Math.log((double)rise/divisor));
                    if (best == null || score < best.score)
                        best = new Fit(a,b,y,z,slope,score);
                }
            }
        }
        return best == null ? null : new SmartGrade(d,h,best,1,GradeSettings.V2);
    }

    private SmartGrade(int d, int h, Fit fit, int version, GradeSettings settings) {
        this(d,h,fit,version,settings,0,null);
    }

    private SmartGrade(double d,int h,Fit fit,int version,GradeSettings settings,int spare,HorizontalTurn turn) {
        this.turn=turn;
        before=spare/2;
        after=spare-before+(d-Math.floor(d));
        this.settings=settings;
        this.version = version;
        first = fit.first;
        last = fit.last;
        span = d;
        drop = h;
        entrance = fit.a+before;
        exit = fit.b+after;
        grade = fit.slope;
        top = version==1 ? new Ramp(entrance,first,grade) : bend(fit.a,first,grade);
        bottom = version==1 ? new Ramp(exit,last,grade) : bend(fit.b,last,grade);
        straightScale = Math.hypot(1,grade);
        length = before+after+top.length + (d-before-after-top.width-bottom.width)*straightScale + bottom.length;
    }

    private static Ramp bend(int run, int rise, double grade) {
        double half = run-rise/grade;
        return new Ramp(2*half,half*grade,grade);
    }

    // t is fraction of travelled distance, not horizontal distance. Create's
    // train, sleeper iterator, pavement and ghost use the same mapping.
    public Vec3 sample(Vec3 a, Vec3 b, double t, boolean derivative) {
        boolean reverse = a.y < b.y;
        Vec3 high = reverse ? b : a, low = reverse ? a : b;
        double distance = length * (reverse ? 1-t : t);
        double x, y, slope;
        if(distance<before){
            x=distance; y=0; slope=0;
        } else if(length-distance<after){
            x=span-(length-distance); y=drop; slope=0;
        } else if (distance < before+top.length) {
            x = top.run(distance-before);
            y = top.height(x);
            slope = top.slope(x);
            x+=before;
        } else if (length-distance < after+bottom.length) {
            double u = bottom.run(length-distance-after);
            x = span-after-u;
            y = drop-bottom.height(u);
            slope = bottom.slope(u);
        } else {
            x = before+top.width + (distance-before-top.length)/straightScale;
            y = top.rise + grade*(x-before-top.width);
            slope = grade;
        }
        if (turn!=null) {
            double u=turn.parameter(x);
            if (!derivative) return high.add(turn.position(u)).add(0,-y,0);
            return turn.tangent(u).normalize().add(0,-slope,0).normalize().scale(reverse ? -length : length);
        }
        double dx = (low.x-high.x)/span, dz = (low.z-high.z)/span;
        if (derivative) return new Vec3(dx,-slope,dz).normalize().scale(reverse ? -length : length);
        return high.add(dx*x,-y,dz*x);
    }

    private static final class Ramp {
        final double width, rise, grade, bias, length;

        final double[] distances;

        Ramp(double width, double rise, double grade) {
            this.width = width;
            this.rise = rise;
            this.grade = grade;
            double mean = rise/(width*grade);
            bias = 30*(mean-.5);
            distances = new double[(int)Math.ceil(width*16)+1];
            double step = width/(distances.length-1);
            double previous = 0;
            for (int i=1; i<distances.length; i++) {
                double y = height(i*step);
                distances[i] = distances[i-1] + Math.hypot(step,y-previous);
                previous = y;
            }
            length = distances[distances.length-1];
        }

        // Integral of smoothstep plus a bounded bias. For |bias| <= 3,
        // slope is monotone and curvature is zero at both join points.
        double height(double x) {
            double u = x/width;
            return grade*width*u*u*u*(1-u/2 + bias*(1d/3-u/2+u*u/5));
        }

        double slope(double x) {
            double u = x/width;
            return grade*u*u*(3-2*u + bias*(1-u)*(1-u));
        }

        double run(double distance) {
            if (distance <= 0) return 0;
            if (distance >= length) return width;
            int index = Arrays.binarySearch(distances,distance);
            if (index >= 0) return index*width/(distances.length-1);
            int i = -index-2;
            return (i+(distance-distances[i])/(distances[i+1]-distances[i]))*width/(distances.length-1);
        }
    }
}
