package org.broad.igv.ui.panel;

import org.broad.igv.track.DataSourceTrack;
import org.broad.igv.track.Track;
import org.broad.igv.ui.panel.CircularViewPanel.ChrInfo;
import org.junit.Test;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class RingBarsMyIgvRegressionTest {
    private static final Color INK = new Color(55, 88, 170);
    private static final int BLUE = INK.getRGB(), WHITE = Color.WHITE.getRGB();

    private BufferedImage render(float[] bins, double start, double end, double scale, float[] range, Color color) {
        var panel = new CircularViewPanel() {
            @Override float[] binsFor(Track track, ChrInfo chr) { return bins; }
        };
        var sector = new ChrInfo("ACTB", 159345973, 1, List.of(), INK, 5526500, 5531500, "chr7");
        var track = new DataSourceTrack(null, "test", "signal", null);
        var style = panel.getRingConfig(track);
        style.color = color;
        var image = new BufferedImage(460, 460, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 460, 460);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(230, 230);
            g.scale(scale, scale);
            panel.drawDataRing(g, 0, 0, 100, 200, List.of(sector),
                    List.of(new double[]{start, end}), track, style, range == null ? null : c -> range);
        } finally { g.dispose(); }
        return image;
    }

    private int pixel(BufferedImage image, double radius, double fraction) {
        var point = CircularViewPanel.polar(230, 230, radius, fraction);
        return image.getRGB((int)point.getX(), (int)point.getY());
    }

    @Test public void solidArcAtAllSamplingDensitiesAndScales() {
        for (int count : new int[]{300, 556, 1800}) {
            float[] bins = new float[count];
            Arrays.fill(bins, 1);
            for (double scale : new double[]{1, 0.625}) {
                var image = render(bins, .655, .845, scale, new float[]{0, 1}, INK);
                for (int i = 0; i < 1000; i++)
                    assertEquals(BLUE, pixel(image, 150 * scale, .66 + .18 * i / 1000));
                assertEquals(WHITE, pixel(image, 150 * scale, .65));
                assertEquals(WHITE, pixel(image, 150 * scale, .85));
            }
        }
    }

    @Test public void preserveStepsSignsGapsAndWraparound() {
        var image = render(new float[]{1, .5f, -1, 0, Float.NaN, 1}, .85, 1.15, 1, null, INK);
        assertEquals(BLUE, pixel(image, 188, .875));
        assertEquals(WHITE, pixel(image, 188, .925));
        assertEquals(BLUE, pixel(image, 160, .925));
        assertEquals(BLUE, pixel(image, 120, .975));
        assertEquals(WHITE, pixel(image, 180, .975));
        for (double f : new double[]{.025, .075}) {
            assertEquals(WHITE, pixel(image, 120, f));
            assertEquals(WHITE, pixel(image, 180, f));
        }
        assertEquals(BLUE, pixel(image, 180, .125));
        assertEquals(WHITE, pixel(image, 120, .125));
    }

    @Test public void fullCircleHasNoSeamOrFilledCentre() {
        var image = render(new float[]{1,1,1}, 0, 1, 1, null, new Color(55,88,170,128));
        int reference = pixel(image, 125, .125);
        org.junit.Assert.assertNotEquals(WHITE, reference);
        for (int i=0; i<720; i++) {
            assertEquals(reference, pixel(image, 125, i/720.0));
            assertEquals(WHITE, pixel(image, 90, i/720.0));
        }
        var zeros = render(new float[]{0,0,0}, 0, 1, 1, null, INK);
        assertEquals(WHITE, pixel(zeros, 125, .5));
    }
}
