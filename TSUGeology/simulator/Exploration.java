package tsu.geology.sim;

import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.ThreadLocalRandom;

public final class Exploration extends JPanel {
    static final Path PROFILE=Path.of("profiles","exploration.properties");
    static final long DEFAULT_SEED=99;
    final Station s;
    /** Bound to this session only. A replacement world has its own source. */
    public tsu.geology.sim.api.GroundVibrations vibrations(){return s;}
    final JLabel vibration=new JLabel(), timeLeft=new JLabel();
    final FieldMap map;
    final JPanel side=new JPanel();
    final JLabel energy=new JLabel(),radio=new JLabel(),target=new JLabel(),signal=new JLabel(),probe=new JLabel(),battery=new JLabel();
    final JProgressBar progress=new JProgressBar(),strength=new JProgressBar();
    final JButton scan=new JButton("Сканировать");
    final Timer timer;
    long last;
    Exploration(Station s){
        super(new BorderLayout());this.s=s;map=new FieldMap(s);map.overview();add(map);
        side.setLayout(new BoxLayout(side,BoxLayout.Y_AXIS));side.setBorder(BorderFactory.createEmptyBorder(10,12,10,12));
        var scroll=new JScrollPane(side);scroll.setPreferredSize(new Dimension(368,600));scroll.getVerticalScrollBar().setUnitIncrement(24);add(scroll,BorderLayout.WEST);
        heading("01    /    СТАНЦИЯ     ·     0, 0");
        var level=new JComboBox<>(new String[]{"I   ·   2 048 м / 128 м","II   ·   4 096 м / 64 м","III   ·   8 192 м / 32 м"});
        var method=new JComboBox<>(Prospecting.Method.values());var sector=new JComboBox<>(Station.SECTORS);
        level.setSelectedIndex(s.level);method.setSelectedIndex(s.method);sector.setSelectedIndex(s.sector);
        for(var box:new JComboBox<?>[]{level,method,sector}){
            row(box);box.addActionListener(e->{
                boolean resized=s.level!=level.getSelectedIndex();s.select(level.getSelectedIndex(),method.getSelectedIndex(),sector.getSelectedIndex());
                map.reading=null;if(resized)map.overview();focusMap();
            });
        }
        progress.setStringPainted(true);row(progress);row(timeLeft);row(vibration);
        scan.addActionListener(e->{if(s.scanning)s.scanning=false;else s.start();focusMap();});
        row(scan,button("+ FE",()->s.energy=Math.max(s.energy,s.capacity())));row(energy);
        var power=new JCheckBox("Питание",s.power);var link=new JCheckBox("Связь",s.radio);
        power.addActionListener(e->{s.power=power.isSelected();s.sync();focusMap();});
        link.addActionListener(e->{s.radio=link.isSelected();s.sync();focusMap();});row(power,link);row(radio);
        heading("02    /    ПОЛЕВОЙ ПРИБОР");
        var mode=new JToggleButton("Локальный поиск");mode.setName("portable");
        mode.addItemListener(e->mode.setText(mode.isSelected()?"К прогнозу":"Локальный поиск"));
        mode.addActionListener(e->{map.local=mode.isSelected();if(map.local)map.center(180);else map.overview();focusMap();});
        var sound=new JCheckBox("Звук");sound.addActionListener(e->{map.sound=sound.isSelected();focusMap();});row(mode,sound);
        row(target);row(signal);row(strength);row(battery,button("Зарядить",()->s.battery=100));
        row(button("Идти к метке",()->map.walking=map.target!=null),button("Стоп",()->map.walking=false));
        var speed=number("Скорость, м/с",64,1,256,1,v->map.speed=v);
        int[] speeds={64,5};mode.addItemListener(e->{int i=mode.isSelected()?1:0;speeds[1-i]=(int)speed.getValue();speed.setValue(speeds[i]);});
        number("Шурф, м ниже земли",0,0,96,1,v->{map.depth=v;map.reading=null;});
        row(button("Проба ±8   [H]",map::hammer),button("Обзор",map::overview));row(probe);
        heading("03    /    НАСТРОЙКИ");
        number("Чувствительность, %",100,10,500,10,v->map.gain=v/100.0);
        number("Дальность, м",32,8,64,4,v->map.range=v);
        number("Ускорение съёмки ×",s.speedup,1,60,1,v->s.speedup=v);
        number("Базовая цена, FE",s.cost,1,100,1,v->s.cost=v);
        var debug=new JCheckBox("Инженерный режим");debug.addActionListener(e->{map.engineering=debug.isSelected();map.sample="H · взять пробу";focusMap();});row(debug);
        row(new JLabel("<html>Бирюзовый — фон, жёлтый — плюс,<br>синий — минус. Белый квадрат — база.<br>ЛКМ — метка, ПКМ — идти, Esc — стоп.<br>Колесо — масштаб, тяни для сдвига.<br>WASD — шаг, пробел — к игроку.</html>"));
        var top=new JPanel(new FlowLayout(FlowLayout.LEFT));var seed=new JTextField(Long.toString(s.world.seed),15);
        top.add(new JLabel("Seed"));top.add(seed);top.add(button("Новый мир",()->reset(seed.getText())));
        top.add(button("Случайный",()->reset(Long.toString(ThreadLocalRandom.current().nextLong()))));
        top.add(button("Сохранить карту",()->file(false)));top.add(button("Загрузить",()->file(true)));
        top.add(button("К игроку",()->map.center(map.local?180:s.sheet().radius*2.25)));
        add(top,BorderLayout.NORTH);
        timer=new Timer(50,e->{long now=System.nanoTime();map.tick(Math.min(.25,(now-last)/1e9));last=now;updatePanel();});updatePanel();
    }
    void row(JComponent... parts){
        var line=new JPanel(new GridLayout(1,parts.length,4,0));for(var c:parts)line.add(c);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE,Math.max(23,line.getPreferredSize().height)));side.add(line);side.add(Box.createVerticalStrut(3));
    }
    void heading(String name){var label=new JLabel(name);label.setForeground(new Color(0x14625d));side.add(Box.createVerticalStrut(6));row(label);}
    JButton button(String name,Runnable action){var b=new JButton(name);b.addActionListener(e->{action.run();focusMap();});return b;}
    JSpinner number(String name,int value,int min,int max,int step,java.util.function.IntConsumer setter){
        var spin=new JSpinner(new SpinnerNumberModel(value,min,max,step));spin.addChangeListener(e->setter.accept((int)spin.getValue()));row(new JLabel(name),spin);return spin;
    }
    void focusMap(){map.requestFocusInWindow();}
    public void addNotify(){super.addNotify();last=System.nanoTime();timer.start();SwingUtilities.invokeLater(this::focusMap);}
    public void removeNotify(){timer.stop();super.removeNotify();}
    void updatePanel(){
        energy.setText("%,.0f FE   ·   %d FE/ячейка".formatted(s.energy,s.price()));radio.setText(s.power&&s.radio?"● Связь со станцией":"○ Сохранённая копия");
        int sec=(int)Math.ceil(s.remaining()-1e-8);
        timeLeft.setText((s.started?"Осталось ":"Новый проход ")+"%d:%02d  ·  ×%d  ·  ~%d с при работе".formatted(sec/60,sec%60,s.speedup,(int)Math.ceil(s.remaining()/s.speedup-1e-8)));
        energy.setToolTipText(s.started?"До конца прохода нужно %,d FE".formatted(s.queue.size()*s.price()):"После смены уровня нажми + FE для пополнения запаса");
        vibration.setText("Вибрации %.0f%%   ·   %.1f FE/с".formatted(s.active()?s.intensity()*100:0,s.active()?s.price()*s.rate:0));
        scan.setText(s.scanning?"Пауза":s.started&&!s.queue.isEmpty()?"Продолжить":"Сканировать");progress.setMaximum(Math.max(1,s.total));progress.setValue(s.total-s.queue.size());
        progress.setString(!s.power?"Нет питания":!s.started?"Выбери сектор и нажми сканировать":s.queue.isEmpty()?"Сектор готов":s.energy<s.price()?"Добавь FE":"Осталось ячеек: "+s.queue.size());
        target.setText(map.area());signal.setText(map.signal());strength.setValue((int)(100*map.strength()));
        battery.setText("Заряд %.1f%%".formatted(s.battery));probe.setText(map.sample);probe.setToolTipText(map.sample);
    }
    void replace(Station station){var frame=(JFrame)SwingUtilities.getWindowAncestor(this);frame.setContentPane(new Exploration(station));frame.revalidate();frame.repaint();}
    void reset(String text){
        try{replace(new Station(new Prospecting(Long.parseLong(text.strip()),PROFILE)));}
        catch(Exception ex){JOptionPane.showMessageDialog(this,ex.toString());}
    }
    void file(boolean load){
        timer.stop();var chooser=new JFileChooser();chooser.setSelectedFile(new File("survey-"+s.world.seed+".geo"));
        try{
            if((load?chooser.showOpenDialog(this):chooser.showSaveDialog(this))!=JFileChooser.APPROVE_OPTION)return;
            Path p=chooser.getSelectedFile().toPath();
            if(load){try(var in=new BufferedInputStream(Files.newInputStream(p))){replace(Station.load(in,PROFILE));}}
            else try(var out=new BufferedOutputStream(Files.newOutputStream(p,StandardOpenOption.CREATE_NEW))){s.save(out);}
        }catch(FileAlreadyExistsException e){JOptionPane.showMessageDialog(this,"Файл существует. Выбери новое имя.");}
        catch(Exception ex){JOptionPane.showMessageDialog(this,ex.toString());}
        finally{if(isShowing()){last=System.nanoTime();timer.start();}}
    }
    public static void main(String[] args)throws Exception{
        var station=new Station(new Prospecting(args.length==0?DEFAULT_SEED:Long.parseLong(args[0]),PROFILE));
        SwingUtilities.invokeLater(()->{
            var frame=new JFrame("TSUGeology   /   Полевая разведка    0.9.1");frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(new Exploration(station));frame.setSize(1240,880);frame.setLocationRelativeTo(null);frame.setExtendedState(JFrame.MAXIMIZED_BOTH);frame.setVisible(true);
        });
    }
}
