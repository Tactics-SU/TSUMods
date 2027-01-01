package tsu.geology.sim;

import java.awt.*;
import javax.swing.*;
import static tsu.geology.sim.IndustrialApp.*;
import static tsu.geology.sim.Drilling.*;

/** Session log. The section renderer receives only observations. */
final class DrillPanel extends JPanel {
    final IndustrialApp app;
    final Drilling rig;
    final JLabel position=new JLabel(),status=new JLabel(),cost=new JLabel();
    final JSpinner depth=new JSpinner(new SpinnerNumberModel(80,0,160,1));
    final JComboBox<Integer> speed=new JComboBox<>(new Integer[]{1,10,60});
    final JComboBox<Hole> wells=new JComboBox<>();
    final JTextArea text=new JTextArea();
    final JSlider zoom=new JSlider(2,10,2);
    final JCheckBox guess=new JCheckBox("Связать совпадения пунктиром (гипотеза)");
    final CoreSection section=new CoreSection();
    final Timer timer=new Timer(100,e->step());
    final JButton start=button("Пуск",this::toggle);
    DrillPanel(IndustrialApp app){
        super(new BorderLayout());this.app=app;rig=new Drilling(scene(app.world));speed.setSelectedItem(10);
        var header=new JPanel(new GridLayout(3,1));
        header.add(row(position,button("Установить здесь",this::place),new JLabel("До глубины, м"),depth,start,new JLabel("×"),speed,button("Зарядить",()->{rig.power=40000;refresh();})));
        header.add(status);header.add(cost);add(header,BorderLayout.NORTH);
        var journal=new JPanel(new BorderLayout());journal.setPreferredSize(new Dimension(315,0));
        wells.setPreferredSize(new Dimension(183,26));
        journal.add(row(wells,button("К устью",()->{var h=(Hole)wells.getSelectedItem();if(h!=null){app.field.walkTo(h.site.x(),h.site.z());place();}})),BorderLayout.NORTH);
        text.setEditable(false);text.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));journal.add(new JScrollPane(text));add(journal,BorderLayout.WEST);
        wells.addActionListener(e->details());
        add(new JScrollPane(section));
        zoom.addChangeListener(e->{section.zoom=zoom.getValue();section.resizeChart();});
        guess.addActionListener(e->{section.guess=guess.isSelected();section.repaint();});
        var foot=new JPanel(new GridLayout(2,1));foot.add(row(new JLabel("Y • масштаб"),zoom,guess));
        foot.add(new JLabel("  По порядку установки • между устьями — расстояние в плане. Штриховка — не обследовано. Точки между линиями неизвестны."));add(foot,BorderLayout.SOUTH);
        refresh();
    }
    void place(){
        var f=app.field;var h=rig.install(new Site(f.x,f.z));
        if(wells.getItemCount()<rig.holes.size())wells.addItem(h);
        wells.setSelectedItem(h);refresh();
    }
    void toggle(){
        if(rig.current.state==State.RUN)rig.pause();else rig.start((int)depth.getValue());
        refresh();if(rig.current.state==State.RUN)timer.start();
    }
    void step(){rig.advance((int)speed.getSelectedItem());refresh();}
    void leave(){timer.stop();rig.pause();}
    void refresh(){
        var f=app.field;position.setText("На поверхности: "+f.x+" / "+f.z);
        var h=rig.current;
        boolean here=h!=null&&h.site.equals(new Site(f.x,f.z));
        start.setEnabled(here&&h.state!=State.BOTTOM);
        if(h==null){status.setText("  Выбери точку на вкладке разведки и установи буровую. Переход на другую вкладку ставит её на паузу.");cost.setText("  Журнал живёт до перестройки модели или закрытия окна.");return;}
        boolean running=h.state==State.RUN;if(!running)timer.stop();start.setText(running?"Пауза":"Пуск");depth.setEnabled(!running);
        status.setText(here?"  Глубина от устья: "+(h.metres==0?"—":(h.metres-1)+" м")+"  •  пройдено блоков: "+h.metres+"  •  "+h.state.label+"  •  свободно штанг: "+(rig.rods-h.metres)+"  •  заряд: "+rig.power+" FE"
                :"  Установка осталась в "+h.site+". Нажми «Установить здесь» для переноса или выбери скважину и «К устью».");
        cost.setText("  Скважина: "+h.energy+" FE / "+h.ticks/10.0+" с   •   всего: "+rig.spent+" FE / "+rig.ticks/10.0+" с проходки   •   перестановок: "+rig.moves+"   •   смена вкладки = пауза");
        wells.repaint();details();section.data.clear();for(var hole:rig.holes.values())section.data.add(hole.snapshot(rig.ticks));section.resizeChart();
    }
    void details(){
        var h=(Hole)wells.getSelectedItem();if(h==null)return;
        var s=new StringBuilder("Устье "+h+"\n"+h.state.label+"\nГлубина     Абс. Y     Материал\n");
        for(var i:h.log)s.append(String.format("%3d…%-3d    %3d…%-3d   %s%n",i.from(),i.to(),i.top(),i.bottom(),i.block().label()));
        s.append("С "+h.metres+" м: "+(h.state==State.BOTTOM?"бедрок":"не обследовано")+"\n\nИстория остановок\n");
        for(var c:rig.history)if(c.well().equals(h.id))s.append(c.tick()/10.0+" с • "+c.metres()+" бл. • "+c.state().label+"\n");
        if(!text.getText().contentEquals(s)){text.setText(s.toString());text.setCaretPosition(0);}
        section.selected=h.site;section.repaint();
    }
}
