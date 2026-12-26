package org.broad.igv.hic;

import org.broad.igv.track.FeatureTrack;
import org.broad.igv.track.Track;
import org.broad.igv.util.ResourceLocator;
import org.junit.Test;

import java.awt.Color;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A2 regression: TAD overlay binding / menu lookup must prefer the exact path, then fall back to
 * the track name (or file name) when a session moved to another directory or SessionRelocation
 * replaced the BED file. Same-named files in different directories must not cross-bind.
 */
public class HiCOverlayResolutionTest {

    private static FeatureTrack bed(String path, String name) {
        return new FeatureTrack(new ResourceLocator(path), name, name);
    }

    @Test
    public void overlayWithOldPathBindsToSameNamedTrackAtNewPath() {
        HiCDomainOverlay overlay = new HiCDomainOverlay("tads.bed", "/old/session/dir/tads.bed", Color.BLACK);
        FeatureTrack unrelated = bed("/new/session/dir/other.bed", "other.bed");
        FeatureTrack moved = bed("/new/session/dir/tads.bed", "tads.bed");
        List<Track> tracks = List.of(unrelated, moved);

        assertTrue("overlay should bind by name when its old path no longer exists",
                HiCTrack.resolveOverlay(overlay, tracks));
        assertSame("must bind to the same-named track, not the unrelated one", moved, overlay.getTrack());
        assertSame("menu lookup must agree with the binding",
                overlay, HiCTrack.findOverlayIn(List.of(overlay), moved));
        assertNull("a differently named track must not pick up the overlay",
                HiCTrack.findOverlayIn(List.of(overlay), unrelated));
        assertSame("matchOverlayTrack should resolve the same track", moved,
                HiCTrack.matchOverlayTrack(
                        new HiCDomainOverlay("tads.bed", "/old/session/dir/tads.bed", Color.RED), tracks));
    }

    @Test
    public void pathMatchWinsOverSameNamedTrackInAnotherDirectory() {
        HiCDomainOverlay overlay = new HiCDomainOverlay("tads.bed", "/data/run2/tads.bed", Color.BLACK);
        FeatureTrack decoy = bed("/data/run1/tads.bed", "tads.bed");
        FeatureTrack wanted = bed("/data/run2/tads.bed", "tads.bed");

        assertSame("path match must win even when the decoy comes first",
                wanted, HiCTrack.matchOverlayTrack(overlay, List.of(decoy, wanted)));
        assertTrue(HiCTrack.resolveOverlay(overlay, List.of(decoy, wanted)));
        assertSame(wanted, overlay.getTrack());

        assertSame(overlay, HiCTrack.findOverlayIn(List.of(overlay), wanted));
        assertNull("the same-named file in another directory must not steal the overlay",
                HiCTrack.findOverlayIn(List.of(overlay), decoy));
    }

    @Test
    public void pathMatchNormalisesDotsAndSeparators() {
        String real = Path.of("data", "tads.bed").toAbsolutePath().normalize().toString();
        String messy = "data" + java.io.File.separator + "." + java.io.File.separator
                + "nested" + java.io.File.separator + ".." + java.io.File.separator + "tads.bed";
        HiCDomainOverlay overlay = new HiCDomainOverlay("renamed-by-user", messy, Color.BLACK);
        FeatureTrack first = bed(Path.of("elsewhere", "tads.bed").toAbsolutePath().toString(), "tads.bed");
        FeatureTrack target = bed(real, "renamed.bed");

        assertSame("normalised path match must be found before the name pass",
                target, HiCTrack.matchOverlayTrack(overlay, List.of(first, target)));
    }

    @Test
    public void unboundOverlayFollowsPathMatchInMenuLookup() {
        HiCDomainOverlay overlay = new HiCDomainOverlay("peaks.bed", "/data/a/peaks.bed", Color.BLACK);
        FeatureTrack a = bed("/data/a/peaks.bed", "peaks.bed");
        FeatureTrack b = bed("/data/b/peaks.bed", "peaks.bed");
        List<Track> all = List.of(a, b);
        // Before any paint binds the overlay, the menu must already agree with the binding:
        // only the path-matching track shows the overlay, the same-named decoy does not.
        assertSame(overlay, HiCTrack.findOverlayIn(List.of(overlay), a, all));
        assertNull("same-named track at another path must not claim the unbound overlay",
                HiCTrack.findOverlayIn(List.of(overlay), b, all));
        assertTrue(HiCTrack.resolveOverlay(overlay, all));
        assertSame(a, overlay.getTrack());
        assertSame(overlay, HiCTrack.findOverlayIn(List.of(overlay), a, all));
        assertNull(HiCTrack.findOverlayIn(List.of(overlay), b, all));
    }

    @Test
    public void unboundOverlayIsNotStolenBySecondSameNamedTrack() {
        HiCDomainOverlay overlay = new HiCDomainOverlay("peaks.bed", "/data/a/peaks.bed", Color.BLACK);
        FeatureTrack a = bed("/data/a/peaks.bed", "peaks.bed");
        FeatureTrack b = bed("/data/b/peaks.bed", "peaks.bed");
        assertTrue(HiCTrack.resolveOverlay(overlay, List.of(a, b)));
        assertSame(a, overlay.getTrack());
        assertSame(overlay, HiCTrack.findOverlayIn(List.of(overlay), a));
        assertNull("after binding to a, the same-named b is unrelated",
                HiCTrack.findOverlayIn(List.of(overlay), b));
    }
}
