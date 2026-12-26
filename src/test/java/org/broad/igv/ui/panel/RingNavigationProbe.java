package org.broad.igv.ui.panel;

import org.broad.igv.Globals;
import org.broad.igv.feature.BasicFeature;
import org.broad.igv.feature.FeatureDB;
import org.broad.igv.feature.genome.Genome;
import org.broad.igv.ui.IGV;

/** Called in batch mode on the EDT by DesktopSessionProbe. */
public final class RingNavigationProbe {
    public static void check(IGV app, Genome genome, CircularViewPanel panel) {
        var jun = new BasicFeature("chr1", 58780790, 58784047);
        jun.setName("JUN");
        FeatureDB.addFeature(jun, genome);
        var pane = app.getContentPane();
        pane.setViewMode(false,true);
        var frame = FrameManager.getDefaultFrame();
        var bar = pane.getCommandBar();
        bar.searchByLocus("chr1:212320001-212400000");
        expect(panel, genome, "chr1",212320000,212400000);
        bar.searchByLocus("JUN");
        if (frame.getOrigin() > 58780790 || frame.getEnd() < 58784047 || frame.getEnd()-frame.getOrigin()>100000)
            throw new AssertionError("JUN failed to resolve");
        expect(panel,genome,"chr1",Math.round(frame.getOrigin()),Math.round(frame.getEnd()));
        frame.setChromosomeName(Globals.CHR_ALL,true);
        expect(panel,genome,"chr1",0,248956422);
        bar.searchByLocus("chr2:11001-23000");
        expect(panel,genome,"chr2",11000,23000);
        pane.setViewMode(true,true);
        bar.searchByLocus("JUN");
        expect(panel,genome,"chr1",Math.round(frame.getOrigin()),Math.round(frame.getEnd()));
        // The circular window can subsequently be zoomed independently of the linear one.
        panel.showLocus("chr1",58781000,58782300);
        System.out.println("Verified circular-only coordinate → JUN → All → chr2 → dual-view JUN");
    }

    public static void expect(CircularViewPanel panel, Genome genome, String chr, long start, long end) {
        var sector=panel.exportSectors(genome).stream().filter(c->chr.equals(c.name)).findFirst().orElseThrow();
        if(sector.viewStart!=start || sector.viewEnd!=end)
            throw new AssertionError("Expected "+chr+" "+start+"-"+end+", got "+sector.viewStart+"-"+sector.viewEnd);
    }
}
