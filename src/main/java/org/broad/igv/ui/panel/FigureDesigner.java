package org.broad.igv.ui.panel;

import org.broad.igv.ui.IGV;
import org.broad.igv.track.*;
import org.broad.igv.hic.HiCTrack;
import org.broad.igv.hic.HiCColorScale;
import org.broad.igv.bedpe.InteractionTrack;
import org.broad.igv.feature.genome.GenomeManager;
import static org.broad.igv.ui.panel.FigureMath.*;
import static org.broad.igv.ui.panel.FigureGrid.*;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.List;
import java.util.*;

/** Separate figure workspace. All data queries and file writes run off the Swing thread. */
public final class FigureDesigner extends JDialog {
    private final DefaultListModel<Track> tracks=new DefaultListModel<>();
    private final JList<Track> list=new JList<>(tracks);
    private final JTextArea input=new JTextArea(6,26);
    private final JLabel preview=new JLabel("Choose tracks and regions, then preview.",SwingConstants.CENTER);
    private final JLabel status=new JLabel("A and B follow the selected tracks' top-to-bottom order.");
    private final JTabbedPane tabs=new JTabbedPane();
    private final JPanel layout=page("Layout"), data=page("Signals"), contacts=page("Hi-C"), annotation=page("Genes & loops");
    private final Map<String,JComponent> fields=new LinkedHashMap<>();
    private final JButton cancel=new JButton("Cancel");
    private final JProgressBar progress=new JProgressBar();
    private SwingWorker<String,String> worker;

    public static void open(IGV igv) { new FigureDesigner(igv).setVisible(true); }

    private JPanel page(String title) {
        JPanel p=new JPanel(new GridLayout(0,2,6,7));
        JPanel wrapper=new JPanel(new BorderLayout()); wrapper.add(p,BorderLayout.NORTH);
        wrapper.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        tabs.addTab(title,new JScrollPane(wrapper)); return p;
    }
    private <T extends JComponent> T field(JPanel p,String name,T component) {
        p.add(new JLabel(name));p.add(component);fields.put(name,component);return component;
    }
    private void num(JPanel p,String label,int value,int min,int max) {
        field(p,label,new JSpinner(new SpinnerNumberModel(value,min,max,1)));
    }
    private int n(String key){return ((Number)((JSpinner)fields.get(key)).getValue()).intValue();}
    private boolean yes(String key){return ((JCheckBox)fields.get(key)).isSelected();}
    private Object pick(String key){return ((JComboBox<?>)fields.get(key)).getSelectedItem();}
    private String text(String key){return ((JTextField)fields.get(key)).getText().trim();}
    private void button(JPanel p,String title,Runnable action) {
        JButton b=new JButton(title); b.addActionListener(e->{
            try { action.run(); } catch (Exception err) { error(err); }
        }); p.add(b);
    }
    private void error(Throwable e) { JOptionPane.showMessageDialog(this,e.getMessage(),"Figure Designer",JOptionPane.ERROR_MESSAGE); }
    private FigureDesigner(IGV igv) {
        super(igv.getMainFrame(),"Figure Designer",false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        for(Track t:igv.getAllTracks()) if(t instanceof DataTrack || t instanceof FeatureTrack
                || t instanceof HiCTrack || t instanceof InteractionTrack) tracks.addElement(t);
        list.setCellRenderer(new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> l,Object obj,int i,boolean selected,boolean focus) {
                Track t=(Track)obj;
                JLabel label=(JLabel)super.getListCellRendererComponent(l,(i+1)+"   "+t.getName(),i,selected,focus);
                label.setToolTipText(t.getId());return label;
            }
        });
        if(!tracks.isEmpty()) list.setSelectionInterval(0,tracks.size()-1);
        for(var f:FrameManager.getFrames()) if(!"All".equalsIgnoreCase(f.getChrName()))
            input.append(f.getChrName()+":"+((int)f.getOrigin()+1)+"-"+(int)Math.ceil(f.getEnd())+"\n");
        JPanel region=new JPanel(new BorderLayout(6,6));
        region.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        JPanel entry=new JPanel(new BorderLayout(5,5));
        entry.add(new JLabel("Genes or loci • one per line, or BED"),BorderLayout.NORTH);
        entry.add(new JScrollPane(input));
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
        button(actions,"Import…",this::loadRegions);
        button(actions,"Clear",()->input.setText(""));
        entry.add(actions,BorderLayout.SOUTH); region.add(entry,BorderLayout.NORTH);
        region.add(new JScrollPane(list));
        JPanel order=new JPanel(new FlowLayout(FlowLayout.LEFT));
        button(order,"↑",()->move(-1));button(order,"↓",()->move(1));
        button(order,"All",()->{if(!tracks.isEmpty())list.setSelectionInterval(0,tracks.size()-1);});
        button(order,"None",list::clearSelection);
        region.add(order,BorderLayout.SOUTH);
        tabs.insertTab("Regions",null,region,null,0);tabs.setSelectedIndex(0);

        button(layout,"85 mm • 1 column",()->paper(85,1));
        button(layout,"180 mm • 2 columns",()->paper(180,2));
        field(layout,"Panel letters",new JCheckBox());
        field(layout,"Genomic axis",new JCheckBox());
        field(layout,"Title",new JTextField(""));
        num(layout,"Columns",2,1,20); num(layout,"Spacing (px)",24,0,300);
        num(layout,"Flank (bp)",0,0,50000000);
        field(layout,"Align",new JComboBox<>(Align.values()));
        field(layout,"Orient by strand",new JCheckBox());
        field(layout,"Shared ranges",new JCheckBox("",true));
        field(annotation,"Longest per name",new JCheckBox());
        field(annotation,"Only this gene",new JTextField(""));
        field(annotation,"Highlight gene",new JTextField(""));
        num(annotation,"Exon height",8,1,80); num(annotation,"Arrow spacing",28,8,300);
        field(annotation,"Loop min. score",new JTextField("-1e30"));
        field(layout,"Font",new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        ((JComboBox<?>)fields.get("Font")).setSelectedItem("SansSerif");
        num(layout,"Font size",17,6,144);
        num(layout,"Row height (px)",110,24,1200);
        num(layout,"Width",2400,1,20000);num(layout,"Height (0 auto)",0,0,20000);
        field(layout,"Units",new JComboBox<>(new String[]{"px","mm","cm","inch"}));
        num(layout,"DPI",300,36,2400);
        field(layout,"Format",new JComboBox<>(CircularExporter.Format.values()));
        num(annotation,"Loop min bp",0,0,Integer.MAX_VALUE);
        num(annotation,"Loop max bp (0 off)",0,0,Integer.MAX_VALUE);
        field(annotation,"Weight loop lines",new JCheckBox());
        field(data,"Signal colors",new JComboBox<>(TrackPropertiesDialog.Colors.values()));
        num(data,"Signal bins",800,1,20000);
        field(data,"Style",new JComboBox<>(Style.values())).setSelectedItem(DEFAULT_STYLE);
        field(data,"Transform",new JComboBox<>(Transform.values()));
        field(data,"Operation",new JComboBox<>(Operation.values()));
        field(data,"Multiplier",new JTextField("1"));
        num(data,"Smooth radius",0,0,200);
        field(data,"Pseudocount",new JTextField("1"));
        field(contacts,"Comparison",new JComboBox<>(Contact.values()));
        var palette=field(contacts,"Palette",new JComboBox<>(HiCColorScale.Palette.values()));
        palette.removeItem(HiCColorScale.Palette.CUSTOM);palette.setSelectedItem(HiCColorScale.Palette.VIRIDIS);
        field(contacts,"Clip percentile",new JTextField("100"));
        field(contacts,"Normalization",new JComboBox<>(Normalization.values()));
        num(contacts,"Bin bp (0 auto)",0,0,100000000);
        field(contacts,"Pseudocount Hi-C",new JTextField("1"));
        field(contacts,"Matched inputs",new JCheckBox("Inputs are comparable"));
        contacts.add(new JLabel("Split matrix"));contacts.add(new JLabel("A upper, B lower"));
        contacts.add(new JLabel("Window O/E"));contacts.add(new JLabel("Mean per diagonal"));

        JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEFT));
        button(bar,"Load settings…",()->settingsFile(false));
        button(bar,"Save settings…",()->settingsFile(true));
        button(bar,"Preview",()->run(0));button(bar,"Export grid…",()->run(1));button(bar,"Batch…",()->run(2));
        cancel.setEnabled(false);cancel.addActionListener(e->{if(worker!=null)worker.cancel(true);});bar.add(cancel);
        JPanel footer=new JPanel(new BorderLayout(6,6));footer.setBorder(BorderFactory.createEmptyBorder(6,10,8,10));
        footer.add(status);footer.add(progress,BorderLayout.EAST);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,tabs,new JScrollPane(preview));
        split.setDividerLocation(380);
        add(bar,BorderLayout.NORTH);add(split);add(footer,BorderLayout.SOUTH);
        setSize(1140,780);setLocationRelativeTo(igv.getMainFrame());
    }
    public void dispose() {if(worker!=null)worker.cancel(true);super.dispose();}
    private void paper(int mm,int columns) {
        ((JComboBox<?>)fields.get("Units")).setSelectedItem("mm");
        Map.of("Width",mm,"Height (0 auto)",0,"DPI",300,"Columns",columns,"Font size",29,
                "Spacing (px)",38,"Row height (px)",175).forEach((key,v)->((JSpinner)fields.get(key)).setValue(v));
        for(String key:List.of("Panel letters","Genomic axis","Shared ranges")) ((JCheckBox)fields.get(key)).setSelected(true);
    }

    private void move(int delta) {
        int i=list.getSelectedIndex(),j=i+delta;
        if(i<0||j<0||j>=tracks.size())return;
        Track t=tracks.remove(i);tracks.add(j,t);list.setSelectedIndex(j);
    }
    private void loadRegions() {
        JFileChooser fc=new JFileChooser();
        if(fc.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        try { input.setText(Files.readString(fc.getSelectedFile().toPath())); } catch(IOException e){error(e);}
    }
    private Properties config() {
        for(var field:fields.values()) if(field instanceof JSpinner spinner) {
            try {spinner.commitEdit();}
            catch(java.text.ParseException e){throw new IllegalArgumentException("Invalid numeric value.");}
        }
        Properties props=new Properties();
        props.setProperty("regions",input.getText());
        fields.forEach((key,f)->props.setProperty(key, f instanceof JSpinner ? String.valueOf(n(key)) :
                f instanceof JComboBox ? (pick(key) instanceof Enum<?> item ? item.name() : String.valueOf(pick(key))) : f instanceof JCheckBox ? String.valueOf(yes(key)) : text(key)));
        int i=0;
        for(Track t:list.getSelectedValuesList()) {
            props.setProperty("track."+i,Objects.toString(t.getId(),""));
            props.setProperty("name."+i,Objects.toString(t.getName(),""));
            if(t.getColor()!=null) props.setProperty("color."+i,Integer.toString(t.getColor().getRGB()));
            var locator=t.getResourceLocator();
            if(locator!=null && locator.getPath()!=null && new File(locator.getPath()).isFile())
                props.setProperty("source."+i,new File(locator.getPath()).getAbsolutePath());
            i++;
        }
        return props;
    }
    /** Write settings atomically, replacing an existing file (the chooser has already confirmed the overwrite). */
    static void writeSettings(Path path, Properties saved) throws IOException {
        Path target=path.toAbsolutePath();
        Path parent=target.getParent();
        if(parent==null) throw new IOException("Invalid settings path: "+path);
        Path temp=Files.createTempFile(parent,"figure-settings-",".part");
        try {
            try(var out=Files.newBufferedWriter(temp)) {saved.store(out,"myIGV Figure Designer");}
            org.broad.igv.util.DerivedFiles.publish(temp,target);
        } finally {Files.deleteIfExists(temp);}
    }

    private void settingsFile(boolean save) {
        JFileChooser fc=new JFileChooser();fc.setSelectedFile(new File("figure.properties"));
        if((save?fc.showSaveDialog(this):fc.showOpenDialog(this))!=JFileChooser.APPROVE_OPTION)return;
        Path path=fc.getSelectedFile().toPath();
        try {
            if(save) {
                Properties saved=config();
                saved.setProperty("Grid","true");
                FigureBatch.settings(saved,true);
                writeSettings(path,saved);
                return;
            }
            Properties p=new Properties();try(var in=Files.newBufferedReader(path)){p.load(in);}
            FigureBatch.settings(p,true);
            for(var item:fields.entrySet()) {
                String value=p.getProperty(item.getKey());
                if(value!=null && item.getValue() instanceof JSpinner spinner) {
                    int v=Integer.parseInt(value);
                    var model=(SpinnerNumberModel)spinner.getModel();
                    if(v<(Integer)model.getMinimum() || v>(Integer)model.getMaximum())
                        throw new IllegalArgumentException("Out of range: "+item.getKey());
                }
            }
            if(p.containsKey("regions"))input.setText(p.getProperty("regions"));
            fields.forEach((key,f)->{
                String x=p.getProperty(key); if(x==null)return;
                if(f instanceof JSpinner s)s.setValue(Integer.parseInt(x));
                else if(f instanceof JComboBox<?> b){for(int i=0;i<b.getItemCount();i++)if(b.getItemAt(i).toString().equals(x) || (b.getItemAt(i) instanceof Enum<?> item && item.name().equals(x)))b.setSelectedIndex(i);}
                else if(f instanceof JCheckBox box)box.setSelected(Boolean.parseBoolean(x));
                else ((JTextField)f).setText(x);
            });
            if(!p.containsKey("track.0"))return; // A standalone style preset keeps the current tracks.
            list.clearSelection();int at=0;List<String> missing=new ArrayList<>();
            for(int i=0;p.containsKey("track."+i);i++) {
                String id=p.getProperty("track."+i);int j=at;
                while(j<tracks.size()&&!id.equals(tracks.get(j).getId()))j++;
                if(j==tracks.size()){missing.add(id);continue;}
                Track t=tracks.remove(j);tracks.add(at++,t);
            }
            if(at>0)list.setSelectionInterval(0,at-1);
            if(!missing.isEmpty())JOptionPane.showMessageDialog(this,"Missing tracks:\n"+String.join("\n",missing));
        }catch(IOException e){error(e);}
    }

    private void run(int mode) {
        if(worker!=null && !worker.isDone())return;
        List<Track> selected=list.getSelectedValuesList();
        if(selected.isEmpty() || input.getText().isBlank())throw new IllegalArgumentException("Select data tracks and enter regions.");
        Properties props=config();
        props.setProperty("Grid",Boolean.toString(mode!=2));
        Settings cfg=FigureBatch.settings(props,true);
        if(cfg.op()!=Operation.INDIVIDUAL && selected.stream().noneMatch(t->t instanceof DataTrack))
            throw new IllegalArgumentException("No signal tracks selected.");
        if(!IGV.getInstance().getAllTracks().containsAll(selected))
            throw new IllegalArgumentException("Tracks changed. Reopen Figure Designer.");
        int dpi=n("DPI");
        double factor=switch(pick("Units").toString()) {case "mm"->dpi/25.4;case "cm"->dpi/2.54;case "inch"->dpi;default->1;};
        int width=(int)Math.round(factor*n("Width")),height=(int)Math.round(factor*n("Height (0 auto)"));
        if(width<100||width>20000||height>20000)throw new IllegalArgumentException("Canvas width or height is out of range.");
        var format=(CircularExporter.Format)pick("Format");
        JFileChooser chooser=new JFileChooser();
        if(mode==2) chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(mode==1) chooser.setSelectedFile(new File("figure."+format.extension));
        if(mode!=0 && chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        File output=chooser.getSelectedFile();
        final File destination=mode==1 && !output.getName().toLowerCase(Locale.ROOT).endsWith("."+format.extension)
                ?new File(output.getAbsolutePath()+"."+format.extension):output;
        if(mode==1 && destination.exists() && JOptionPane.showConfirmDialog(this,"Replace "+destination+"?",
                "Export",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        String query=input.getText();cancel.setEnabled(true);
        progress.setIndeterminate(true);status.setText("Resolving regions…");
        var expectedGenome=GenomeManager.getInstance().getCurrentGenome();
        worker=new SwingWorker<>() {
            BufferedImage image;
            final List<String> issues=new ArrayList<>();
            private void render(List<Facet> panels,File target) throws Exception {
                FigureGrid grid=new FigureGrid(cfg,panels);
                grid.shareRanges();
                int h=height>0?height:grid.autoHeight();
                if(h>20000 || h<100) throw new IllegalArgumentException("Adjust height or use batch export.");
                if(mode==0) {
                    double scale=Math.min(1,Math.min(1400.0/width,2400.0/h));
                    image=new BufferedImage((int)(width*scale),(int)(h*scale),BufferedImage.TYPE_INT_RGB);
                    Graphics2D g=image.createGraphics();
                    try { g.scale(scale,scale);g.setColor(Color.WHITE);g.fillRect(0,0,width,h);grid.renderTo(g,width,h); }
                    finally {g.dispose();}
                } else CircularExporter.export(grid,target,format,width,h,dpi);
            }
            protected String doInBackground() throws Exception {
                var regions=FigureGrid.regions(query,cfg,issues);
                if(regions.isEmpty() && (mode!=2 || issues.isEmpty()))
                    throw new IllegalArgumentException("No matching loci. "+String.join(", ",issues));
                if(!issues.isEmpty()&&mode==1)throw new IllegalArgumentException("Unresolved: "+String.join(", ",issues));
                if(mode!=2 && regions.size()>60)throw new IllegalArgumentException("Use Batch for more than 60 regions.");
                int span=mode==2 ? 0 : FigureGrid.gridSpan(regions,cfg);
                List<Facet> facets=new ArrayList<>();
                Path dir=mode==2?Files.createTempDirectory(output.toPath(),"figures-"):null;
                List<String> report=new ArrayList<>(List.of("region\tlocus\tresult"));
                if(dir!=null) {
                    try(var out=Files.newBufferedWriter(dir.resolve("figure.properties"))) { props.store(out,"myIGV Figure Designer"); }
                    for(String missing:issues)report.add(missing+"\t-\tUnresolved");
                    Files.write(dir.resolve("export_report.tsv"),report);
                    report.clear();
                }
                int i=0,ok=0;
                for(Region region:regions) {
                    if(isCancelled())return "Cancelled";
                    if(expectedGenome!=GenomeManager.getInstance().getCurrentGenome()) throw new IllegalStateException("Genome changed.");
                    publish((++i)+" / "+regions.size()+"   "+region.label());
                    try {
                        Facet f=FigureGrid.load(region,selected,cfg,span);
                        if(isCancelled())return "Cancelled";
                        if(expectedGenome!=GenomeManager.getInstance().getCurrentGenome()) throw new IllegalStateException("Genome changed.");
                        if(mode!=2)facets.add(f);
                        else {
                            String name=String.format(Locale.ROOT,"%04d_",i)+region.label().replaceAll("[^\\p{L}\\p{N}_.-]","_")+"."+format.extension;
                            render(List.of(f),dir.resolve(name).toFile());
                            report.add(region.label()+"\t"+region.locus()+"\t"+name);
                        }
                        ok++;
                    }catch(Exception e) {
                        if(mode!=2)throw e;
                        issues.add(region.label()+": "+e.getMessage());
                        report.add(region.label()+"\t"+region.locus()+"\tFailed: "+e.getMessage());
                    }
                    if(dir!=null) {
                        Files.write(dir.resolve("export_report.tsv"),report,StandardOpenOption.APPEND);
                        report.clear();
                    }
                }
                if(mode!=2)render(facets,destination);
                else if (format==CircularExporter.Format.PDF && ok>0 && !isCancelled()) {
                    try(var paths=Files.list(dir)) {
                        CircularExporter.mergePdf(paths.filter(p->p.toString().endsWith(".pdf")).sorted().toList(),
                                dir.resolve("combined.pdf"));
                    }
                }
                return ok+" region(s)"+(dir!=null?" • "+dir:mode==1?" • "+destination:" • Preview");
            }
            protected void process(List<String> messages){status.setText(messages.get(messages.size()-1));}
            protected void done() {
                progress.setIndeterminate(false);cancel.setEnabled(false);
                if(isCancelled()){status.setText("Cancelled");return;}
                try {
                    status.setText(get());
                    if(image!=null){preview.setText("");preview.setIcon(new ImageIcon(image));}
                    if(!issues.isEmpty())JOptionPane.showMessageDialog(FigureDesigner.this,"Unresolved or failed:\n"+String.join("\n",issues.stream().limit(15).toList()));
                } catch(Exception e) {status.setText("Failed");error(e.getCause()==null?e:e.getCause());}
            }
        };
        worker.execute();
    }
}
