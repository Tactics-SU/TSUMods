package su.tactics.tsupollution.observe.client;

import java.util.List;
import su.tactics.tsupollution.observe.Cloud;
import su.tactics.tsupollution.observe.Combustion;
import su.tactics.tsupollution.observe.CreateBurn;

public final class AirCheck {
    public static void main(String[] args) {
        var grid=new AirGrid();
        grid.accept(new Cloud("test",40,List.of(new Cloud.Cell(-1,0,40),new Cloud.Cell(0,0,80))));
        for(int i=0;i<=40;i++) {
            assert grid.sample(-8,8)==i && grid.sample(8,8)==2*i;
            assert grid.sample(0,8)==1.5*i && grid.sample(0,0)==.75*i;
            assert grid.sample(-24,8)==0;
            grid.tick();
        }
        assert Math.abs(grid.sample(-1e-6,8)-grid.sample(1e-6,8))<1e-5;
        grid.accept(new Cloud("test",80,List.of()));
        for(int i=40;i>=0;i--){assert grid.sample(-8,8)==i;grid.tick();}
        grid.clear();assert grid.sample(0,0)==0 && AirGrid.strength(0)==0;
        assert AirGrid.coverage(22)==.5 && AirGrid.strength(Float.MAX_VALUE)<=1;
        assert AirGrid.strength(5)*.76<.08 && AirGrid.strength(100)*.76>.4;
        assert AirGrid.strength(1000)-AirGrid.strength(100)>.3;
        for(int i=1;i<=10000;i++)assert AirGrid.strength(i)>AirGrid.strength(i-1);
        // This classpath deliberately excludes Iris. No linkage, no compensation.
        SmogContrast.refresh();SmogContrast.refresh();
        for(int i=0;i<=760;i++){
            float a=i/1000f;
            assert SmogContrast.opacity(a)==a && SmogContrast.opacity(a,false)==a;
            float corrected=SmogContrast.opacity(a,true);
            assert corrected>=a && corrected<=.98f;
            assert a<=.49f?corrected*.5f==a:corrected==.98f;
        }
        System.out.println("PASS smog: no Iris, unchanged OFF, compensated ON, ceiling, zero");
        assert !CreateBurn.consumed(true,1,0) && !CreateBurn.consumed(false,1,1);
        assert CreateBurn.consumed(false,64,63) && CreateBurn.consumed(false,1,0);
        assert CreateBurn.finiteFuel(1600,false) && !CreateBurn.finiteFuel(0,false);
        assert !CreateBurn.finiteFuel(51840000,true);
        assert Combustion.dose(1,1600,1.5)==4;
        assert Math.abs(10*Combustion.dose(100,20,.8)-Combustion.dose(1,20000,.8))<1e-10;
        System.out.println("PASS air XZ centres, negatives, boundary, 40 ticks, clear, strength, item debit, lava");
    }
}
