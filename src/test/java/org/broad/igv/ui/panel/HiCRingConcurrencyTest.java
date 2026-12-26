package org.broad.igv.ui.panel;

import org.broad.igv.hic.HiCColorScale;
import org.broad.igv.hic.HiCData;
import org.broad.igv.hic.HiCSource;
import org.broad.igv.hic.HiCTrack;
import org.broad.igv.hic.HiCTransform;
import org.broad.igv.track.RenderContext;
import org.broad.igv.ui.panel.CircularViewPanel.ChrInfo;
import org.broad.igv.util.ResourceLocator;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * Regression tests for the Hi-C concurrency / export / legend hardening:
 * <ul>
 *   <li>A1: the EDT-side ring draw must not wait for an in-flight background matrix render.</li>
 *   <li>A4: independent-sector legends must draw real per-sector ramps with min/max values.</li>
 *   <li>A5: a confirmed export uses one frozen readiness snapshot and never re-submits loads.</li>
 *   <li>A6: merging PDFs replaces an existing output file.</li>
 * </ul>
 */
public class HiCRingConcurrencyTest {

    // ------------------------------------------------------------------
    // synthetic matrix + slow wrapper (A1)
    // ------------------------------------------------------------------

    /** Dense synthetic matrix: n bins of binBp on chr1, contacts decaying with distance. */
    private static HiCData denseMatrix(int n, int binBp) {
        String[] chr = new String[n];
        Arrays.fill(chr, "chr1");
        int[] start = new int[n], end = new int[n], offset = new int[n + 1], index = new int[n * n];
        double[] values = new double[n * n];
        for (int i = 0; i < n; i++) {
            start[i] = i * binBp;
            end[i] = start[i] + binBp;
            offset[i] = i * n;
            for (int j = 0; j < n; j++) {
                index[i * n + j] = j;
                values[i * n + j] = i == j ? 80 : Math.max(1, 30.0 / (1 + Math.abs(i - j) * 0.3));
            }
        }
        offset[n] = n * n;
        return new HiCData(chr, start, end, offset, index, values);
    }

    /** Delegating source whose very first getValue blocks for delayMs (simulated slow render). */
    private static final class SlowSource implements HiCSource {
        private final HiCSource delegate;
        private final long delayMs;
        final CountDownLatch entered = new CountDownLatch(1);
        private final AtomicBoolean first = new AtomicBoolean(true);
        volatile boolean sleeping;

        SlowSource(HiCSource delegate, long delayMs) {
            this.delegate = delegate;
            this.delayMs = delayMs;
        }

        @Override public List<String> getChromosomes() { return delegate.getChromosomes(); }
        @Override public int getChromosomeLength(String chr) { return delegate.getChromosomeLength(chr); }
        @Override public int getBinSize() { return delegate.getBinSize(); }
        @Override public int getBinCount() { return delegate.getBinCount(); }
        @Override public int[] getChromBinRange(String chr) { return delegate.getChromBinRange(chr); }
        @Override public int binAt(String chr, double bp) { return delegate.binAt(chr, bp); }
        @Override public int[] getBinsOverlapping(String chr, int start, int end) {
            return delegate.getBinsOverlapping(chr, start, end);
        }
        @Override public List<Integer> getResolutions() { return delegate.getResolutions(); }
        @Override public void setBinSize(int binSize) { delegate.setBinSize(binSize); }
        @Override public void autoSelectBinSize(double bpPerPixel) { delegate.autoSelectBinSize(bpPerPixel); }
        @Override public void autoSelectBinSize(double bpPerPixel, int windowWidth) {
            delegate.autoSelectBinSize(bpPerPixel, windowWidth);
        }
        @Override public double getValue(int binX, int binY) {
            if (first.compareAndSet(true, false)) {
                sleeping = true;
                entered.countDown();
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    sleeping = false;
                }
            }
            return delegate.getValue(binX, binY);
        }
        @Override public double[] normalizationFactors(String chr, int[] selected, String method) throws IOException {
            return delegate.normalizationFactors(chr, selected, method);
        }
        @Override public boolean hasReadErrors() { return delegate.hasReadErrors(); }
        @Override public void close() throws IOException { delegate.close(); }
    }

    private static BufferedImage renderRing(CircularViewPanel panel, HiCTrack track,
                                            List<ChrInfo> chrs, int size, int gapDeg) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, size, size);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            panel.drawHiCRing(g, size / 2.0, size / 2.0, 80, 168, chrs,
                    CircularViewPanel.computeSectors(chrs, gapDeg), track, panel.getRingConfig(track));
        } finally {
            g.dispose();
        }
        return img;
    }

    private static RenderContext linearContext(Graphics2D g, Rectangle rect, double end) {
        return new RenderContext(null, g, null, rect) {
            @Override public String getChr() { return "chr1"; }
            @Override public double getOrigin() { return 0; }
            @Override public double getEndLocation() { return end; }
            @Override public ReferenceFrame getReferenceFrame() { return null; }
        };
    }

    private static int distinctColors(BufferedImage img) {
        int[] px = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        return (int) Arrays.stream(px).distinct().count();
    }

    @Test(timeout = 40000)
    public void ringDrawDoesNotWaitForBackgroundHiCRender() throws Exception {
        final int n = 64, bin = 100;
        HiCData matrix = denseMatrix(n, bin);
        SlowSource slow = new SlowSource(matrix, 1500);
        HiCTrack slowTrack = new HiCTrack(new ResourceLocator("slow.hic"), slow);
        HiCTrack fastTrack = new HiCTrack(new ResourceLocator("fast.hic"), matrix);

        final List<ChrInfo> chrs = List.of(
                new ChrInfo("chr1", n * bin, 1, List.of(), Color.BLUE, 0, n * bin / 2),
                new ChrInfo("chr1", n * bin, 1, List.of(), Color.BLUE, n * bin / 2, n * bin));
        final double[] sector = CircularViewPanel.computeSectors(chrs, 3).get(0);
        assertTrue(sector != null);

        final CircularViewPanel[] panels = new CircularViewPanel[2];
        SwingUtilities.invokeAndWait(() -> {
            panels[0] = new CircularViewPanel();
            panels[1] = new CircularViewPanel();
        });
        CircularViewPanel panel = panels[0];
        CircularViewPanel referencePanel = panels[1];

        // Reference: same matrix, same sectors, rendered while nothing else is reading.
        BufferedImage reference = renderRing(referencePanel, fastTrack, chrs, 400, 3);
        assertTrue("reference ring should contain a real Hi-C heatmap",
                distinctColors(reference) > 8);

        // Start the linear (background) render: its first getValue blocks for 1500 ms.
        final Rectangle rect = new Rectangle(0, 0, 240, 160);
        BufferedImage linear = new BufferedImage(240, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D lg = linear.createGraphics();
        try {
            slowTrack.render(linearContext(lg, rect, n * bin), rect);
        } finally {
            lg.dispose();
        }
        assertTrue("background render should reach the slow getValue",
                slow.entered.await(5, TimeUnit.SECONDS));
        assertTrue("background render should still be running", slow.sleeping);
        assertTrue("track should report a background render in flight",
                slowTrack.isRenderingInBackground());

        // Another thread draws the circular ring for the same track while the background
        // render is sleeping inside getValue.
        final BufferedImage ringDuring = new BufferedImage(400, 400, BufferedImage.TYPE_INT_RGB);
        final long[] insideNanos = {0};
        Thread drawer = new Thread(() -> {
            Graphics2D g = ringDuring.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, 400, 400);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                long t0 = System.nanoTime();
                panel.drawHiCRing(g, 200, 200, 80, 168, chrs,
                        CircularViewPanel.computeSectors(chrs, 3), slowTrack, panel.getRingConfig(slowTrack));
                insideNanos[0] = System.nanoTime() - t0;
            } finally {
                g.dispose();
            }
        }, "ring-draw-during-background");
        long wallStart = System.nanoTime();
        drawer.start();
        drawer.join(5000);
        long wallMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - wallStart);
        long insideMs = TimeUnit.NANOSECONDS.toMillis(insideNanos[0]);
        System.out.println("[A1] background render (sleep=1500 ms) in flight; ring draw returned in "
                + insideMs + " ms (wall " + wallMs + " ms)");
        assertFalse("ring draw must have returned", drawer.isAlive());
        assertTrue("ring draw waited for the background render: " + insideMs + " ms", insideMs < 300);
        assertTrue("ring draw waited for the background render: " + wallMs + " ms", wallMs < 300);

        // renderToImage shares the same read-lock protocol: it must not wait for the background
        // render either, and must produce the same pixels as the uncontended reference.
        final BufferedImage refImage = fastTrack.renderToImage("chr1", 0, n * bin, 160, 60);
        final BufferedImage[] exported = new BufferedImage[1];
        final long[] exportNanos = {0};
        Thread exportThread = new Thread(() -> {
            long t0 = System.nanoTime();
            exported[0] = slowTrack.renderToImage("chr1", 0, n * bin, 160, 60);
            exportNanos[0] = System.nanoTime() - t0;
        }, "hic-export-during-background");
        exportThread.start();
        exportThread.join(5000);
        long exportMs = TimeUnit.NANOSECONDS.toMillis(exportNanos[0]);
        System.out.println("[A1] renderToImage during background render returned in " + exportMs + " ms");
        assertFalse("renderToImage must have returned", exportThread.isAlive());
        assertTrue("renderToImage waited for the background render: " + exportMs + " ms", exportMs < 300);
        assertArrayEquals("renderToImage pixels must match the uncontended render",
                refImage.getRGB(0, 0, 160, 60, null, 0, 160),
                exported[0].getRGB(0, 0, 160, 60, null, 0, 160));

        // Let the background frame finish and publish.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (slowTrack.isRenderingInBackground() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertFalse("background render should have completed", slowTrack.isRenderingInBackground());
        SwingUtilities.invokeAndWait(() -> { });

        // Final result is correct: a later ring draw equals the uncontended reference.
        BufferedImage after = renderRing(panel, slowTrack, chrs, 400, 3);
        assertArrayEquals("ring after the background render must match the reference",
                reference.getRGB(0, 0, 400, 400, null, 0, 400),
                after.getRGB(0, 0, 400, 400, null, 0, 400));

        // ... and the linear frame itself was published correctly (cache hit repaint).
        BufferedImage linearAfter = new BufferedImage(240, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D la = linearAfter.createGraphics();
        try {
            slowTrack.render(linearContext(la, rect, n * bin), rect);
        } finally {
            la.dispose();
        }
        assertTrue("linear track should show the finished matrix", distinctColors(linearAfter) > 8);
        assertFalse("a clean render must not report read errors", slow.hasReadErrors());
    }

    // ------------------------------------------------------------------
    // A4: independent-sector legends
    // ------------------------------------------------------------------

    private static BufferedImage legendImage(int boxW, int boxH, int margin) {
        BufferedImage img = new BufferedImage(boxW + 2 * margin, boxH + 2 * margin, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.dispose();
        return img;
    }

    private static boolean saturated(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 24;
    }

    @Test
    public void independentLegendDrawsRealPerSectorRamps() {
        int boxW = 110, boxH = 150, margin = 10;
        BufferedImage img = legendImage(boxW, boxH, margin);
        Map<String, double[]> limits = new LinkedHashMap<>();
        limits.put("chr1", new double[]{0, 100, 1});
        limits.put("chr2", new double[]{0, 5000, 1});
        Graphics2D g = img.createGraphics();
        try {
            CircularViewPanel.drawIndependentHiCLegend(g, margin, margin, boxW, boxH,
                    "hic.cool", List.of("chr1", "chr2"), limits,
                    HiCTransform.LINEAR, HiCColorScale.Palette.RDYLBU_R, null);
        } finally {
            g.dispose();
        }

        // Coloured pixels exist inside the box (a real ramp, not only text).
        int coloured = 0, darkText = 0;
        for (int y = margin; y < margin + boxH; y++) {
            for (int x = margin; x < margin + boxW; x++) {
                int rgb = img.getRGB(x, y);
                if (saturated(rgb)) coloured++;
                else if (rgb != 0xFFFFFF && ((rgb >> 16) & 0xFF) < 120) darkText++;
            }
        }
        assertTrue("box should contain coloured ramp pixels, found " + coloured, coloured > 200);
        assertTrue("box should contain min/max label text, found " + darkText, darkText > 20);
        // Nothing leaks outside the box (the rounded border's own stroke reaches x+width and
        // y+height, so the inclusive box bounds are [margin, margin+boxW] x [margin, margin+boxH]).
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (x >= margin && x <= margin + boxW && y >= margin && y <= margin + boxH) continue;
                assertEquals("pixel outside the legend box (" + x + "," + y + ") must stay white",
                        0xFFFFFF, img.getRGB(x, y) & 0xFFFFFF);
            }
        }

        // Ramp interior pixels follow the value -> colour mapping for each sector's own limits
        // (row 0 and row barH-1 are the ramp's border strokes, so sample one row inside).
        int barH = 62;
        int barX1 = margin + 4 + 2;
        int barY0 = margin + 17 + 1;
        int barY1 = margin + 17 + 64 + 1;
        assertEquals("chr1 ramp interior top uses chr1's max",
                rampRgb(0, 100, 1, barH), img.getRGB(barX1, barY0 + 1) & 0xFFFFFF);
        assertEquals("chr1 ramp interior bottom uses chr1's min",
                rampRgb(0, 100, barH - 2, barH), img.getRGB(barX1, barY0 + barH - 2) & 0xFFFFFF);
        assertEquals("chr2 ramp interior top uses chr2's own max",
                rampRgb(0, 5000, 1, barH), img.getRGB(barX1, barY1 + 1) & 0xFFFFFF);
        assertEquals("chr2 ramp interior bottom uses chr2's min",
                rampRgb(0, 5000, barH - 2, barH), img.getRGB(barX1, barY1 + barH - 2) & 0xFFFFFF);

        // Each cell carries its own text block (name + numeric min / max at the cell's right).
        int textX0 = margin + 4 + 10 + 2;
        for (int cell = 0; cell < 2; cell++) {
            int top = margin + 17 + cell * 64;
            int dark = 0;
            for (int y = top; y < top + 64; y++) {
                for (int x = textX0; x < margin + 4 + 102; x++) {
                    int rgb = img.getRGB(x, y) & 0xFFFFFF;
                    if (rgb == 0xFFFFFF || saturated(rgb)) continue;
                    int r = (rgb >> 16) & 0xFF;
                    if (r < 160) dark++;
                }
            }
            assertTrue("cell " + cell + " should show its sector label and min/max numbers, dark=" + dark,
                    dark > 15);
        }
    }

    /** Same row formula as the legend cell: row j of a barH-tall ramp. */
    private static int rampRgb(double vmin, double vmax, int j, int barH) {
        double pos = barH > 1 ? j / (double) (barH - 1) : 0.0;
        double t = 1.0 - pos;
        return HiCColorScale.rgb(vmin + (vmax - vmin) * t, vmin, vmax,
                HiCColorScale.Palette.RDYLBU_R, null) & 0xFFFFFF;
    }

    @Test
    public void independentLegendFitsManySectorsInsideBox() {
        int boxW = 110, boxH = 150, margin = 10;
        BufferedImage img = legendImage(boxW, boxH, margin);
        Map<String, double[]> limits = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= 24; i++) {
            names.add("chr" + i);
            limits.put("chr" + i, new double[]{0, 10.0 * i, 1});
        }
        Graphics2D g = img.createGraphics();
        try {
            CircularViewPanel.drawIndependentHiCLegend(g, margin, margin, boxW, boxH,
                    "genome.cool", names, limits,
                    HiCTransform.LINEAR, HiCColorScale.Palette.RDYLBU_R, null);
        } finally {
            g.dispose();
        }
        int coloured = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                boolean inside = x >= margin && x <= margin + boxW && y >= margin && y <= margin + boxH;
                int rgb = img.getRGB(x, y) & 0xFFFFFF;
                if (!inside) {
                    assertEquals("24-sector legend leaked outside the box at " + x + "," + y,
                            0xFFFFFF, rgb);
                } else if (saturated(rgb)) {
                    coloured++;
                }
            }
        }
        assertTrue("all 24 sectors need visible ramps, coloured pixels=" + coloured, coloured > 24 * 10);
    }

    // ------------------------------------------------------------------
    // A5: frozen export snapshot
    // ------------------------------------------------------------------

    @Test
    public void confirmedWarningsUseOneFrozenSnapshot() throws Exception {
        Path dir = Files.createTempDirectory("myigv-export-snapshot");
        File target = dir.resolve("figure.png").toFile();
        SwingUtilities.invokeAndWait(() -> {
            try {
                class SnapshotPanel extends CircularViewPanel {
                    int pending = 1;
                    int submissions;
                    boolean rendered;

                    @Override int pendingCount() { return pending; }

                    @Override String exportWarnings() {
                        // A real panel submits load tasks from exportWarnings() when not frozen;
                        // model that as a submission that flips pending back to 1 (the old bug:
                        // the second check then threw "Still loading regions").
                        if (!isExportFrozen()) {
                            submissions++;
                            pending = 1;
                            return "Loading " + pending + " regions.\n";
                        }
                        return pending > 0 ? "Loading " + pending + " regions.\n"
                                : "7 unresolved regions: track / chr1\n";
                    }

                    @Override public void renderTo(Graphics2D g, int w, int h) {
                        rendered = true;
                        g.setColor(Color.RED);
                        g.fillRect(0, 0, 12, 12);
                    }
                }
                SnapshotPanel panel = new SnapshotPanel();

                // Dialog flow: one loading pass, then freeze the snapshot and wait for loads.
                String warning = panel.exportWarnings();
                assertEquals("Loading 1 regions.\n", warning);
                assertEquals(1, panel.submissions);
                panel.freezeExport();
                try {
                    assertTrue(panel.isExportFrozen());
                    // The waiting dialog observes the one-time load completing.
                    panel.pending = 0;
                    warning = panel.exportWarnings();   // frozen: recompute, no resubmission
                    assertEquals("7 unresolved regions: track / chr1\n", warning);
                    assertEquals("frozen exportWarnings must not submit loads", 1, panel.submissions);
                    assertEquals(0, panel.pendingCount());

                    // User accepted the warning; export must not fail on a second submission.
                    CircularExporter.exportChecked(panel, target, CircularExporter.Format.PNG,
                            200, 200, 300, warning);
                    assertTrue("renderTo should have run", panel.rendered);
                    assertEquals("export must not submit new loads", 1, panel.submissions);
                    assertEquals("export must not leave new pending work", 0, panel.pendingCount());
                    assertTrue("exported file should exist", target.isFile() && target.length() > 50);
                    assertNotNull("exported file should be a readable PNG", ImageIO.read(target));
                } finally {
                    panel.unfreezeExport();
                }
                assertFalse("freeze must be released after export", panel.isExportFrozen());
                // After the export the normal (unfrozen) behaviour returns.
                panel.exportWarnings();
                assertEquals(2, panel.submissions);
            } catch (AssertionError e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void frozenExportStillRejectsUnacceptedWarningsWithoutTouchingTarget() throws Exception {
        Path dir = Files.createTempDirectory("myigv-export-reject");
        File target = dir.resolve("existing.png").toFile();
        Files.writeString(target.toPath(), "original");
        SwingUtilities.invokeAndWait(() -> {
            try {
                class WarnPanel extends CircularViewPanel {
                    int submissions;
                    boolean rendered;

                    @Override int pendingCount() { return 0; }

                    @Override String exportWarnings() {
                        if (!isExportFrozen()) submissions++;
                        return "7 unresolved regions: track / chr1\n";
                    }

                    @Override public void renderTo(Graphics2D g, int w, int h) { rendered = true; }
                }
                WarnPanel panel = new WarnPanel();
                String warning = panel.exportWarnings();
                panel.freezeExport();
                try {
                    // Not accepted -> rejected before rendering; previous file stays intact.
                    assertThrows(IOException.class, () -> CircularExporter.exportChecked(
                            panel, target, CircularExporter.Format.PNG, 200, 200, 300, ""));
                    assertFalse("must not render when warnings are not accepted", panel.rendered);
                    assertEquals("original", Files.readString(target.toPath()));
                    assertEquals(1, panel.submissions);

                    // Accepted with the frozen snapshot -> succeeds and replaces the file.
                    CircularExporter.exportChecked(panel, target, CircularExporter.Format.PNG,
                            200, 200, 300, warning);
                    assertTrue(panel.rendered);
                    assertEquals(1, panel.submissions);
                    assertTrue(target.length() > 50);
                    assertNotNull(ImageIO.read(target));
                } finally {
                    panel.unfreezeExport();
                }
            } catch (AssertionError e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    // ------------------------------------------------------------------
    // A6: mergePdf replaces an existing target
    // ------------------------------------------------------------------

    private static Path tinyPdf(Path dir, String name) throws Exception {
        Path page = dir.resolve(name);
        com.lowagie.text.Document doc =
                new com.lowagie.text.Document(new com.lowagie.text.Rectangle(120, 80));
        try (FileOutputStream fos = new FileOutputStream(page.toFile())) {
            com.lowagie.text.pdf.PdfWriter.getInstance(doc, fos);
            doc.open();
            doc.add(new com.lowagie.text.Phrase("myigv pdf page"));
            doc.close();
        }
        return page;
    }

    @Test
    public void mergePdfReplacesExistingOutput() throws Exception {
        Path dir = Files.createTempDirectory("myigv-merge-pdf");
        Path page = tinyPdf(dir, "page.pdf");
        Path out = dir.resolve("combined.pdf");

        CircularExporter.mergePdf(List.of(page), out);
        assertTrue("first merge should write a PDF", Files.size(out) > 100);

        // Before the fix this threw FileAlreadyExistsException on the second call.
        CircularExporter.mergePdf(List.of(page), out);
        assertTrue("second merge should replace the PDF, not fail", Files.size(out) > 100);

        try (com.lowagie.text.pdf.PdfReader reader =
                     new com.lowagie.text.pdf.PdfReader(out.toString())) {
            assertEquals(1, reader.getNumberOfPages());
        }
        try (var files = Files.list(dir)) {
            assertTrue("no temporary merge files should be left behind",
                    files.noneMatch(p -> p.getFileName().toString().startsWith("merge-")));
        }
    }
}
