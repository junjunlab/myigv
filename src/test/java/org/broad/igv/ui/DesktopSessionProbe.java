package org.broad.igv.ui;

import org.broad.igv.Globals;
import org.broad.igv.feature.Chromosome;
import org.broad.igv.feature.genome.*;
import org.broad.igv.track.*;
import org.broad.igv.ui.panel.*;
import org.broad.igv.util.ResourceLocator;
import org.broad.igv.prefs.*;
import org.broad.igv.session.autosave.SessionAutosaveManager;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/** Standalone smoke test. Use a fresh myigv.dir and run in a separate desktop JVM. */
public class DesktopSessionProbe {
    private static CircularViewPanel panel(Container parent) {
        if (parent instanceof CircularViewPanel ring) return ring;
        for (Component c : parent.getComponents()) if (c instanceof Container child) {
            var ring = panel(child);
            if (ring != null) return ring;
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static <T> T control(Object dialog,String field,Class<T> type) {
        try {
            var member=dialog.getClass().getDeclaredField(field);
            member.setAccessible(true);
            return type.cast(member.get(dialog));
        } catch(Exception ex){throw new AssertionError(ex);}
    }

    private static <T> T dialog(Class<T> type,IGV app) {
        try {
            var ctor=type.getDeclaredConstructor(IGV.class);
            ctor.setAccessible(true);
            return ctor.newInstance(app);
        } catch(Exception ex){throw new AssertionError(ex);}
    }

    private static boolean click(Container root,String text) {
        for(Component c:root.getComponents()){
            if(c instanceof JButton b && text.equals(b.getText())) {b.doClick();return true;}
            if(c instanceof Container child && click(child,text))return true;
        }
        return false;
    }

    private static void checkFigureTools(IGV app) throws Exception {
        var designer=new java.util.concurrent.atomic.AtomicReference<FigureDesigner>();
        SwingUtilities.invokeAndWait(()->{
            var edit=dialog(TrackPropertiesDialog.class,app);
            try {
                var list=control(edit,"tracks",JList.class);
                var same=new ArrayList<Integer>();
                for(int i=0;i<list.getModel().getSize();i++)
                    if("Same".equals(((Track)list.getModel().getElementAt(i)).getName()))same.add(i);
                require(same.size()==2,"Need two signal tracks");
                list.setSelectedIndices(same.stream().mapToInt(Integer::intValue).toArray());
                var a=(Track)list.getModel().getElementAt(same.get(0));
                var b=(Track)list.getModel().getElementAt(same.get(1));
                control(edit,"rename",JCheckBox.class).setSelected(true);
                control(edit,"name",JTextField.class).setText("Signal {n}");
                control(edit,"scheme",JComboBox.class).setSelectedIndex(1);
                require(click(edit,"Apply selected fields"),"Apply button");
                require(a.getName().equals("Signal 1") && b.getName().equals("Signal 2") && !a.getColor().equals(b.getColor()),"Bulk edit");
                require(click(edit,"Undo") && a.getName().equals("Same") && b.getName().equals("Same"),"Bulk undo");
                require(click(edit,"Redo") && b.getName().equals("Signal 2"),"Bulk redo");
            } finally {edit.dispose();}
            var figure=dialog(FigureDesigner.class,app);
            designer.set(figure);
            var fields=control(figure,"fields",Map.class);
            require("BARS".equals(((JComboBox<?>)fields.get("Style")).getSelectedItem().toString()),"Expected default BARS");
            control(figure,"input",JTextArea.class).setText("chr1:10000001-20000000\nchr1:20000001-30000000");
            require(click(figure,"180 mm • 2 columns"),"Paper preset");
            require(click(figure,"Preview"),"Preview button");
        });
        var figure=designer.get();
        control(figure,"worker",SwingWorker.class).get(15,java.util.concurrent.TimeUnit.SECONDS);
        for(int i=0;i<40;i++) {
            var done=new java.util.concurrent.atomic.AtomicBoolean();
            SwingUtilities.invokeAndWait(()->done.set(control(figure,"preview",JLabel.class).getIcon()!=null));
            if(done.get()) {
                SwingUtilities.invokeAndWait(figure::dispose);
                System.out.println("Verified batch naming, colors, undo, redo and 180 mm two-panel preview.");
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Preview not displayed");
    }

    public static void main(String[] args) {
        boolean scheduled = Boolean.getBoolean("myigv.test.scheduledBackup");
        var limit = new java.util.Timer(true);
        limit.schedule(new TimerTask() { public void run() {
            System.err.println("Session probe timed out");
            Runtime.getRuntime().halt(2);
        }}, scheduled ? 120000 : 45000);
        try {
            var dir = Path.of(Objects.requireNonNull(System.getProperty("myigv.dir")));
            Files.createDirectory(dir);
            Path xml = dir.resolve("probe.xml");
            Globals.setTesting(true);
            Globals.setBatch(true);
            var genome = new Genome("hg38", new ArrayList<>(List.of(
                    new Chromosome(0,"chr1",248956422),new Chromosome(1,"chr2",242193529))));
            GenomeManager.getInstance().setCurrentGenomeForTest(genome);
            SwingUtilities.invokeAndWait(() -> {
                IGV app = IGV.createInstance(new JFrame(),null);
                FrameManager.getDefaultFrame().setChromosomeName("chr1",true);
                app.getContentPane().setViewMode(true,true);
            });
            IGV app = IGV.getInstance();
            var tracks = new ArrayList<Track>();
            for (String name : args) tracks.addAll(app.load(new ResourceLocator(Path.of(name).toRealPath().toString())));
            require(tracks.size() == 2,"Expected two local tracks");
            SwingUtilities.invokeAndWait(() -> {
                for (var track : tracks) {
                    track.setName("Same");
                    app.addTracks(List.of(track));
                }
                var pane = app.getContentPane();
                pane.refreshDataColumn();
                var ring = panel(pane);
                RingNavigationProbe.check(app,genome,ring);
                ring.getSettings().centerTitle="恢复 & check";
                ring.getRingConfig(tracks.get(0)).color=Color.MAGENTA;
                ring.getRingConfig(tracks.get(1)).color=Color.CYAN;
                ring.addLabelsLayer("test","sample.bed",List.of(new CircularViewPanel.LabelRow("chr1",50,80,"label")));
                pane.refreshDataColumn();
                try { app.saveSession(xml.toFile()); }
                catch(Exception e) { throw new IllegalStateException(e); }
            });
            require(Files.readString(xml).contains("MyIGVCircular"),"Missing circular session element");
            // Batch mode ignores normal preference edits. Limit this override to the probe JVM.
            PreferencesManager.getPreferences().override(Constants.AUTOSAVES_TO_KEEP,"2");
            if (scheduled) {
                PreferencesManager.getPreferences().override(Constants.AUTOSAVE_FREQUENCY,"1");
                long start = System.nanoTime();
                app.configureTimedAutosave();
                while (SessionAutosaveManager.getTimedSessionAutosaveFiles().length == 0
                        && System.nanoTime() - start < 80_000_000_000L) Thread.sleep(250);
                app.stopTimedAutosave();
                System.out.println("Scheduled backup after " + (System.nanoTime()-start)/1_000_000 + " ms");
            } else {
                SessionAutosaveManager.saveTimedSessionAutosaveFile(app.getSession());
            }
            Path backup = SessionAutosaveManager.getMostRecentAutosaveFile().orElseThrow().toPath();
            for (Path candidate : List.of(xml,backup)) {
                SwingUtilities.invokeAndWait(() -> {
                    app.resetSession(null);
                    app.getContentPane().setViewMode(true,false);
                });
                require(app.loadSession(candidate.toString(),null),"Cannot open "+candidate);
                SwingUtilities.invokeAndWait(() -> {
                    var pane = app.getContentPane();
                    var ring = panel(pane);
                    require(ring != null && pane.isShowHorizontalView() && pane.isShowCircularView(),"Wrong view");
                    require("恢复 & check".equals(ring.getSettings().centerTitle),"Wrong title");
                    require(ring.getLayers().size()==1,"Missing layer");
                    RingNavigationProbe.expect(ring,genome,"chr1",58781000,58782300);
                    for (int i=0; i<tracks.size(); i++) {
                        String id = tracks.get(i).getId();
                        Track loaded = app.getAllTracks().stream().filter(t->id.equals(t.getId())).findFirst().orElseThrow();
                        require("Same".equals(loaded.getName()),"Wrong track name");
                        require((i==0?Color.MAGENTA:Color.CYAN).equals(ring.getRingConfig(loaded).color),"Wrong track style");
                    }
                });
                System.out.println("Recovered both sample tracks, their styles and the label layer from "+candidate.getFileName());
            }
            checkFigureTools(app);
            System.exit(0);
        } catch(Throwable e) { e.printStackTrace(); System.exit(1); }
    }
}
