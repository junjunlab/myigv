package org.broad.igv.hic;

import java.awt.image.BufferedImage;
import org.junit.Test;
import static org.junit.Assert.*;

public class CacheMyIgvRegressionTest {
    private static HiCRenderCache.Frame image(int size, int limit) {
        var image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, limit);
        return new HiCRenderCache.Frame(image, new double[]{0,limit});
    }

    @Test public void changingViewportKeepsImageAndScaleTogether() {
        var cache = new HiCRenderCache(3 * 16 * 16 * 4);
        cache.put("chr1", image(16, 1));
        cache.put("chr2", image(16, 2));
        cache.put("chr3", image(16, 3));
        assertNotNull(cache.get("chr1"));
        cache.put("chr4", image(16, 4));
        assertNull(cache.get("chr2"));
        for (int i = 1; i <= 2000; i++) {
            String key = "chr" + (i % 5);
            cache.put(key, image(16, i));
            var hit = cache.get(key);
            assertEquals(hit.image().getRGB(0,0) & 0xffffff, hit.limits()[1], 0);
        }
        cache.put("huge", image(50,10));
        for (int i=0; i<5; i++) assertNull(cache.get("chr"+i));
        assertNotNull(cache.get("huge"));
        cache.clear();
        assertNull(cache.get("huge"));
    }

    @Test public void draggingOneFacetDoesNotCancelTheOther() {
        var requests = new HiCRenderCache.Requests(64);
        Object left = new Object(), right = new Object();
        Object pinned = requests.begin(right,"chr2");
        Object stale = requests.begin(left,"chr1");
        for (int i=0; i<1000; i++) requests.begin(left,"chr1:"+i);
        Object latest = requests.begin(left,"chr1");
        assertNotNull(latest);
        assertFalse(requests.finish("chr1", stale));
        assertTrue(requests.finish("chr1", latest));
        assertTrue(requests.finish("chr2", pinned));
    }

    @Test public void staleCompletionCannotRemoveNewerRequestForSameLocus() {
        var requests = new HiCRenderCache.Requests(2);
        Object outdated = requests.begin("chr1");
        assertNull(requests.begin("chr1"));
        requests.begin("chr2");
        requests.begin("chr3");
        Object current = requests.begin("chr1");
        assertFalse(requests.finish("chr1",outdated));
        assertTrue(requests.current("chr1",current));
        requests.clear();
        assertFalse(requests.finish("chr1",current));
    }
}
