package org.broad.igv.ui.panel;

import org.junit.Test;
import org.broad.igv.hic.*;
import org.broad.igv.feature.Chromosome;
import org.broad.igv.feature.genome.*;
import static org.broad.igv.ui.panel.FigureMath.*;
import static org.broad.igv.ui.panel.FigureGrid.*;
import static org.junit.Assert.*;
import java.awt.Color;
import java.nio.file.*;
import java.util.*;
import javax.swing.SwingUtilities;

public class FigureMyIgvRegressionTest {
    @Test public void reportEachBadRegionOnce() {
        var manager = GenomeManager.getInstance();
        var previous = manager.getCurrentGenome();
        try {
            manager.setCurrentGenomeForTest(new Genome("grid", new ArrayList<>(List.of(new Chromosome(0,"chr1",10000)))));
            var settings = new Settings(1,20,14,0,Align.REGION,false,true,Transform.RAW,Operation.INDIVIDUAL,Style.LINE,
                    0,1,Contact.INDIVIDUAL,0,Normalization.AS_STORED,1,1,0,false,"","SansSerif",200,100,
                    HiCColorScale.Palette.VIRIDIS,"","",8,28,Details.defaults());
            List<String> missing = new ArrayList<>();
            var regions = FigureGrid.regions("chr1:5-100\nchr1:10001-20000",settings,missing);
            assertEquals(1, regions.size());
            assertEquals("chr1:5-100", regions.get(0).locus());
            assertEquals(List.of("chr1:10001-20000"),missing);
        } finally { manager.setCurrentGenomeForTest(previous); }
    }

    @Test public void missingHeatmapCellsAndInvalidWindows() throws Exception {
        var state = new CircularProject();
        state.settings = new CircularViewPanel.CircularSettings();
        var layer = new CircularViewPanel.CircularLayer(CircularViewPanel.CircularLayer.Kind.HEATMAP,
                "Heatmap", "values.bed");
        layer.heatmap = new CircularViewPanel.GenomicHeatmap(2, 0, 1, List.of(
                new CircularViewPanel.HeatRow("chr1", 0, 10, new double[]{1, Double.NaN})));
        state.layers.add(layer);
        state.order.add("layer/0");
        Path file = Files.createTempFile("ragged", ".json");
        state.write(file);
        assertFalse(Files.readString(file).contains("NaN"));
        assertTrue(Double.isNaN(CircularProject.read(file).layers.get(0).heatmap.rows.get(0).vals[1]));
        state.windows.put("chr1", new double[]{Double.NaN, 100});
        state.write(file);
        assertThrows(java.io.IOException.class, () -> CircularProject.read(file));
    }

    @Test public void circularCoordinates() {
        var genome = new Genome("circle", List.of(new Chromosome(0, "chr1", 100)));
        var locus = CircularViewPanel.resolveLocus(genome, "chr1:1-100");
        assertEquals(0, locus.getStart());
        assertEquals(100, locus.getEnd());
        assertNull(CircularViewPanel.resolveLocus(genome, "chr1:0-50"));
        assertNull(CircularViewPanel.resolveLocus(genome, "chr1:90-101"));
    }

    @Test public void circularRoundTrip() throws Exception {
        Path dir=Files.createTempDirectory("circular");
        SwingUtilities.invokeAndWait(()->{
            try {
                CircularViewPanel panel=new CircularViewPanel();
                panel.getSettings().centerTitle="Sample";
                panel.getSettings().gapDeg=4.5;
                var layer=panel.addLinksLayer("links","links.bedpe",
                        List.of(new CircularViewPanel.RingLink("chr1",10,20,"chr2",40,65)));
                layer.overrideColor=new Color(43,71,100,217);
                layer.minimumScore=1.5;
                var labels=panel.addLabelsLayer("labels","labels.bed",List.of(new CircularViewPanel.LabelRow("chr1",10,20,"XYZ")));
                var rows=new ArrayList<Object>(List.of(labels,layer));
                var state=CircularProject.capture(panel,rows,false);
                Path file=dir.resolve("test.json");
                state.write(file);
                panel.removeLayer(layer);panel.removeLayer(labels);
                panel.getSettings().centerTitle="";
                CircularProject.read(file).restore(panel,rows,new ArrayList<>());
                assertEquals("Sample",panel.getSettings().centerTitle);
                assertEquals(4.5,panel.getSettings().gapDeg,0);
                assertEquals(2,panel.getLayers().size());
                assertEquals("labels",((CircularViewPanel.CircularLayer)rows.get(0)).name);
                var restored=panel.getLayers().get(0);
                assertEquals(layer.overrideColor,restored.overrideColor);
                assertEquals("chr2",restored.links.get(0).chr2);
                assertEquals(1.5,restored.minimumScore,0);
                assertNotSame(restored,CircularProject.duplicate(restored));
                Files.writeString(file,"{}");
                assertThrows(java.io.IOException.class,()->CircularProject.read(file));
            }catch(Exception e){throw new RuntimeException(e);}
        });
    }
    @Test public void matrixAndGrid() throws Exception {
        int n=64;
        String[] chr=new String[n]; Arrays.fill(chr,"chr1");
        int[] start=new int[n],end=new int[n],offset=new int[n+1],index=new int[n*n];
        double[] values=new double[n*n];
        for(int i=0;i<n;i++) {
            start[i]=i*100;end[i]=start[i]+100;offset[i]=i*n;
            for(int j=0;j<n;j++) {
                index[i*n+j]=j;
                values[i*n+j]=(i/16==j/16?80:28)/(1+Math.abs(i-j)*0.24);
            }
        }
        offset[n]=n*n;
        var data=new HiCData(chr,start,end,offset,index,values);
        Matrix matrix=FigureMath.read(data,"chr1",0,6400,100,Normalization.AS_STORED);
        assertEquals(64,matrix.values().length);
        assertEquals(1500,matrix.edges()[15]);
        Matrix norm=FigureMath.read(data,"chr1",0,6400,100,Normalization.WINDOW_OE);
        assertEquals(1,norm.values()[0][0],1e-6);
        List<Facet> panels=new ArrayList<>();
        for(int k=0;k<2;k++) {
            Row contact=new Row("Contacts",Color.BLUE);contact.matrix=matrix;contact.hi=80;
            Row signal=new Row("Signal",new Color(20,122,118));float[] curve=new float[400];
            for(int j=0;j<400;j++)curve[j]=(float)(Math.pow(Math.sin(j/30.0+k),8)*(0.7+0.1*Math.cos(j)));
            signal.series(new Series(curve,new float[400]),signal.color);
            Row arcs=new Row("Loops",new Color(166,78,47));arcs.arcs=List.of(new Arc(.1,.4,2),new Arc(.3,.85,3));
            Row genes=new Row("Models",Color.DARK_GRAY);genes.models=List.of(new Model(.1,.8,"DEMO",false,List.of(new double[]{.12,.2},new double[]{.61,.73})));
            panels.add(new Facet(new Region("Panel "+(k+1),"chr1",0,6400,false),List.of(contact,signal,arcs,genes)));
        }
        var settings=new Settings(2,22,14,0,Align.REGION,false,true,Transform.RAW,Operation.INDIVIDUAL,Style.AREA,
                0,1,Contact.INDIVIDUAL,100,Normalization.AS_STORED,1,1,0,false,"Synthetic example","SansSerif",88,100,HiCColorScale.Palette.VIRIDIS,"","",8,28,Details.defaults());
        FigureGrid grid=new FigureGrid(settings,panels);
        grid.shareRanges();
        Path file=Path.of("build","reports","figure-regression.png");
        Files.createDirectories(file.getParent());
        CircularExporter.export(grid,file.toFile(),CircularExporter.Format.PNG,960,680,150);
        assertTrue(Files.size(file)>2000);
    }

    @Test public void circularContactRoundTripAcrossZoomAndChromosomes() throws Exception {
        Path file = Path.of("../GSE280419_HiC_AID_0h.hic").toAbsolutePath();
        org.junit.Assume.assumeTrue(Files.isRegularFile(file));
        try (var source = HiCFileReader.load(file.toString())) {
            var track = new HiCTrack(new org.broad.igv.util.ResourceLocator(file.toString()), source);
            var panel = new CircularViewPanel();
            var colors = new HashSet<Integer>();
            int[] reference = null;
            for (int step = 0; step < 25; step++) {
                int phase = step % 4;
                int bin = phase == 0 ? 100000 : phase == 1 ? 50000 : 25000;
                String first = phase == 2 ? "chr3" : "chr1";
                int begin = 10000000 + phase * 500000;
                var sectors = List.of(
                        new CircularViewPanel.ChrInfo(first,source.getChromosomeLength(first),1,List.of(),Color.BLUE,
                                begin,begin+bin*100),
                        new CircularViewPanel.ChrInfo("chr2",source.getChromosomeLength("chr2"),1,List.of(),Color.GREEN,
                                begin,begin+bin*100));
                track.setForcedResolution(bin);
                var image = new java.awt.image.BufferedImage(384,384,java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                try {
                    panel.drawHiCRing(g,192,192,82,177,sectors,CircularViewPanel.computeSectors(sectors,3),
                            track,panel.getRingConfig(track));
                } finally { g.dispose(); }
                int[] pixels = image.getRGB(0,0,384,384,null,0,384);
                if (step == 0) {
                    reference = pixels;
                    assertTrue(Arrays.stream(pixels).distinct().count()>8);
                } else if (phase == 0) assertArrayEquals(reference,pixels);
                colors.add(Arrays.hashCode(pixels));
                if (step == 11) panel.refreshSources(); // also verify a full cache rebuild
            }
            assertEquals(4,colors.size());
            assertFalse(source.hasReadErrors());
        }
    }

    @Test public void localContactFixtures() throws Exception {
        Path first=Path.of("../GSE280419_HiC_AID_0h.hic");
        Path second=Path.of("../GSE280419_HiC_AID_48h.hic");
        org.junit.Assume.assumeTrue(Files.isRegularFile(first)&&Files.isRegularFile(second));
        try (var a=HiCFileReader.load(first.toAbsolutePath().toString());
             var b=HiCFileReader.load(second.toAbsolutePath().toString())) {
            for (var norm:List.of(Normalization.AS_STORED, Normalization.KR, Normalization.VC, Normalization.VC_SQRT, Normalization.SCALE)){
                var x=FigureMath.read(a,"chr1",10000000,20000000,100000,norm);
                var y=FigureMath.read(b,"chr1",10000000,20000000,100000,norm);
                var split=compare(x,y,Contact.SPLIT,1);
                assertTrue(split.values().length>=100);
                assertTrue(Arrays.stream(x.values()).flatMapToDouble(Arrays::stream).anyMatch(v->v>0));
                assertTrue(Arrays.stream(y.values()).flatMapToDouble(Arrays::stream).anyMatch(v->v>0));
                if(norm==Normalization.KR) {
                    Row row=new Row("0 h upper  /  48 h lower",Color.BLUE);row.matrix=split;
                    row.hi=Arrays.stream(split.values()).flatMapToDouble(Arrays::stream).filter(Double::isFinite).sorted().skip(9700).findFirst().orElse(1);
                    var config=new Settings(1,20,14,0,Align.REGION,false,true,Transform.RAW,Operation.INDIVIDUAL,Style.LINE,
                            0,1,Contact.SPLIT,100000,norm,1,1,0,false,"Hi-C comparison","SansSerif",200,100,HiCColorScale.Palette.VIRIDIS,"","",8,28,Details.defaults());
                    var grid=new FigureGrid(config,List.of(new Facet(new Region("hg38","chr1",10000000,20000000,false),List.of(row))));
                    Files.createDirectories(Path.of("build/reports"));
                    CircularExporter.export(grid,Path.of("build/reports/hic-comparison.png").toFile(),CircularExporter.Format.PNG,720,844,150);
                }
            }
        }
    }
    @Test public void localBigWig() throws Exception {
        Path file=Path.of("../Scr_R1_IP.bw").toAbsolutePath();
        org.junit.Assume.assumeTrue(Files.isRegularFile(file));
        var genome=new Genome("hg38",new ArrayList<>(List.of(new Chromosome(0,"chr1",248956422))));
        var reader=new org.broad.igv.ucsc.bb.BBFile(file.toString(),genome);
        var source=new org.broad.igv.ucsc.bb.BBDataSource(reader,genome);
        var locator=new org.broad.igv.util.ResourceLocator(file.toString());
        var track=new org.broad.igv.track.DataSourceTrack(locator,"ctrl","signal",source);
        var other=new org.broad.igv.track.DataSourceTrack(locator,"exp","signal",source);
        var panel=new CircularViewPanel();
        assertNotEquals(panel.trackKey(track),panel.trackKey(other));
        assertNotSame(panel.getRingConfig(track),panel.getRingConfig(other));
        String before=panel.trackKey(track);
        track.setName("renamed");assertEquals(before,panel.trackKey(track));
        var values=org.broad.igv.track.SignalBins.read(track,"chr1",1000000,3000000,7,600);
        int finite=0;
        for(float v:values) if(Float.isFinite(v) && v!=0)finite++;
        assertTrue("No signal in fixture",finite>0);
    }
}
