package org.broad.igv.util;

import org.broad.igv.feature.GeneSearchIndex;
import org.broad.igv.hic.*;
import org.broad.igv.ui.action.SearchCommand;
import org.junit.Test;
import org.broad.igv.ui.panel.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.*;

public class MyIgvRegressionTest {
    @Test public void regularizedFastaDoesNotReplaceLocalFiles() throws Exception {
        Path dir = Files.createTempDirectory("myigv-fasta");
        Path source = Files.writeString(dir.resolve("ref.fa"), ">example\nACGT\nAA\nCCC\nTT\n");
        Path sibling = Files.writeString(dir.resolve("ref.regularized.fa"), "user file");
        Path oldIndex = Files.writeString(dir.resolve("ref.fa.fai"), "old index");
        String[] files = org.broad.igv.feature.genome.fasta.FastaUtils.ensureIndexed(source.toString(), oldIndex.toString());
        assertEquals("user file", Files.readString(sibling));
        assertEquals("old index", Files.readString(oldIndex));
        assertTrue(Path.of(files[0]).startsWith(DerivedFiles.directory()));
        assertTrue(Files.readString(Path.of(files[1])).startsWith("example\t11\t"));
    }

    private static final String GTF = "chr1\tdemo\tgene\t101\t200\t.\t+\t.\tgene_id \"A1\"; gene_name \"DUP\";\n"
            + "chr2\tdemo\tgene\t301\t400\t.\t+\t.\tgene_id \"A2\"; gene_name \"DUP\";\n";

    @Test public void duplicateSymbolsKeepTheirLoci() {
        var idx = new GeneSearchIndex("data:text/plain," + java.net.URLEncoder.encode(GTF, StandardCharsets.UTF_8), "fixture");
        idx.build();
        assertTrue(idx.isReady());
        assertEquals(2, idx.exact("DUP").size());
        assertEquals(2, idx.prefix("du", 10).size());
        assertEquals("chr2", idx.exact("A2").get(0).getChr());
        assertEquals(300, idx.exact("A2").get(0).getStart());
    }

    @Test public void mixedLoci() {
        assertArrayEquals(new String[]{"EGFR","chr1:1,000-2,000","gene:ABC","TP53"},
                SearchCommand.separateQueries("EGFR, chr1:1,000-2,000;gene:ABC,TP53").split("\\s+"));
    }

    @Test public void protectsOlderSiblingAndStaleIndex() throws Exception {
        Path dir = Files.createTempDirectory("annotations");
        Path plain = dir.resolve("genes.gtf"), gz = dir.resolve("genes.gtf.gz");
        Files.writeString(plain, GTF);
        try (var out = new GZIPOutputStream(Files.newOutputStream(gz))) { out.write(GTF.replace("A1","B1").getBytes(StandardCharsets.UTF_8)); }
        String unpacked = GzipUtils.decompressToSibling(gz.toString());
        assertTrue(Files.readString(Path.of(unpacked)).contains("B1"));
        assertEquals(GTF, Files.readString(plain));
        Path old = dir.resolve("genes.gtf.idx");
        Files.writeString(old,"corrupt");
        String prepared = AutoIndexer.ensureSortedAndIndexed(plain.toString(), null);
        assertNotEquals(plain.toString(), prepared);
        assertEquals("corrupt", Files.readString(old));
        assertTrue(Files.size(Path.of(prepared+".idx")) > 10);
    }

    @Test public void staleIndexWithValidHeaderIsNotReused() throws Exception {
        Path dir = Files.createTempDirectory("stale-index");
        Path source = Files.writeString(dir.resolve("input.gtf"), GTF);
        assertEquals(source.toString(), AutoIndexer.ensureSortedAndIndexed(source.toString(), null));
        Path index = dir.resolve("input.gtf.idx");
        byte[] original = Files.readAllBytes(index);
        long stamp = Files.getLastModifiedTime(source).toMillis();
        Files.writeString(source, GTF.replace("chr2","chr3"));
        // Simulate copying a newer-looking sidecar for an older, equally sized file.
        Files.setLastModifiedTime(source,java.nio.file.attribute.FileTime.fromMillis(stamp+3000));
        Files.setLastModifiedTime(index,java.nio.file.attribute.FileTime.fromMillis(stamp+6000));
        String prepared = AutoIndexer.ensureSortedAndIndexed(source.toString(),null);
        assertNotEquals(source.toString(),prepared);
        assertEquals(prepared,AutoIndexer.ensureSortedAndIndexed(source.toString(),null));
        assertArrayEquals(original,Files.readAllBytes(index));
        var checked = htsjdk.tribble.index.IndexFactory.loadIndex(prepared+".idx");
        assertTrue(checked.containsChromosome("chr3"));
        assertFalse(checked.containsChromosome("chr2"));
    }

    @Test public void validTabixStaysInPlace() throws Exception {
        Path dir = Files.createTempDirectory("valid-tabix");
        Path source = dir.resolve("genes.gtf.gz");
        var creator = new htsjdk.tribble.index.tabix.TabixIndexCreator(htsjdk.tribble.index.tabix.TabixFormat.GFF);
        long end;
        try (var out = new htsjdk.samtools.util.BlockCompressedOutputStream(source.toFile())) {
            creator.addFeature(new org.broad.igv.feature.BasicFeature("chr1",101,200),out.getFilePointer());
            out.write((GTF.lines().findFirst().orElseThrow()+"\n").getBytes(StandardCharsets.UTF_8));
            end = out.getFilePointer();
        }
        creator.finalizeIndex(end).write(dir.resolve("genes.gtf.gz.tbi"));
        assertEquals(source.toString(),AutoIndexer.ensureSortedAndIndexed(source.toString(),null));
    }

    @Test public void brokenTabixDoesNotBlockRecovery() throws Exception {
        Path dir = Files.createTempDirectory("broken-tabix");
        Path source = dir.resolve("genes.gtf.gz");
        try (var out = new htsjdk.samtools.util.BlockCompressedOutputStream(source.toFile())) {
            out.write(GTF.getBytes(StandardCharsets.UTF_8));
        }
        Path index = Files.writeString(dir.resolve("genes.gtf.gz.tbi"),"bad tabix");
        String plain = AutoIndexer.ensureSortedAndIndexed(source.toString(),null);
        assertNotEquals(source.toString(),plain);
        assertEquals(GTF,Files.readString(Path.of(plain)));
        assertTrue(Files.size(Path.of(plain+".idx"))>0);
        assertEquals("bad tabix",Files.readString(index));
    }

    @Test public void truncatedGzipDoesNotPublishPartialResults() throws Exception {
        Path dir = Files.createTempDirectory("truncated-gzip");
        Path source = dir.resolve("genes.gtf.gz");
        try (var out = new GZIPOutputStream(Files.newOutputStream(source))) { out.write(GTF.getBytes(StandardCharsets.UTF_8)); }
        byte[] complete = Files.readAllBytes(source);
        Files.write(source,Arrays.copyOf(complete,complete.length-6));
        Path cached = DerivedFiles.output(source.toFile(),"genes.gtf").toPath();
        assertEquals(source.toString(),GzipUtils.decompressToSibling(source.toString()));
        assertFalse(Files.exists(cached));
        Files.write(source,complete);
        assertEquals(GTF,Files.readString(Path.of(GzipUtils.decompressToSibling(source.toString()))));
    }

    @Test public void commonHiCScale() {
        HiCData data = new HiCData(new String[]{"chr1","chr1","chr1","chr2","chr2","chr2"},
                new int[]{0,100,200,0,100,200},new int[]{100,200,300,100,200,300},
                new int[]{0,1,2,2,3,4,4},new int[]{1,2,4,5},new double[]{5,10,5,100});
        double[] common = null;
        for (String chr : Arrays.asList("chr1","chr2")) {
            common = HiCRenderer.unionLimits(common, HiCRenderer.colorLimits(data,chr,0,300,300,
                    Double.NaN, Double.NaN, HiCTransform.LINEAR));
        }
        assertArrayEquals(new double[]{0,100,5}, common, 0);
    }

    @Test public void signalMathAndComparisons() {
        var rows=java.util.List.of(new float[]{3,0,Float.NaN},new float[]{1,0,4});
        var result=FigureMath.combine(rows,FigureMath.Operation.MEAN_SEM,1);
        assertArrayEquals(new float[]{2,0,4},result.mean(),1e-5f);
        assertEquals(1,result.error()[0],1e-5);
        assertEquals(1,FigureMath.combine(rows,FigureMath.Operation.LOG2_RATIO,1).mean()[0],0);
        assertTrue(Float.isNaN(FigureMath.combine(rows,FigureMath.Operation.RATIO,1).mean()[1]));
        var x=new FigureMath.Matrix(100,0,new int[]{0,100,200},new double[][]{{1,10},{10,1}});
        var y=new FigureMath.Matrix(100,0,new int[]{0,100,200},new double[][]{{1,2},{2,1}});
        var split=FigureMath.compare(x,y,FigureMath.Contact.SPLIT,1);
        assertEquals(10,split.values()[0][1],0);assertEquals(2,split.values()[1][0],0);
        assertEquals(8,FigureMath.compare(x,y,FigureMath.Contact.A_MINUS_B,1).values()[1][0],0);
        assertThrows(IllegalArgumentException.class,()->FigureMath.compare(x,
            new FigureMath.Matrix(100,1,new int[]{1,100,200},y.values()),FigureMath.Contact.SPLIT,1));
    }

    @Test public void imageFormats() throws Exception {
        Path dir=Files.createTempDirectory("formats");
        CircularExporter.Figure f=new CircularExporter.Figure() {
            public java.awt.Color getBackground(){return java.awt.Color.WHITE;}
            public void renderTo(java.awt.Graphics2D g,int w,int h) {
                g.setColor(java.awt.Color.RED);g.fillRect(20,20,10,10);
            }
        };
        for(var format:CircularExporter.Format.values()) {
            Path file=dir.resolve(format.name()+"."+format.extension);
            CircularExporter.export(f,file.toFile(),format,160,120,300);
            assertTrue(Files.size(file)>50);
            if(format!=CircularExporter.Format.PDF && format!=CircularExporter.Format.SVG) {
                var img=javax.imageio.ImageIO.read(file.toFile());
                assertEquals(java.awt.Color.RED.getRGB(),img.getRGB(22,22));
                assertEquals(format==CircularExporter.Format.PNG_ALPHA?0:255,img.getRGB(0,0)>>>24);
            }
        }
    }
}
