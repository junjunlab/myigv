package org.broad.igv.ui.panel;

import org.broad.igv.hic.HiCSource;
import org.broad.igv.hic.HiCTrack;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class FigureMath {
    private FigureMath() {}
    public enum Transform { RAW, LOG2P1, LOG10P1, Z_SCORE, MIN_MAX }
    public enum Operation { INDIVIDUAL, SUM, A_MINUS_B, RATIO, LOG2_RATIO, MEAN, MEDIAN, MEAN_SD, MEAN_SEM }
    public enum Contact { INDIVIDUAL, SPLIT, A_MINUS_B, RATIO, LOG2_RATIO, MEAN }
    public enum Normalization { AS_STORED, WINDOW_OE, KR, VC, VC_SQRT, SCALE, COOLER_BALANCED }
    public record Series(float[] mean, float[] error) {}
    public record Matrix(int bp, int start, int[] edges, double[][] values) {}

    public static float[] transform(float[] values, Transform transform, int radius, double scale) {
        double sum = 0, squares = 0, low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        int n = 0;
        for (float v : values) if (Float.isFinite(v)) {
            sum += v; squares += (double)v*v; n++; low = Math.min(low,v); high = Math.max(high,v);
        }
        if (n == 0) return values.clone();
        double avg = sum/n, sd = Math.sqrt(Math.max(0,squares/n - avg*avg));
        float[] out = new float[values.length];
        for (int i=0; i<out.length; i++) {
            double v = values[i];
            if (!Double.isFinite(v)) { out[i] = Float.NaN; continue; }
            double x = switch (transform) {
                case RAW -> v;
                case LOG2P1 -> v < 0 ? Double.NaN : Math.log1p(v)/Math.log(2);
                case LOG10P1 -> v < 0 ? Double.NaN : Math.log10(1+v);
                case Z_SCORE -> sd == 0 ? 0 : (v-avg)/sd;
                case MIN_MAX -> high == low ? 0 : (v-low)/(high-low);
            };
            out[i] = (float)(x*scale);
        }
        if (radius <= 0) return out;
        float[] smooth = out.clone();
        for (int i=0; i<out.length; i++) {
            if (!Float.isFinite(out[i])) continue;
            int count=0; double total=0;
            for (int j=Math.max(0,i-radius); j<=Math.min(out.length-1,i+radius); j++)
                if (Float.isFinite(out[j])) { total+=out[j]; count++; }
            smooth[i]=(float)(total/count);
        }
        return smooth;
    }

    static double binary(String op, double a, double b, double pseudo) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) return Double.NaN;
        return switch (op) {
            case "A_MINUS_B" -> a-b;
            case "RATIO" -> b == 0 ? Double.NaN : a/b;
            case "LOG2_RATIO" -> a+pseudo <= 0 || b+pseudo <= 0 ? Double.NaN :
                    Math.log((a+pseudo)/(b+pseudo))/Math.log(2);
            default -> throw new IllegalArgumentException(op);
        };
    }

    public static Series combine(List<float[]> rows, Operation op, double pseudo) {
        boolean pair = op == Operation.A_MINUS_B || op == Operation.RATIO || op == Operation.LOG2_RATIO;
        if (pair && rows.size()!=2) throw new IllegalArgumentException("Select exactly two signal tracks (A, B).");
        float[] y = new float[rows.get(0).length], err = new float[y.length];
        double[] samples = new double[rows.size()];
        for (int i=0;i<y.length;i++) {
            if (pair) { y[i]=(float)binary(op.name(),rows.get(0)[i],rows.get(1)[i],pseudo); continue; }
            int n=0; double sum=0, ss=0;
            for (float[] row : rows) if (Float.isFinite(row[i])) {
                double v=row[i]; sum+=v; ss+=v*v; samples[n++]=v;
            }
            if (n==0) { y[i]=Float.NaN; continue; }
            if (op == Operation.MEDIAN) {
                Arrays.sort(samples,0,n); y[i]=(float)((samples[(n-1)/2]+samples[n/2])/2);
            } else y[i]=(float)(op==Operation.SUM ? sum : sum/n);
            if ((op==Operation.MEAN_SD || op==Operation.MEAN_SEM) && n>1) {
                err[i]=(float)Math.sqrt(Math.max(0,ss-sum*sum/n)/(n-1)/(op==Operation.MEAN_SEM ? n : 1));
            }
        }
        return new Series(y,err);
    }

    public static Matrix read(HiCSource source, String chr, int start, int end, int resolution, Normalization norm) {
        // Share the HiCTrack lock protocol: a matrix read switches the resolution and restores
        // it afterwards, so it takes the exclusive write lock. Ring drawing on the EDT never
        // blocks on it - CircularViewPanel tries the lock and defers to its placeholder instead.
        ReentrantReadWriteLock.WriteLock writeLock = HiCTrack.dataLock(source).writeLock();
        writeLock.lock();
        try {
            int prior = source.getBinSize();
            try {
                if (resolution>0) source.setBinSize(resolution);
                else source.autoSelectBinSize((end-start)/600.0,600);
                int bp = source.getBinSize();
                if (resolution>0 && bp!=resolution) throw new IllegalArgumentException("Unsupported resolution "+resolution);
                if (source.getChromosomeLength(chr) < end)
                    throw new IllegalArgumentException("Matrix does not cover "+chr+":"+start+"-"+end);
                int[] bins = source.getBinsOverlapping(chr,start,end);
                int n = bins.length;
                if (n==0 || n>1000) throw new IllegalArgumentException(chr+" contains "+n+" bins. Use a smaller region or another resolution.");
                double[] weights=null;
                if (norm != Normalization.AS_STORED && norm != Normalization.WINDOW_OE) {
                    try { weights=source.normalizationFactors(chr,bins,norm.name()); }
                    catch (java.io.IOException e) { throw new IllegalArgumentException(e.getMessage(),e); }
                }
                double[][] a = new double[n][n];
                int[] edges = new int[n+1]; edges[0]=start; edges[n]=end;
                for (int i=0;i<n;i++) {
                    if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                    if (i>0) {
                        int lo=edges[i-1], hi=end;
                        while(lo<hi) {
                            int mid=lo+(hi-lo)/2;
                            if(source.binAt(chr,mid)<bins[i]) lo=mid+1; else hi=mid;
                        }
                        edges[i]=lo;
                    }
                    for (int j=i;j<n;j++) {
                        double value=source.getValue(bins[i],bins[j]);
                        a[i][j]=a[j][i]=weights==null?value:value*weights[i]*weights[j];
                    }
                }
                if (source.hasReadErrors()) throw new IllegalStateException("Hi-C block read failed. Reload the track.");
                if (norm==Normalization.WINDOW_OE) {
                    for (int k=0;k<n;k++) {
                        int count=0; double sum=0;
                        for (int i=0;i<n-k;i++) if (Double.isFinite(a[i][i+k])) {sum+=a[i][i+k];count++;}
                        for (int i=0;i<n-k;i++) a[i][i+k]=a[i+k][i]=sum>0 ? a[i][i+k]*count/sum : Double.NaN;
                    }
                }
                return new Matrix(bp,start,edges,a);
            } finally { if (source.getBinSize()!=prior) source.setBinSize(prior); }
        } finally { writeLock.unlock(); }
    }

    static int commonResolution(List<HiCSource> sources, int span, int requested) {
        TreeSet<Integer> common=new TreeSet<>();
        for(int i=0;i<sources.size();i++) {
            var source=sources.get(i);
            var sizes=source.getResolutions();
            if(sizes.isEmpty()) sizes=List.of(source.getBinSize());
            if(i==0) common.addAll(sizes); else common.retainAll(sizes);
        }
        common.removeIf(bp->bp<=0);
        if(common.isEmpty()) throw new IllegalArgumentException("No common Hi-C bin size.");
        if(requested>0) {
            if(!common.contains(requested)) throw new IllegalArgumentException("Common Hi-C bin sizes: "+common);
            return requested;
        }
        Integer choice=common.ceiling((int)Math.ceil(span/600.0));
        return choice==null ? common.last() : choice;
    }

    // Consume only the private first matrix. A missing replicate must not lower the denominator.
    static Matrix updateMean(Matrix mean,Matrix next,int count) {
        if(count<2 || mean.bp!=next.bp || !Arrays.equals(mean.edges,next.edges))
            throw new IllegalArgumentException("Incompatible replicate bins.");
        for(int i=0;i<mean.values.length;i++) for(int j=0;j<mean.values.length;j++) {
            double a=mean.values[i][j], b=next.values[i][j];
            mean.values[i][j]=Double.isFinite(a)&&Double.isFinite(b) ? a+(b-a)/count : Double.NaN;
        }
        return mean;
    }

    public static Matrix compare(Matrix a, Matrix b, Contact op, double pseudo) {
        if (a.bp!=b.bp || !Arrays.equals(a.edges,b.edges))
            throw new IllegalArgumentException("Hi-C bin edges differ. Select a common resolution.");
        int n=a.values.length;
        double[][] result=new double[n][n];
        for (int i=0;i<n;i++) for (int j=0;j<n;j++) {
            result[i][j]=op==Contact.SPLIT ? (j>=i ? a.values[i][j] : b.values[i][j])
                    : binary(op.name(),a.values[i][j],b.values[i][j],pseudo);
        }
        return new Matrix(a.bp,a.start,a.edges,result);
    }
}
