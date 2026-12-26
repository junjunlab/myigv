package org.broad.igv.session;

import org.broad.igv.track.*;
import org.broad.igv.ui.panel.*;
import org.broad.igv.util.Utilities;
import org.junit.Test;
import org.w3c.dom.Element;
import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Color;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

public class ProjectMyIgvRegressionTest {
    private static Element session() throws Exception {
        var document=DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        var root=document.createElement("Session");
        document.appendChild(root);
        return root;
    }

    @Test public void sameNamesKeepOrderAndStyleAfterXmlRoundTrip() throws Exception {
        Path path=Files.createTempDirectory("myigv-session").resolve("完整 session.xml");
        SwingUtilities.invokeAndWait(()->{
            try {
                var root=session();
                var a=new DataSourceTrack(null,"source-a","identical",null);
                var b=new DataSourceTrack(null,"source-b","identical",null);
                var panel=new CircularViewPanel();
                panel.getSettings().centerTitle="细胞 <A> & B\nsample";
                panel.getRingConfig(a).color=new Color(35,51,182,150);
                panel.getRingConfig(b).color=Color.ORANGE;
                panel.hideRingTrack(b);
                var labels=panel.addLabelsLayer("注释","demo.bed",List.of(
                        new CircularViewPanel.LabelRow("chr1",10,20,"A&B")));
                labels.locked=true;
                CircularProject state=CircularProject.capture(panel,List.of(b,labels,a),false,
                        Map.of(a,"track/0",b,"track/1"));
                state.horizontal=false;
                state.appendTo(root);
                SessionWriter.writeXml(path,Utilities.getString(root.getOwnerDocument()));
                panel.clearSessionState();
                assertTrue(panel.getLayers().isEmpty());
                assertFalse(panel.isRingTrackHidden(b));
                CircularProject saved;
                try(var input=Files.newInputStream(path)) {
                    saved=CircularProject.fromSession(Utilities.createDOMDocumentFromXmlStream(input).getDocumentElement());
                }
                var first=new DataSourceTrack(null,"new-a","identical",null);
                var second=new DataSourceTrack(null,"new-b","identical",null);
                List<Object> rows=new ArrayList<>();
                assertTrue(saved.restore(panel,rows,new ArrayList<>(),Map.of("track/0",first,"track/1",second)).isEmpty());
                assertFalse(saved.horizontal);
                assertTrue(saved.circular);
                assertEquals("细胞 <A> & B\nsample",panel.getSettings().centerTitle);
                assertEquals(List.of(second,panel.getLayers().get(0),first),rows);
                assertTrue(panel.getLayers().get(0).locked);
                assertEquals("A&B",panel.getLayers().get(0).labels.get(0).text);
                assertTrue(panel.isRingTrackHidden(second));
                assertFalse(panel.isRingTrackHidden(first));
                assertEquals(new Color(35,51,182,150),panel.getRingConfig(first).color);
                assertEquals(Color.ORANGE,panel.getRingConfig(second).color);
                assertEquals(List.of("track/1"),saved.restore(panel,rows,new ArrayList<>(),Map.of("track/0",first)));
            } catch(Exception e) { throw new RuntimeException(e); }
        });
    }

    @Test public void legacySessionsAndInvalidExtension() throws Exception {
        Element root=session();
        assertNull(CircularProject.fromSession(root));
        var bad=root.getOwnerDocument().createElement(CircularProject.SESSION_ELEMENT);
        bad.setTextContent("{\"format\":42}");
        root.appendChild(bad);
        assertThrows(IOException.class,()->CircularProject.fromSession(root));
    }

    @Test public void onlySelectedLocalResourceMoves() throws Exception {
        Path dir=Files.createTempDirectory("session-move");
        String sessionPath=dir.resolve("test.xml").toString();
        String old=dir.resolve("old/a.bw").toString();
        String sameName=dir.resolve("other/a.bw").toString();
        String moved=Files.createFile(dir.resolve("a.bw")).toString();
        Element root=session();
        for(String path:List.of(old,sameName,"https://example.invalid/a.bw",moved)) {
            var resource=root.getOwnerDocument().createElement("Resource");
            resource.setAttribute("path",path);
            root.appendChild(resource);
        }
        var track=root.getOwnerDocument().createElement("Track");
        track.setAttribute("id",old);
        track.setAttribute(CircularProject.TRACK_REF,"track/3");
        root.appendChild(track);
        assertEquals(Set.of(old,sameName),SessionRelocation.missing(root,sessionPath));
        SessionRelocation.apply(root,Map.of(old,moved),sessionPath);
        assertEquals(moved,track.getAttribute("id"));
        assertEquals("track/3",track.getAttribute(CircularProject.TRACK_REF));
        assertEquals(Set.of(sameName),SessionRelocation.missing(root,sessionPath));
    }
}
