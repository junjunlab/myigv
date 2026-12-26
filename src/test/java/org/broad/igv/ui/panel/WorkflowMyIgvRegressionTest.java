package org.broad.igv.ui.panel;

import org.broad.igv.bedpe.BedPEFeature;
import org.broad.igv.hic.HiCData;
import org.broad.igv.hic.HiCTrack.LegendPosition;
import org.junit.Test;
import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;
import static org.broad.igv.ui.panel.FigureMath.*;
import static org.broad.igv.ui.panel.FigureGrid.*;

public class WorkflowMyIgvRegressionTest {
    @Test public void palettesAndBatchNames() {
        var c=TrackPropertiesDialog.Colors.OKABE_ITO;
        assertNotEquals(c.at(0,null),c.at(1,null));
        assertEquals(c.at(0,null),c.at(8,null));
        assertEquals("2 • X{n}",TrackPropertiesDialog.expand("{n} • {name}",1,"X{n}"));
    }

    private HiCData source(int... bp) {
        return new HiCData(new String[]{"chr1"},new int[]{0},new int[]{bp[0]},new int[]{0,0},new int[0],new double[0]){
            public List<Integer> getResolutions(){return Arrays.stream(bp).boxed().toList();}
        };
    }

    @Test public void chooseOnlyCommonResolutions() {
        List<org.broad.igv.hic.HiCSource> inputs=List.of(source(100,500,1000),source(2000,500,100));
        assertEquals(500,commonResolution(inputs,70000,0));
        assertEquals(100,commonResolution(inputs,30000,0));
        assertEquals(100,commonResolution(inputs,70000,100));
        assertThrows(IllegalArgumentException.class,()->commonResolution(inputs,30000,1000));
        assertThrows(IllegalArgumentException.class,()->commonResolution(List.of(source(1),source(2)),10,0));
    }

    @Test public void multiSampleMeanRequiresAllReplicates() {
        var m=new Matrix(10,0,new int[]{0,10,20},new double[][]{{0,3},{3,4}});
        var b=new Matrix(10,0,m.edges(),new double[][]{{2,6},{6,Double.NaN}});
        var c=new Matrix(10,0,m.edges(),new double[][]{{4,9},{9,2}});
        updateMean(updateMean(m,b,2),c,3);
        assertArrayEquals(new double[]{2,6},m.values()[0],0);
        assertTrue(Double.isNaN(m.values()[1][1]));
        assertThrows(IllegalArgumentException.class,()->updateMean(m,new Matrix(10,0,new int[]{0,9,20},c.values()),4));
    }

    @Test public void partialBinsRespectOrientationAndPanelOrder() {
        int[] edges={9,10,20,21};
        assertArrayEquals(new int[]{0,1,1,1,1,1,1,1,1,1,1,2},pixelBins(edges,12,false));
        assertArrayEquals(new int[]{2,1,1,1,1,1,1,1,1,1,1,0},pixelBins(edges,12,true));
        assertEquals("Z",letter(25));assertEquals("AA",letter(26));assertEquals("BH",letter(59));
    }

    @Test public void settingsAndLoopBoundaries() {
        Properties p=new Properties();
        p.setProperty("Loop min bp","20");p.setProperty("Loop max bp (0 off)","50");
        p.setProperty("Columns","3");p.setProperty("Signal bins","1200");
        p.setProperty("Genomic axis","true");p.setProperty("Signal colors","PAIRED");
        Settings cfg=FigureBatch.settings(p,true);
        assertEquals(3,cfg.columns());assertEquals(1,FigureBatch.settings(p,false).columns());
        assertEquals(1200,cfg.details().bins());assertTrue(cfg.details().axis());
        assertEquals(TrackPropertiesDialog.Colors.PAIRED,cfg.details().colors());
        for(int i:new int[]{19,20,50,51}) assertEquals(i>=20 && i<=50,cfg.details().accepts(i));
        p.setProperty("Loop min bp","51");
        assertThrows(IllegalArgumentException.class,()->FigureBatch.settings(p,true));
        p.clear();p.setProperty("Comparison","MEAN");
        assertThrows(IllegalArgumentException.class,()->FigureBatch.settings(p,true));
        p.clear();p.setProperty("Signal bins","0");
        assertThrows(IllegalArgumentException.class,()->FigureBatch.settings(p,true));
        p.clear();p.setProperty("Shared ranges","maybe");
        assertThrows(IllegalArgumentException.class,()->FigureBatch.settings(p,true));
    }

    @Test public void sharedFacetsUseLargestSpan() {
        var panels=List.of(new Region("one","chr1",1,10,false),new Region("two","chr2",600,700,true));
        var p=new Properties();
        assertEquals(0,gridSpan(panels,FigureBatch.settings(p,true)));
        p.setProperty("Shared ranges","true");
        assertEquals(100,gridSpan(panels,FigureBatch.settings(p,true)));
    }

    @Test public void largeLoopAnchorDoesNotWrap() {
        var loop=new BedPEFeature("chr1",1500000000,1500000100,"chr1",1900000000,1900000100);
        assertEquals(1500000050,loop.getMidStart(),0);
        assertEquals(1900000050,loop.getMidEnd(),0);
    }

    @Test public void layerDraftAndSessionRoundTrip() throws Exception {
        var file=Files.createTempDirectory("legend").resolve("plot.json");
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=new CircularViewPanel();
                var a=panel.setHeatmapLayer("Same","a",new CircularViewPanel.GenomicHeatmap(1,0,1,List.of()));
                var b=panel.setHeatmapLayer("Same","b",new CircularViewPanel.GenomicHeatmap(1,0,1,List.of()));
                List<Object> rows=new ArrayList<>(List.of(a,b));
                var model=RingLayerEditor.draft(panel,rows);
                model.setValueAt(false,0,0);model.setValueAt(true,0,1);
                assertFalse(model.isCellEditable(0,0));
                assertTrue(a.visible);
                model.setValueAt(LegendPosition.BOTTOM_LEFT,1,4);
                RingLayerEditor.apply(panel,rows,model);
                assertFalse(a.visible);assertTrue(a.locked);assertTrue(b.visible);
                CircularProject.capture(panel,rows,false).write(file);
                var saved=CircularProject.read(file);
                assertNull(saved.layers.get(0).legend);
                assertEquals(LegendPosition.BOTTOM_LEFT,saved.layers.get(1).legend);
            } catch(Exception ex){throw new AssertionError(ex);}
        });
    }
}
