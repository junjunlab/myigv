package org.broad.igv.ui.panel;

import org.broad.igv.data.BasicScore;
import org.broad.igv.feature.LocusScore;
import org.broad.igv.track.DataSourceTrack;
import org.broad.igv.track.LoadedDataInterval;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class AsyncMyIgvRegressionTest {
    private static <T> T onEdt(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static CircularViewPanel.ChrInfo window(int start) {
        return new CircularViewPanel.ChrInfo("chr1", 1000000, 1, List.of(), Color.BLACK, start, start+3000);
    }

    @Test(timeout=20000) public void rapidZoomSkipsObsoleteWindowsButKeepsBothFacets() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger();
        DataSourceTrack track = new DataSourceTrack(null,"test","test",null) {
            @Override public boolean isVisible() { return true; }
            @Override public LoadedDataInterval<List<LocusScore>> getSummaryScores(String chr, int a, int b, int zoom) {
                if (reads.incrementAndGet() == 1) {
                    started.countDown();
                    try { if (!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Read timeout"); }
                    catch (InterruptedException e) { throw new IllegalStateException(e); }
                }
                return new LoadedDataInterval<>(chr,a,b,zoom,List.of(new BasicScore(a,b,a)));
            }
        };
        CircularViewPanel panel = onEdt(() -> {
            var p = new CircularViewPanel();
            p.setRingTracks(List.of(track));
            assertNull(p.binsFor(track,window(10)));
            return p;
        });
        var left = window(20000);
        var right = window(60000);
        try {
            assertTrue(started.await(5,TimeUnit.SECONDS));
            onEdt(() -> {
                for (int i=1; i<=500; i++) {
                    var region=window(i*30);
                    panel.retainCurrentWindows(List.of(region));
                    assertNull(panel.binsFor(track,region));
                }
                panel.retainCurrentWindows(List.of(left,right));
                assertNull(panel.binsFor(track,left));
                assertNull(panel.binsFor(track,right));
                assertEquals(2,panel.pendingCount());
                return null;
            });
        } finally { release.countDown(); }
        long end = System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while (onEdt(panel::pendingCount)>0 && System.nanoTime()<end) Thread.sleep(10);
        onEdt(() -> {
            assertEquals(0,panel.pendingCount());
            assertEquals(20000,panel.binsFor(track,left)[0],0);
            assertEquals(60000,panel.binsFor(track,right)[0],0);
            assertEquals(3,reads.get());
            return null;
        });
    }

    @Test public void pendingOrFailedExportPreservesPreviousFile() throws Exception {
        var dir = Files.createTempDirectory("myigv-export");
        var file = Files.writeString(dir.resolve("previous.png"),"original");
        onEdt(() -> {
            class DelayedPanel extends CircularViewPanel {
                int loading = 1;
                boolean failed, rendered;
                @Override int pendingCount() { return loading; }
                @Override String exportWarnings() { return failed ? "Hi-C read error" : ""; }
                @Override public void renderTo(Graphics2D g, int w, int h) {
                    rendered=true;
                    failed=true;
                }
            }
            var panel = new DelayedPanel();
            var format = CircularExporter.Format.PNG;
            assertThrows(IOException.class, () -> CircularExporter.export(panel,file.toFile(),format,200,200,300));
            assertFalse(panel.rendered);
            panel.loading=0;
            assertThrows(IOException.class, () -> CircularExporter.export(panel,file.toFile(),format,200,200,300));
            assertTrue(panel.rendered);
            assertEquals("original",Files.readString(file));
            try (var entries=Files.list(dir)) { assertEquals(1, entries.count()); }
            return null;
        });
    }
}
