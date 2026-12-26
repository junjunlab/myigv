package org.broad.igv.session.autosave;

import org.broad.igv.session.SessionWriter;
import org.junit.Test;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import static org.junit.Assert.*;
import static org.broad.igv.session.autosave.SessionAutosaveManager.*;

public class AutosaveMyIgvRegressionTest {
    private static final String XML = "<Session genome=\"test\"><Resources/></Session>";

    @Test public void rotationOnlyTouchesOurTimedSessions() throws Exception {
        Path dir = Files.createTempDirectory("autosave test");
        Path exit = Files.writeString(dir.resolve("exit_session_autosave.xml"),XML);
        Path manual = Files.writeString(dir.resolve("manual.xml"),XML);
        Path other = Files.writeString(dir.resolve("session_autosave_personal.xml"),XML);
        Path temp = Files.writeString(dir.resolve("session-123.part"),"in progress");
        Path old = nextFile(dir);
        assertFalse(old.getFileName().toString().contains(":"));
        publish(old,XML,2);
        Files.setLastModifiedTime(old,FileTime.fromMillis(2000));
        Path middle = nextFile(dir);
        publish(middle,XML,2);
        Files.setLastModifiedTime(middle,FileTime.fromMillis(3000));
        Path fresh = nextFile(dir);
        publish(fresh,XML,2);
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(middle));
        assertTrue(Files.exists(fresh));
        assertEquals(2, files(dir,false).length);
        assertEquals(XML,Files.readString(exit));
        assertEquals(XML,Files.readString(manual));
        assertEquals(XML,Files.readString(other));
        assertEquals("in progress",Files.readString(temp));
    }

    @Test public void recoverySkipsNewerTruncatedXmlAndUnrelatedFiles() throws Exception {
        Path dir = Files.createTempDirectory("recovery");
        Path previous = nextFile(dir);
        publish(previous,XML,1);
        Files.setLastModifiedTime(previous,FileTime.fromMillis(1000));
        Files.writeString(nextFile(dir),"<Session><Track>");
        Files.writeString(dir.resolve("exit_session_autosave.xml"),"<not-a-session/>");
        Files.writeString(dir.resolve("newer.xml"),XML);
        Files.writeString(dir.resolve("session-000.part"),XML);
        assertEquals(previous.toFile(),latest(dir).orElseThrow());
        Path failed = nextFile(dir);
        assertThrows(IOException.class,() -> publish(failed,"<Session>",1));
        assertFalse(Files.exists(failed));
        assertEquals(XML,Files.readString(previous));
    }

    @Test public void failedSavePreservesDestinationAndLeavesNoPartial() throws Exception {
        Path dir = Files.createTempDirectory("atomic-session");
        Path file = dir.resolve("previous.xml");
        SessionWriter.writeXml(file, XML);
        assertThrows(IOException.class,()->SessionWriter.writeXml(file,null));
        assertEquals(XML,Files.readString(file));
        Path occupied = Files.createDirectory(dir.resolve("occupied"));
        Files.writeString(occupied.resolve("keep.txt"), "keep");
        assertThrows(IOException.class,()->SessionWriter.writeXml(occupied,XML));
        try (var contents = Files.list(dir)) { assertEquals(2,contents.count()); }
        assertEquals("keep", Files.readString(occupied.resolve("keep.txt")));
    }
}
