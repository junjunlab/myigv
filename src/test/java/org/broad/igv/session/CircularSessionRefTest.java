package org.broad.igv.session;

import org.broad.igv.track.DataSourceTrack;
import org.broad.igv.track.FeatureTrack;
import org.broad.igv.track.Track;
import org.broad.igv.ui.panel.CircularProject;
import org.broad.igv.ui.panel.CircularViewPanel;
import org.junit.Test;
import org.w3c.dom.Element;

import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Color;
import java.util.*;

import static org.junit.Assert.*;

/** Circular-view references must survive sessions with several tracks sharing the same id. */
public class CircularSessionRefTest {

    private static Element root() throws Exception {
        var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        var root = document.createElement("Session");
        document.appendChild(root);
        return root;
    }

    private static Element trackElement(Element root, String id, String clazz, String ref) {
        Element element = root.getOwnerDocument().createElement("Track");
        element.setAttribute("id", id);
        if (clazz != null) element.setAttribute("clazz", clazz);
        if (ref != null) element.setAttribute(CircularProject.TRACK_REF, ref);
        root.appendChild(element);
        return element;
    }

    @Test
    public void sameIdTracksMapByElementOrderAndClass() throws Exception {
        String id = "shared.bigWig";
        var first = new DataSourceTrack(null, id, "A", null);
        var second = new DataSourceTrack(null, id, "B", null);
        var feature = new FeatureTrack(null, id, "F");

        Element sameClassRoot = root();
        trackElement(sameClassRoot, id, DataSourceTrack.class.getName(), "track/0");
        trackElement(sameClassRoot, id, DataSourceTrack.class.getName(), "track/1");
        List<Track> bothData = List.of(first, second);
        Map<String, Track> mapped = IGVSessionReader.mapCircularTracks(sameClassRoot, key -> bothData);
        assertEquals("track/0 must bind to the first instance", first, mapped.get("track/0"));
        assertEquals("track/1 must bind to the second instance", second, mapped.get("track/1"));

        // XML order is reversed relative to the matched list; unique class matches must win.
        Element mixedRoot = root();
        trackElement(mixedRoot, id, DataSourceTrack.class.getName(), "track/0");
        trackElement(mixedRoot, id, FeatureTrack.class.getName(), "track/1");
        List<Track> mixed = List.of(feature, first);
        Map<String, Track> byClass = IGVSessionReader.mapCircularTracks(mixedRoot, key -> mixed);
        assertSame(first, byClass.get("track/0"));
        assertSame(feature, byClass.get("track/1"));
    }

    @Test
    public void sameIdTracksRestoreStylesOrderAndHiddenState() throws Exception {
        String id = "shared.bigWig";
        var dataA = new DataSourceTrack(null, id, "A", null);
        var dataB = new DataSourceTrack(null, id, "B", null);
        SwingUtilities.invokeAndWait(() -> {
            try {
                Element root = root();
                Element refA = trackElement(root, id, DataSourceTrack.class.getName(), "track/0");
                Element refB = trackElement(root, id, DataSourceTrack.class.getName(), "track/1");

                var source = new CircularViewPanel();
                source.getRingConfig(dataA).color = Color.MAGENTA;
                source.getRingConfig(dataB).color = Color.CYAN;
                source.hideRingTrack(dataB);
                var captured = CircularProject.capture(source, List.of(dataB, dataA), false,
                        Map.of(dataA, refA.getAttribute(CircularProject.TRACK_REF),
                                dataB, refB.getAttribute(CircularProject.TRACK_REF)));
                captured.appendTo(root);

                List<Track> matched = List.of(dataA, dataB);
                Map<String, Track> mapped = IGVSessionReader.mapCircularTracks(root, key -> matched);
                assertEquals(2, mapped.size());

                var restoredPanel = new CircularViewPanel();
                List<Object> rows = new ArrayList<>();
                List<String> missing = CircularProject.fromSession(root)
                        .restore(restoredPanel, rows, new ArrayList<>(), mapped);
                assertTrue("no circular reference should be reported unavailable, got " + missing,
                        missing.isEmpty());
                assertEquals(List.of(dataB, dataA), rows);
                assertEquals(Color.MAGENTA, restoredPanel.getRingConfig(dataA).color);
                assertEquals(Color.CYAN, restoredPanel.getRingConfig(dataB).color);
                assertTrue(restoredPanel.isRingTrackHidden(dataB));
                assertFalse(restoredPanel.isRingTrackHidden(dataA));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }
}
