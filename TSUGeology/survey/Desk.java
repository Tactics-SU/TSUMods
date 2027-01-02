package tsu.geology.mod;
import java.awt.*;
import java.util.*;
import javax.swing.*;
import static tsu.geology.mod.Physics.*;

final class Desk extends JPanel {
    double time;Runnable repeat;
    final JLabel info=new JLabel("Сначала запусти съёмку в точке");
    final Physics field;final Chart chart;final JPanel panel=new JPanel(new GridLayout(0,2,4,4));
    final JComboBox<Sheet> pages=new JComboBox<>(),compare=new JComboBox<>();
    final JComboBox<Method> method=new JComboBox<>(Method.values());
    final JComboBox<Band> band=new JComboBox<>(Band.values());
    final JComboBox<Scale> scale=new JComboBox<>(Scale.values());
    final JComboBox<Integer> grid=new JComboBox<>(new Integer[]{128,256,192,96,64});
    final JCheckBox local=new JCheckBox("Локально"),smooth=new JCheckBox("Интерполяция"),lines=new JCheckBox("Изолинии"),depth=new JCheckBox("SEIS: глубина"),delta=new JCheckBox("Разность A−B");
    final JSpinner width=number(96,8,192,8),gain=number(100,1,1000,25),radius=number(1536,64,1536,64);
    final JLabel pos=new JLabel(),status=new JLabel("Выбери станцию и метод");
    final JTextArea log=new JTextArea(6,30);
    static JSpinner number(int v,int min,int max,int step){return new JSpinner(new SpinnerNumberModel(v,min,max,step));}
    static int val(JSpinner a){return (Integer)a.getValue();}
    void row(String name,Component c){panel.add(new JLabel(name));panel.add(c);}
    JButton button(String name,Runnable r){var b=new JButton(name);b.addActionListener(e->r.run());return b;}
    void addSheet(Sheet s){s.number=pages.getItemCount()+1;pages.addItem(s);compare.addItem(s);pages.setSelectedItem(s);}
    Setup setup(){return new Setup((Method)method.getSelectedItem(),val(radius),(int)grid.getSelectedItem(),val(width),(Band)band.getSelectedItem(),val(gain)*.01,(Scale)scale.getSelectedItem());}
    void select(){
        chart.sheet=(Sheet)pages.getSelectedItem();var b=(Sheet)compare.getSelectedItem();chart.prior=null;
        if(delta.isSelected()&&b!=null&&chart.sheet!=null){
            if(chart.sheet.setup.equals(b.setup)&&chart.sheet.origin.equals(b.origin)&&chart.sheet.offset==b.offset)chart.prior=b;
            else {delta.setSelected(false);note("Несовместимые сетки или методики: показан A");}
        }
        chart.smooth=smooth.isSelected();chart.lines=lines.isSelected();
        boolean seis=chart.sheet!=null&&chart.sheet.setup.method()==Method.SEIS;
        depth.setEnabled(seis);chart.depth=seis&&depth.isSelected();
        if(chart.sheet!=null){var s=chart.sheet;var a=s.setup;
            info.setText("A: "+s+" · "+a.band()+" · σ"+a.width()+" · "+a.scale()+" ×"+a.gain());
        }
        chart.repaint();
    }
    void note(String s){log.append(s+"\n");log.setCaretPosition(log.getDocument().getLength());}
    Desk(Basin b){
        super(new BorderLayout(6,4));field=new Physics(b);chart=new Chart(b);add(chart);add(chart.readout,BorderLayout.SOUTH);
        var side=new JPanel(new BorderLayout(4,4));side.setPreferredSize(new Dimension(384,600));add(side,BorderLayout.EAST);
        var compact=new Dimension(160,24);pages.setPreferredSize(compact);compare.setPreferredSize(compact);
        var controls=new JPanel(new BorderLayout());controls.add(panel,BorderLayout.NORTH);var scroll=new JScrollPane(controls);scroll.getVerticalScrollBar().setUnitIncrement(32);side.add(scroll);
        log.setEditable(false);log.setLineWrap(true);log.setWrapStyleWord(true);side.add(new JScrollPane(log),BorderLayout.SOUTH);var head=new JPanel(new GridLayout(0,1));head.add(info);head.add(status);side.add(head,BorderLayout.NORTH);
        chart.changed=()->pos.setText("X "+chart.chosen.x()+" Z "+chart.chosen.z());chart.changed.run();
        panel.add(pos);panel.add(button("К базе",()->{chart.center=b.home;chart.span=3584;chart.repaint();}));
        row("Карта A",pages);row("Сравнить с B",compare);panel.add(delta);panel.add(button("A ⇄ B",()->{var a=pages.getSelectedItem();pages.setSelectedItem(compare.getSelectedItem());compare.setSelectedItem(a);}));
        panel.add(smooth);panel.add(lines);panel.add(depth);panel.add(local);
        row("Метод",method);row("Горизонт",band);row("Шаг, м",grid);row("Радиус, м",radius);row("Ширина, м",width);row("Чувствительность %",gain);row("Шкала",scale);
        local.addActionListener(e->{boolean l=local.isSelected();grid.setModel(new DefaultComboBoxModel<>(l?new Integer[]{16,32,8,64}:new Integer[]{128,192,256,96,64}));radius.setValue(l?256:1536);width.setValue(l?16:96);});
        for(var c:new AbstractButton[]{smooth,lines,depth,delta})c.addActionListener(e->select());
        pages.addActionListener(e->select());compare.addActionListener(e->select());
        if(b.imported)for(int plane=0;plane<2;plane++)for(int m=0;m<3;m++){
            var s=Sheet.legacy(b,m,plane);if(!s.samples.isEmpty())addSheet(s);
        }
        if(b.imported)pages.setSelectedIndex(2);
        note("ЛКМ — точка, ПКМ — центр, колесо — масштаб. Прокрути панель вниз для бурения. Карты и керны хранятся до выхода.");
        Station.install(this);
        Drilling.install(this);
        var r=number(64,8,384,8);var floor=number(0,-64,319,1);
        row("Выемка · R, м",r);row("До Y включительно",floor);
        panel.add(button("Вынуть в точке",()->{
            field.cuts.add(new Physics.Cut(chart.chosen,val(r),val(floor)));time++;
            note("Выемка #"+field.cuts.size()+" · прежние листы исторические. Начни новую съёмку с той же станции.");
        }));
        panel.add(button("Повторить A",()->{if(repeat!=null)repeat.run();}));
    }
}
