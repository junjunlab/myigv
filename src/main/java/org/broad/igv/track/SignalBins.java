package org.broad.igv.track;

import java.util.Arrays;

/** Weighted, half-open interval means. Gaps stay missing and the last bin includes the tail. */
public final class SignalBins {
    private SignalBins() {}
    public static float[] read(DataTrack track, String chr, int start, int end, int zoom, int count) {
        float[] result = new float[count];
        Arrays.fill(result, Float.NaN);
        long span = (long) end - start;
        if (span <= 0) return result;
        double[] sum = new double[count], bases = new double[count];
        var interval = track.getSummaryScores(chr, start, end, zoom);
        if (interval == null || interval.getFeatures() == null) return result;
        for (var score : interval.getFeatures()) {
            int a = Math.max(start, score.getStart()), b = Math.min(end, score.getEnd());
            if (b <= a || !Float.isFinite(score.getScore())) continue;
            int first = (int) ((a - (long) start) * count / span);
            for (int i = first; i < count; i++) {
                long lo = start + i * span / count;
                if (lo >= b) break;
                long hi = start + (i + 1) * span / count;
                long overlap = Math.min(hi, b) - Math.max(lo, a);
                if (overlap > 0) {
                    sum[i] += (double) score.getScore() * overlap;
                    bases[i] += overlap;
                }
            }
        }
        for (int i = 0; i < count; i++) if (bases[i] > 0) result[i] = (float) (sum[i] / bases[i]);
        return result;
    }
}
