package tsu.geology.sim;

import tsu.geology.Geology;
import tsu.geology.Geology.Profile;
import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;
import static tsu.geology.sim.Atlas.*;

public final class Simulator extends JPanel {
    final JLabel status=new JLabel(" Наведи мышь на карту для просмотра колонки");
    final Atlas atlas=new Atlas(status);
    final JTextField seed=new JTextField();
    final JSpinner[] inputs=new JSpinner[6];
    final JLabel stats=new JLabel();
    final JButton apply=new JButton("Построить поле");
    final JSlider slider=new JSlider(Scene.LOW,Scene.HIGH,8);
    final JComboBox<String> mode=new JComboBox<>(new String[]{"Запасы","Слой Y","Поверхность"});
    static Profile load(String[] args) throws IOException {
        var props=new Properties();
        try (InputStream in=args.length==0 ? Simulator.class.getResourceAsStream("/profiles/standard.properties")
                : Files.newInputStream(Path.of(args[0]))) { props.load(in); }
        if (!String.valueOf(Geology.VERSION).equals(props.getProperty("version")))
            throw new IllegalArgumentException("Нужен профиль версии "+Geology.VERSION);
        return new Profile(Long.parseLong(props.getProperty("seed")),Integer.parseInt(props.getProperty("width")),
            Integer.parseInt(props.getProperty("length")),Integer.parseInt(props.getProperty("cover")),
            Integer.parseInt(props.getProperty("thickness")),Integer.parseInt(props.getProperty("density")),
            Integer.parseInt(props.getProperty("nickel")));
    }
    Simulator(Profile p) {
        super(new BorderLayout());
        JPanel sidebar=new JPanel(new BorderLayout(0,12));
        sidebar.setBorder(BorderFactory.createEmptyBorder(15,14,14,14));
        sidebar.setPreferredSize(new Dimension(259,570));
        JPanel form=new JPanel(new GridLayout(0,1,0,6));
        form.add(new JLabel("<html><b>TSUGEOLOGY</b>  /  Fe + Ni  ·  v1</html>"));
        seed.setText(Long.toString(p.seed()));form.add(seed);
        JButton random=new JButton("Случайный seed");
        random.addActionListener(e->{seed.setText(Long.toString(ThreadLocalRandom.current().nextLong())); apply.doClick();});
        form.add(random);
        String[] labels={"Ширина X","Длина Z","Покрытие, бл.","Мощность, бл.","Руда у поверхности, %","Никель в руде, %"};
        int[] values={p.width(),p.length(),p.cover(),p.thickness(),p.density(),p.nickel()};
        int[] min={8,8,0,1,0,0}, max={144,144,100,180,100,100};
        for (int i=0;i<6;i++) {
            var line=new JPanel(new BorderLayout());line.add(new JLabel(labels[i]));
            inputs[i]=new JSpinner(new SpinnerNumberModel(values[i],min[i],max[i],1));
            inputs[i].setPreferredSize(new Dimension(65,26));line.add(inputs[i],BorderLayout.EAST);form.add(line);
        }
        form.add(apply);apply.addActionListener(e->build());seed.addActionListener(e->apply.doClick());
        sidebar.add(form,BorderLayout.NORTH);sidebar.add(stats);
        sidebar.add(new JLabel("<html>Колесо — масштаб<br>ЛКМ — сдвиг карты<br>ПКМ — протяни линию A → B</html>"),BorderLayout.SOUTH);
        add(sidebar,BorderLayout.WEST);
        JPanel main=new JPanel(new BorderLayout());main.add(atlas);
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEFT,10,7));
        tools.add(mode);mode.addActionListener(e->{atlas.mode=mode.getSelectedIndex();atlas.updateMap();});
        JLabel y=new JLabel("Y   8");y.setPreferredSize(new Dimension(48,22));
        tools.add(y);tools.add(slider);
        slider.addChangeListener(e->{atlas.y=slider.getValue();y.setText("Y  "+atlas.y);
            if (atlas.mode!=1) mode.setSelectedIndex(1); else atlas.updateMap();});
        JCheckBox grid=new JCheckBox("Сетка 16",true);tools.add(grid);
        grid.addActionListener(e->{atlas.grid=grid.isSelected();atlas.repaint();});
        JButton reset=new JButton("Вписать");tools.add(reset);
        reset.addActionListener(e->{atlas.zoom=1;atlas.clamp();});
        main.add(tools,BorderLayout.NORTH);main.add(status,BorderLayout.SOUTH);add(main);
    }
    void build() {
        Profile p;
        try {
            int[] n=new int[6];
            for(int i=0;i<6;i++){ inputs[i].commitEdit();n[i]=(int)inputs[i].getValue(); }
            p=new Profile(Long.parseLong(seed.getText().trim()),n[0],n[1],n[2],n[3],n[4],n[5]);
        } catch (IllegalArgumentException | java.text.ParseException ex) {
            status.setText(" Проверь seed (целое 64 бит) и диапазоны параметров");return;
        }
        apply.setEnabled(false);status.setText(" Расчёт…");
        new SwingWorker<Scene,Void>() {
            protected Scene doInBackground(){return new Scene(p);}
            protected void done(){
                try { display(get()); }
                catch(Exception ex){status.setText(" Ошибка: "+ex);ex.printStackTrace();}
                finally {apply.setEnabled(true);}
            }
        }.execute();
    }
    void display(Scene s) {
        atlas.scene=s;atlas.updateMap();atlas.updateSection();
        int total=s.iron+s.nickel;
        stats.setText(("<html><b>ЗАПАСЫ · блоки</b><br><br>Железо &nbsp; %,d<br>Никель &nbsp; %,d<br>"
            +"<b>Всего &nbsp; %,d</b><br><br>Заполнение &nbsp; %.1f %%<br>На поверхности &nbsp; %,d<br>Y &nbsp; %s</html>")
            .formatted(s.iron,s.nickel,total,100.0*total/Math.max(1,s.eligible),s.exposed,total==0?"—":s.minY+" … "+s.maxY));
        status.setText(" Seed "+s.profile.seed()+"    /    модельный рельеф    /    наведи на карту для просмотра колонки");
    }
    public static void main(String[] args) throws IOException {
        Profile p=load(args);
        SwingUtilities.invokeLater(()->{
            JFrame f=new JFrame("TSUGeology 0.1   /   Геологический симулятор");
            Simulator ui=new Simulator(p);
            f.setContentPane(ui); f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setMinimumSize(new Dimension(1010,690));
            Rectangle bounds=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            f.setSize(Math.min(1420,bounds.width),Math.min(850,bounds.height));
            f.setLocationRelativeTo(null);f.setVisible(true);ui.build();
        });
    }
}
