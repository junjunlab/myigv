package org.broad.igv.hic;

import htsjdk.samtools.seekablestream.SeekableMemoryStream;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.Assert.*;

/**
 * A3 regression: a transient block read failure must clear again on the next successful read
 * (hasReadErrors means "the most recent read failed"), and the error log must stay rate-limited
 * even when reads fail repeatedly / recover / fail again.
 * <p>
 * Uses a hand-built minimal .hic v8 (one chromosome pair, one zlib block) so the test does not
 * depend on external data files; the stream throws on the first N block reads.
 */
public class HicSourceRecoveryTest {

    private static final int BIN = 10_000;
    private static final int CHR_LEN = 100_000;

    // ---- tiny little-endian .hic writer ---------------------------------

    private static void putInt(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static void putLong(ByteArrayOutputStream out, long v) {
        putInt(out, (int) v);
        putInt(out, (int) (v >>> 32));
    }

    private static void putShort(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static void putCString(ByteArrayOutputStream out, String s) {
        for (int i = 0; i < s.length(); i++) out.write(s.charAt(i) & 0xFF);
        out.write(0);
    }

    private static void patchLong(byte[] data, int offset, long v) {
        for (int i = 0; i < 8; i++) data[offset + i] = (byte) (v >>> (8 * i));
    }

    private static byte[] deflate(byte[] raw) {
        java.util.zip.Deflater deflater = new java.util.zip.Deflater();
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[256];
        while (!deflater.finished()) {
            int n = deflater.deflate(buf);
            if (n > 0) out.write(buf, 0, n);
        }
        deflater.end();
        return out.toByteArray();
    }

    /**
     * Build a minimal .hic holding contacts (0,0)=5, (0,1)=3 and (1,1)=7 on chr1 (10 bins of
     * 10 kb). Writes {blockStart, blockEnd} into {@code blockRangeOut}.
     */
    private static byte[] buildHic(int[] blockRangeOut) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        putInt(raw, 2);            // nRecords
        putInt(raw, 0);            // binXOffset
        putInt(raw, 0);            // binYOffset
        raw.write(0);              // useShort = 0 (16-bit counts)
        raw.write(1);              // type = 1 (sparse short list)
        putShort(raw, 2);          // rowCount
        // row y=0: one column (x=0, c=5)
        putShort(raw, 0);
        putShort(raw, 1);
        putShort(raw, 0);
        putShort(raw, 5);
        // row y=1: columns (x=0, c=3) and (x=1, c=7)
        putShort(raw, 1);
        putShort(raw, 2);
        putShort(raw, 0);
        putShort(raw, 3);
        putShort(raw, 1);
        putShort(raw, 7);
        byte[] block = deflate(raw.toByteArray());

        ByteArrayOutputStream header = new ByteArrayOutputStream();
        header.write(new byte[]{'H', 'I', 'C', 0});
        putInt(header, 8);              // version 8
        putLong(header, 0);             // masterIndexPos (patched below)
        putCString(header, "hg38");     // genome
        putInt(header, 0);              // nAttributes
        putInt(header, 1);              // nChromosomes
        putCString(header, "chr1");
        putInt(header, CHR_LEN);
        putInt(header, 1);              // nBpResolutions
        putInt(header, BIN);
        byte[] headerBytes = header.toByteArray();
        patchLong(headerBytes, 8, headerBytes.length);

        // Master index: nBytes, nEntries, [key cstr, pos long, size int]
        ByteArrayOutputStream master = new ByteArrayOutputStream();
        putInt(master, 0);              // nBytes (not validated)
        putInt(master, 1);              // nEntries
        putCString(master, "0_0");
        putLong(master, 0);             // pair index position (patched)
        putInt(master, 0);              // size
        byte[] masterBytes = master.toByteArray();
        int pairPos = headerBytes.length + masterBytes.length;
        patchLong(masterBytes, 4 + 4 + 4, pairPos);     // after "0_0\0"

        // Chromosome-pair block table
        ByteArrayOutputStream pair = new ByteArrayOutputStream();
        putInt(pair, 0);                // c1
        putInt(pair, 0);                // c2
        putInt(pair, 1);                // nRes
        putCString(pair, "BP");
        for (int i = 0; i < 20; i++) pair.write(0);     // 5 summary int32
        putInt(pair, BIN);              // binsize
        putInt(pair, 10);               // blockBinCount (all bins in one block)
        putInt(pair, 1);                // blockColCount
        putInt(pair, 1);                // nBlocks
        putInt(pair, 0);                // blockId
        putLong(pair, 0);               // block position (patched)
        putInt(pair, block.length);     // block size
        byte[] pairBytes = pair.toByteArray();
        int blockPos = headerBytes.length + masterBytes.length + pairBytes.length;
        patchLong(pairBytes, 55, blockPos);             // after c1..nBlocks + blockId
        blockRangeOut[0] = blockPos;
        blockRangeOut[1] = blockPos + block.length;

        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(headerBytes);
        all.write(masterBytes);
        all.write(pairBytes);
        all.write(block);
        return all.toByteArray();
    }

    /** SeekableMemoryStream that fails the first N reads of the block region. */
    private static final class FlakyStream extends SeekableMemoryStream {
        private final long failFrom, failTo;
        private final AtomicInteger failuresLeft;

        FlakyStream(byte[] data, long failFrom, long failTo, int failures) {
            super(data, "flaky.hic");
            this.failFrom = failFrom;
            this.failTo = failTo;
            this.failuresLeft = new AtomicInteger(failures);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            long pos = position();
            // Block reads are small (the compressed block); the 64 KB header/index buffer fill
            // is not a block read and must keep working.
            if (len <= 512 && pos >= failFrom && pos < failTo && failuresLeft.get() > 0) {
                if (failuresLeft.getAndDecrement() > 0) {
                    throw new IOException("simulated transient block read failure");
                }
            }
            return super.read(b, off, len);
        }
    }

    /** Counts error-log calls (one Logger.error emits a message record plus a stack-trace one). */
    private static final class SevereCounter extends Handler {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void publish(LogRecord record) {
            if (record == null || record.getLevel() == null) return;
            if (record.getLevel().intValue() < Level.SEVERE.intValue()) return;
            String message = record.getMessage();
            // The logger emits the human message first, then a second SEVERE record carrying
            // the stack trace of the throwable; count only the message records.
            if (message != null && message.contains("Failed to read .hic block")) {
                count.incrementAndGet();
            }
        }

        @Override public void flush() { }

        @Override public void close() { }
    }

    @Test
    public void transientReadErrorClearsAfterSuccessAndLogsOnce() throws Exception {
        int[] range = new int[2];
        byte[] hic = buildHic(range);
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("HicFileSource");
        SevereCounter counter = new SevereCounter();
        jul.addHandler(counter);
        try (FlakyStream stream = new FlakyStream(hic, range[0], range[1], 5);
             HicFileSource source = new HicFileSource(stream, "flaky.hic")) {

            assertEquals(10, source.getBinCount());
            assertArrayEquals(new int[]{0, 10}, source.getChromBinRange("chr1"));

            for (int i = 0; i < 5; i++) {
                double failed = source.getValue(0, 1);
                assertTrue("read " + i + " should fail while the block stream is flaky",
                        Double.isNaN(failed));
                assertTrue("hasReadErrors must be true right after a failed read",
                        source.hasReadErrors());
            }
            assertEquals("consecutive failures in one error round must log only once",
                    1, counter.count.get());

            // The stream recovers: the very next successful read must clear the flag.
            assertEquals("first successful read returns the stored contact",
                    3.0, source.getValue(0, 1), 0.0);
            assertFalse("a successful read must clear the transient error flag",
                    source.hasReadErrors());
            assertEquals("recovery must not emit an additional error log",
                    1, counter.count.get());

            // The recovered block is cached and keeps reading cleanly.
            assertEquals(5.0, source.getValue(0, 0), 0.0);
            assertEquals(7.0, source.getValue(1, 1), 0.0);
            assertFalse(source.hasReadErrors());
            assertEquals(1, counter.count.get());
        } finally {
            jul.removeHandler(counter);
        }
    }

    @Test
    public void closeResetsLifecycleErrorFlag() throws Exception {
        int[] range = new int[2];
        byte[] hic = buildHic(range);
        FlakyStream stream = new FlakyStream(hic, range[0], range[1], 1);
        HicFileSource source = new HicFileSource(stream, "flaky-close.hic");
        assertTrue(Double.isNaN(source.getValue(0, 1)));
        assertTrue(source.hasReadErrors());
        source.close();
        assertFalse("close() must reset the read-error state", source.hasReadErrors());
    }
}
