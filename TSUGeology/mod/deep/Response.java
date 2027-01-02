package tsu.geology.mod;

/** Shared Survey / game transfer function. Y=0 belongs to the upper interval. */
final class Response {
    enum Method { MAG, EM, GR, SEIS }
    enum Band { ALL, UPPER, LOWER }
    final Method method;
    final Band band;
    final int width,reach;
    private double sum,moment,weight;

    Response(Method method,Band band,int width){
        this.method=method;this.band=band;this.width=width;
        reach=method==Method.SEIS?3*width:(int)Math.ceil(3*Math.hypot(width*1.35,100));
    }
    void add(double x,double z,int bottom,int top,int surface,double area,DeepModel.Family family){
        double r=x*x+z*z;
        if(r>reach*reach)return;
        int lo=band==Band.UPPER?Math.max(0,bottom):bottom;
        int hi=band==Band.LOWER?Math.min(-1,top):top;
        if(hi<lo)return;
        double d=Math.max(0,surface-(lo+hi)*.5),w=width;
        double variance=switch(method){
            case MAG->w*w+.32*d*d;
            case EM->.64*w*w+.16*d*d;
            case GR->1.7*w*w+.56*d*d;
            case SEIS->w*w;
        };
        double q=r/variance;if(q>9)return;
        double k=Math.exp(-q*.5)/(2*Math.PI*variance);
        if(method==Method.SEIS){
            double v=k*64;weight+=v;moment+=v*Math.max(0,surface-hi);sum+=v*2;
        }else{
            double decay=switch(method){
                case MAG->(1-q*.22)/Math.pow(1+d/80,2);
                case EM->Math.exp(-d/60);
                default->1/(1+d/120);
            };
            sum+=area*(hi-lo+1)*family.contrast(method.ordinal())*decay*k/5;
        }
    }
    double raw(){return sum;}
    double depth(){return weight>.12?moment/weight:Double.NaN;}
}
