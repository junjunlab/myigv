package org.broad.igv.ui.panel;

import com.google.gson.*;
import com.google.gson.stream.*;
import org.broad.igv.feature.genome.GenomeManager;
import org.broad.igv.track.Track;
import org.broad.igv.util.DerivedFiles;
import org.broad.igv.ui.panel.CircularViewPanel.*;

import javax.swing.*;
import java.awt.Color;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.w3c.dom.Element;

/** Standalone circular JSON, or the circular part of a complete IGV session. */
public final class CircularProject {
    private static final Gson JSON = new GsonBuilder().registerTypeAdapter(Color.class,
            new TypeAdapter<Color>() {
                public void write(JsonWriter out, Color c) throws IOException { out.value(c.getRGB()); }
                public Color read(JsonReader in) throws IOException { return new Color(in.nextInt(), true); }
            }.nullSafe()).registerTypeAdapter(double[].class, new TypeAdapter<double[]>() {
                // Ragged heatmaps use NaN as padding. Use JSON null for a missing cell.
                public void write(JsonWriter out, double[] values) throws IOException {
                    out.beginArray();
                    for (double v : values) {
                        if (Double.isNaN(v)) out.nullValue();
                        else out.value(v);
                    }
                    out.endArray();
                }
                public double[] read(JsonReader in) throws IOException {
                    in.beginArray();
                    var values = java.util.stream.DoubleStream.builder();
                    while (in.hasNext()) {
                        if (in.peek() == JsonToken.NULL) {
                            in.nextNull();
                            values.add(Double.NaN);
                        } else values.add(in.nextDouble());
                    }
                    in.endArray();
                    return values.build().toArray();
                }
            }.nullSafe()).create();

    public static final String SESSION_ELEMENT = "MyIGVCircular";
    public static final String TRACK_REF = "myigvRef";
    public boolean horizontal = true;
    public boolean circular = true;
    Set<String> hidden = new HashSet<>();
    int format = 1;
    String genome;
    boolean template;
    CircularSettings settings;
    List<CircularLayer> layers = new ArrayList<>();
    Map<String,Double> zoom = new HashMap<>();
    Map<String,double[]> windows = new HashMap<>();
    Map<String,double[]> singleWindows; // absent in older projects
    List<String> order = new ArrayList<>();
    Map<String,TrackRingConfig> styles = new HashMap<>();

    static void copyFields(Object source, Object dest) {
        try {
            for (var field : source.getClass().getFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) field.set(dest, field.get(source));
            }
        } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }

    public static CircularLayer duplicate(CircularLayer layer) {
        CircularLayer copy = JSON.fromJson(JSON.toJson(layer), CircularLayer.class);
        copy.name += " (copy)";
        copy.locked = false;
        return copy;
    }

    private static String trackId(Track track) {
        return track.getClass().getSimpleName() + "/" + track.getId();
    }

    public static CircularProject capture(CircularViewPanel panel, List<Object> rows, boolean template) {
        return capture(panel, rows, template, null);
    }

    public static CircularProject capture(CircularViewPanel panel, List<Object> rows, boolean template,
                                          Map<Track,String> sessionRefs) {
        CircularProject project = panel.snapshot(template);
        Map<String,Integer> seen = new HashMap<>();
        for (Object row : rows) {
            if (row instanceof CircularLayer layer && !template) {
                int index = project.layers.indexOf(layer);
                if (index >= 0) project.order.add("layer/" + index);
            }
            if (row instanceof Track t) {
                String id;
                if (sessionRefs == null) {
                    String base = trackId(t);
                    id = base + "/" + seen.merge(base, 1, Integer::sum);
                } else {
                    id = sessionRefs.get(t);
                    if (id == null) continue;
                }
                if (!template && panel.isRingTrackHidden(t)) project.hidden.add(id);
                project.order.add(id);
                project.styles.put(id, panel.getRingConfig(t));
            }
        }
        return project;
    }

    public void appendTo(Element session) {
        Element child = session.getOwnerDocument().createElement(SESSION_ELEMENT);
        child.setTextContent(JSON.toJson(this));
        session.appendChild(child);
    }

    public static CircularProject fromSession(Element root) throws IOException {
        if (root == null) return null;
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!SESSION_ELEMENT.equals(node.getNodeName())) continue;
            CircularProject project = parse(new StringReader(node.getTextContent()));
            if (project.template || (!project.horizontal && !project.circular))
                throw new IOException("Invalid circular session mode.");
            return project;
        }
        return null;
    }

    public void write(Path destination) throws IOException {
        Path temp = Files.createTempFile(destination.toAbsolutePath().getParent(), "circular-", ".part");
        try {
            try (Writer out = Files.newBufferedWriter(temp)) { JSON.toJson(this, out); }
            DerivedFiles.publish(temp, destination);
        } finally { Files.deleteIfExists(temp); }
    }

    public static CircularProject read(Path path) throws IOException {
        try (Reader r = Files.newBufferedReader(path)) { return parse(r); }
    }

    private static CircularProject parse(Reader r) throws IOException {
        try {
            JsonObject raw = JsonParser.parseReader(r).getAsJsonObject();
            if (!raw.has("format") || raw.get("format").getAsInt() != 1 || !raw.has("settings"))
                throw new IOException("Expected a myIGV circular project (format 1).");
            CircularProject p = JSON.fromJson(raw, CircularProject.class);
            if (p.hidden == null || p.settings == null || p.settings.linkRecordLimit < 1 || p.settings.shownChromosomes == null
                    || p.layers == null || p.zoom == null || p.windows == null || p.order == null || p.styles == null)
                throw new IOException("Incomplete project.");
            for (var l : p.layers) {
                if (l == null || l.kind == null || l.name == null || l.labels == null || l.links == null
                        || (l.kind == CircularLayer.Kind.HEATMAP && l.heatmap == null)
                        || (CircularLayer.isIntervalValue(l.kind) && l.points == null))
                    throw new IOException("Incomplete circular layer.");
            }
            List<double[]> ranges = new ArrayList<>(p.windows.values());
            if (p.singleWindows != null) ranges.addAll(p.singleWindows.values());
            for (double[] range : ranges)
                if (range == null || range.length != 2 || !Double.isFinite(range[0])
                        || !Double.isFinite(range[1]) || range[1] <= range[0]) throw new IOException("Invalid window.");
            for (Double factor : p.zoom.values())
                if (factor == null || !Double.isFinite(factor) || factor <= 0) throw new IOException("Invalid zoom.");
            Set<String> ids = new HashSet<>();
            for (String id : p.order) {
                if (id == null || !ids.add(id)) throw new IOException("Invalid or duplicate layer reference.");
                if (id.startsWith("layer/")) {
                    int index = Integer.parseInt(id.substring(6));
                    if (p.template || index < 0 || index >= p.layers.size()) throw new IOException("Unknown layer.");
                }
            }
            return p;
        } catch (RuntimeException ex) { throw new IOException("Invalid circular project: " + ex.getMessage(), ex); }
    }

    public List<String> restore(CircularViewPanel panel, List<Object> rows, List<Object> outside) throws IOException {
        return restore(panel, rows, outside, null);
    }

    public List<String> restore(CircularViewPanel panel, List<Object> rows, List<Object> outside,
                                Map<String,Track> sessionTracks) throws IOException {
        var g = GenomeManager.getInstance().getCurrentGenome();
        if (!template && genome != null && (g == null || !genome.equals(g.getId())))
            throw new IOException("Load genome " + genome + " before opening this project.");
        Map<String,Integer> seen = new HashMap<>();
        Map<String,Track> tracks = new LinkedHashMap<>();
        if (sessionTracks != null) tracks.putAll(sessionTracks);
        else for (Object row : rows) if (row instanceof Track t) {
            String id = trackId(t);
            tracks.put(id + "/" + seen.merge(id, 1, Integer::sum), t);
        }
        List<Object> ordered = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String id : order) {
            if (id.startsWith("layer/")) ordered.add(layers.get(Integer.parseInt(id.substring(6))));
            else if (tracks.containsKey(id)) ordered.add(tracks.get(id));
            else missing.add(id);
        }
        panel.apply(this);
        if (!template) panel.clearHiddenRingTracks();
        tracks.forEach((key,t) -> {
            if (!template && hidden.contains(key)) panel.hideRingTrack(t);
            if (styles.get(key) != null) copyFields(styles.get(key), panel.getRingConfig(t));
        });
        if (!template) {
            rows.clear(); outside.clear(); rows.addAll(ordered);
        }
        return missing;
    }

    public static void choose(CircularViewPanel panel, List<Object> rows, List<Object> outside,
                              Runnable refresh, boolean save, boolean template) {
        JFileChooser files = new JFileChooser();
        files.setSelectedFile(new File(template ? "style.myigv.json" : "project.myigv.json"));
        if ((save ? files.showSaveDialog(panel) : files.showOpenDialog(panel)) != JFileChooser.APPROVE_OPTION) return;
        Path path = files.getSelectedFile().toPath();
        if (save && Files.exists(path) && JOptionPane.showConfirmDialog(panel, "Replace " + path + "?",
                "Save project", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        if (!save && !panel.getLayers().isEmpty() && JOptionPane.showConfirmDialog(panel,
                "Apply project? This can replace current circular layers and settings.",
                "Open project", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        List<Object> all = new ArrayList<>(rows); all.addAll(outside);
        CircularProject snapshot = save ? capture(panel, all, template) : null;
        // Keep editing disabled while writing a coherent snapshot.
        JDialog progress = new JDialog(SwingUtilities.getWindowAncestor(panel), "Circular project",
                java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        progress.add(new JLabel(save ? "   Saving…   " : "   Opening…   ", SwingConstants.CENTER));
        progress.setSize(280,105); progress.setLocationRelativeTo(panel);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        new SwingWorker<CircularProject,Void>() {
            protected CircularProject doInBackground() throws Exception {
                if (!save) return read(path);
                snapshot.write(path);
                return null;
            }
            protected void done() {
                progress.dispose();
                try {
                    CircularProject p = get();
                    if (p == null) return;
                    List<String> missing = p.restore(panel, rows, outside);
                    refresh.run();
                    if (!missing.isEmpty()) JOptionPane.showMessageDialog(panel,
                            "Open the matching IGV session before restoring these tracks:\n" + String.join("\n", missing));
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(panel, e.getMessage(), "Project error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
        progress.setVisible(true);
    }
}
