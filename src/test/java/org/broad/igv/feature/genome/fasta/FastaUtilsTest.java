/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2007-2015 Broad Institute
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.broad.igv.feature.genome.fasta;

import org.broad.igv.AbstractHeadlessTest;
import org.broad.igv.exceptions.DataLoadException;
import org.broad.igv.feature.genome.Genome;
import org.broad.igv.feature.genome.GenomeManager;
import org.broad.igv.feature.genome.load.GenomeLoader;
import org.broad.igv.util.TestUtils;
import org.junit.Ignore;
import org.junit.Test;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertNotNull;
import static junit.framework.Assert.assertTrue;

/**
 * User: jacob
 * Date: 2013-Mar-01
 */
public class FastaUtilsTest extends AbstractHeadlessTest {

    @Test
    public void testCreateIndex_01() throws Exception {
        String inPath = TestUtils.DATA_DIR + "fasta/ecoli_out.padded2.fasta";
        String outPath = tstCreateIndex(inPath);

        FastaIndex index = new FastaIndex(outPath);
        assertEquals(1, index.getSequenceNames().size());
        String contig = "NC_000913_bb";
        assertNotNull(index.getIndexEntry(contig));
    }

    public void tstCreateIndex_02(String inPath) throws Exception {
        String outPath = tstCreateIndex(inPath);

        FastaIndex index = new FastaIndex(outPath);
        assertEquals(2, index.getSequenceNames().size());
        String tA = "my:testA";
        String tG = "my:testG";
        String[] contigs = {tA, tG};
        for (String contig : contigs) {
            assertNotNull(index.getIndexEntry(contig));
        }

        FastaIndex.FastaSequenceIndexEntry entry = index.getIndexEntry(tA);
        int tAbasesPL = 58;

        //We assume that the test file will have LF line endings
        //regardless of the platform it's on. May change this in the future.
        //git default checkouts may change line endings
        int bytesAtEnd = TestUtils.getBytesAtEnd(inPath);

        int tAbytesPL = tAbasesPL + bytesAtEnd;

        assertEquals(tAbasesPL, entry.getBasesPerLine());
        assertEquals(tAbytesPL, entry.getBytesPerLine());
        assertEquals(9 + bytesAtEnd, entry.getPosition());
        int tAsize = 7 * tAbasesPL + 29;
        assertEquals(tAsize, entry.getSize());
        assertEquals(tA, entry.getContig());

        entry = index.getIndexEntry(tG);

        int tGbasesPL = 56;
        int tGbytesPL = tGbasesPL + bytesAtEnd;
        assertEquals(tGbasesPL, entry.getBasesPerLine());
        assertEquals(tGbytesPL, entry.getBytesPerLine());
        //Starting position is from tA start + tA length + length of header line
        //Since "size" is number of bases, and "position" is bytes, this
        //may look weird
        long tGpos = tAsize + 8*bytesAtEnd + index.getIndexEntry(tA).getPosition() + 9 + bytesAtEnd;
        assertEquals(tGpos, entry.getPosition());
        int tGsize = 5 * tGbasesPL + 26;
        assertEquals(tGsize, entry.getSize());
        assertEquals(tG, entry.getContig());

        GenomeManager manager = GenomeManager.getInstance();
        Genome genome = manager.loadGenome(inPath);
        String tAseq = new String(genome.getSequence(tA, 0, tAsize));
        assertEquals(tAsize, tAseq.length());
        String remmed = tAseq.replaceAll("A", "");
        assertEquals(0, remmed.length());

        String tGseq = new String(genome.getSequence(tG, 0, tGsize));
        assertEquals(tGsize, tGseq.length());
        remmed = tGseq.replaceAll("G", "");
        assertEquals(0, remmed.length());
    }


    @Test
    public void testCreateIndexUncompressed() throws Exception {
        String inPath = TestUtils.DATA_DIR + "fasta/fasta_2contigs.fa";
        tstCreateIndex_02(inPath);
    }

    @Test(expected = DataLoadException.class)
    public void testCreateIndexUneven() throws Exception {
        String inPath = TestUtils.DATA_DIR + "fasta/fasta_uneven.fa";
        tstCreateIndex(inPath);
    }

    @Test(expected = DataLoadException.class)
    public void testCreateIndexBlankLines() throws Exception {
        String inPath = TestUtils.DATA_DIR + "fasta/blank_lines.fas";
        tstCreateIndex(inPath);
    }

    @Test @Ignore("Requires largedata bundle")
    public void testCreateIndexEcoli() throws Exception {
        String inPath = TestUtils.LARGE_DATA_DIR + "ecoli.fasta";
        String outPath = tstCreateIndex(inPath);

        GenomeManager manager = GenomeManager.getInstance();
        Genome genome = manager.loadGenome(inPath);
        String chr = "gi|110640213|ref|NC_008253.1|";
        assertNotNull(genome.getChromosome(chr));
        //See http://www.ncbi.nlm.nih.gov/nuccore/110640213

        String beg = "ATGTCTCTGTGTGGATTAAAAAAAGAGTGTCTGATAGCAG";
        int begloc = 30 - 1;
        int endloc = begloc + beg.length();

        byte[] seq = genome.getSequence(chr, begloc, endloc);
        String sseq = new String(seq);
        assertEquals(beg, sseq);
    }

    static Map<String, Integer> testFastaBlanks;

    static {
        testFastaBlanks = new HashMap<String, Integer>(3);
        testFastaBlanks.put("Chrom1", 632);
        testFastaBlanks.put("Chrom2", 284);
        testFastaBlanks.put("Chrom3", 287);
    }

    @Test
    public void testCreateIndexTrailingBlank() throws Exception {
        String inPath = TestUtils.DATA_DIR + "fasta/trailing_line.fas";
        tstCreateIndexGoodBlanks(inPath, testFastaBlanks);
    }

    @Test
    public void testCreateIndexBlankBetweenContigs() throws Exception {
        String inPath = TestUtils.DATA_DIR + "fasta/blank_lines_betweencontigs.fas";
        tstCreateIndexGoodBlanks(inPath, testFastaBlanks);
    }


    private String tstCreateIndex(String inPath) throws Exception{
        String outPath = inPath + ".fai";
        File outFile = new File(outPath);
        outFile.delete();
        outFile.deleteOnExit();

        FastaUtils.createIndexFile(inPath, outPath);
        return outPath;
    }
    public void tstCreateIndexGoodBlanks(String inPath, Map<String, Integer> expectedSizes) throws Exception {
        String outPath = tstCreateIndex(inPath);

        FastaIndex seq = new FastaIndex(outPath);
        assertEquals(expectedSizes.size(), seq.getSequenceNames().size());
        for (String chrom : expectedSizes.keySet()) {
            assertEquals((int) expectedSizes.get(chrom), seq.getSequenceSize(chrom));
        }
    }

    @Test(expected = DataLoadException.class)
    public void testCreateIndexDuplicateContigs() throws Exception{
        String inPath = TestUtils.DATA_DIR + "fasta/dup_contigs.fas";
        String outPath = TestUtils.TMP_OUTPUT_DIR + "tmp.fai";
        File outFile = new File(outPath);
        outFile.delete();
        outFile.deleteOnExit();

        FastaUtils.createIndexFile(inPath, outPath);

    }

    /**
     * Automatic indexing of a well formed fasta: index created in place, original path kept.
     */
    @Test
    public void testEnsureIndexedNormalFasta() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("myigv_fasta").toFile();
        File input = new File(dir, "normal.fa");
        java.nio.file.Files.copy(new File(TestUtils.DATA_DIR + "fasta/fasta_2contigs.fa").toPath(), input.toPath());

        String[] result = FastaUtils.ensureIndexed(input.getAbsolutePath(), input.getAbsolutePath() + ".fai");

        assertEquals(input.getAbsolutePath(), result[0]);
        File idx = new File(result[1]);
        assertTrue(idx.isFile());
        assertTrue(idx.length() > 0);
    }

    /**
     * Fasta files with uneven line lengths cannot be indexed in place -- a normalized copy is
     * produced and indexed instead, without any prompt.
     */
    @Test
    public void testEnsureIndexedUnevenFastaWritesRegularizedCopy() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("myigv_fasta").toFile();
        File input = new File(dir, "uneven.fa");
        var sibling = dir.toPath().resolve("uneven.regularized.fa");
        var sidecar = dir.toPath().resolve("uneven.fa.fai");
        java.nio.file.Files.writeString(sibling, "original");
        java.nio.file.Files.writeString(sidecar, "old index");
        java.nio.file.Files.copy(new File(TestUtils.DATA_DIR + "fasta/fasta_uneven.fa").toPath(), input.toPath());

        String[] result = FastaUtils.ensureIndexed(input.getAbsolutePath(), input.getAbsolutePath() + ".fai");

        assertTrue("expected a regularized copy, got " + result[0], result[0].endsWith(".regularized.fa"));
        assertEquals("original", java.nio.file.Files.readString(sibling));
        assertEquals("old index", java.nio.file.Files.readString(sidecar));
        assertTrue(new File(result[0]).isFile());
        File idx = new File(result[1]);
        assertTrue(idx.isFile());
        assertTrue(idx.length() > 0);
        assertTrue("normalized copy should expose contigs",
                !new FastaIndex(result[1]).getSequenceNames().isEmpty());
    }

    /**
     * A gzipped fasta is decompressed once, then indexed like a plain fasta.  A second call
     * reuses the existing decompressed copy and index instead of regenerating them.
     */
    @Test
    public void testEnsureIndexedGzipFasta() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("myigv_fasta").toFile();
        File gz = new File(dir, "normal.fa.gz");
        byte[] fasta = java.nio.file.Files.readAllBytes(
                new File(TestUtils.DATA_DIR + "fasta/fasta_2contigs.fa").toPath());
        try (java.util.zip.GZIPOutputStream out =
                     new java.util.zip.GZIPOutputStream(new java.io.FileOutputStream(gz))) {
            out.write(fasta);
        }

        String[] result = FastaUtils.ensureIndexed(gz.getAbsolutePath(), gz.getAbsolutePath() + ".fai");

        assertTrue("expected a decompressed .fa, got " + result[0], result[0].endsWith(".fa"));
        assertTrue(new File(result[0]).isFile());
        File idx = new File(result[1]);
        assertTrue(idx.isFile());
        assertTrue(idx.length() > 0);
        assertTrue("decompressed fasta should expose contigs",
                !new FastaIndex(result[1]).getSequenceNames().isEmpty());

        long idxModified = idx.lastModified();
        String[] again = FastaUtils.ensureIndexed(gz.getAbsolutePath(), gz.getAbsolutePath() + ".fai");
        assertEquals(result[0], again[0]);
        assertEquals("index should be reused, not regenerated", idxModified, new File(again[1]).lastModified());
    }

    /**
     * The genome loader should accept a gzipped fasta directly instead of rejecting it.
     */
    @Test
    public void testGenomeLoaderAcceptsGzipFasta() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("myigv_fasta").toFile();
        File gz = new File(dir, "genome.fa.gz");
        byte[] fasta = java.nio.file.Files.readAllBytes(
                new File(TestUtils.DATA_DIR + "fasta/fasta_2contigs.fa").toPath());
        try (java.util.zip.GZIPOutputStream out =
                     new java.util.zip.GZIPOutputStream(new java.io.FileOutputStream(gz))) {
            out.write(fasta);
        }

        GenomeLoader loader = GenomeLoader.getLoader(gz.getAbsolutePath());
        assertNotNull(loader);
        Genome genome = loader.loadGenome();
        assertNotNull(genome);
        // The decompressed FASTA is cached in the derived directory, never next to the .gz.
        assertFalse("the .gz must not be decompressed next to itself",
                new File(dir, "genome.fa").exists());
        java.io.File plain = org.broad.igv.util.DerivedFiles.output(gz, "genome.fa");
        assertTrue("the fasta should have been decompressed into the derived cache: " + plain,
                plain.isFile());
        assertTrue("the decompressed fasta should be indexed",
                new File(plain.getAbsolutePath() + ".fai").isFile());
        assertEquals("decompressed content should match the original fasta",
                new String(fasta, java.nio.charset.StandardCharsets.UTF_8),
                java.nio.file.Files.readString(plain.toPath()));
        assertNotNull("the loaded genome should expose contigs", genome.getChromosome("my:testA"));
        assertNotNull("the loaded genome should expose contigs", genome.getChromosome("my:testG"));
    }

}
