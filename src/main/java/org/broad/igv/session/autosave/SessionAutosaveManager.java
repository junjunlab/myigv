package org.broad.igv.session.autosave;

import org.broad.igv.DirectoryManager;
import org.broad.igv.prefs.Constants;
import org.broad.igv.prefs.PreferencesManager;
import org.broad.igv.session.Session;
import org.broad.igv.session.SessionWriter;
import org.broad.igv.ui.IGV;

import javax.swing.SwingUtilities;
import javax.xml.stream.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** Only manage files bearing a myIGV autosave filename. Never rotate a previous
 * checkpoint until a replacement has been written successfully. */
public final class SessionAutosaveManager {
    private static final String EXIT = "exit_session_autosave.xml";
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH-mm-ss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);
    // Also recognize legacy hh:mm:ss names from Unix installations.
    private static final Pattern TIMED = Pattern.compile(
            "session_autosave\\d{4}-\\d{2}-\\d{2}T\\d{2}[:-]\\d{2}[:-]\\d{2}\\.\\d{3}Z(?:-[0-9a-f]{8})?\\.xml");
    private static final Comparator<File> NEWEST =
            Comparator.comparingLong(File::lastModified).thenComparing(File::getName).reversed();

    private static Path directory() { return DirectoryManager.getAutosaveDirectory().toPath(); }

    private static boolean regular(File file) {
        return Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && file.length() > 0;
    }

    public static Optional<File> getExitSessionAutosaveFile() {
        return Optional.of(directory().resolve(EXIT).toFile()).filter(SessionAutosaveManager::regular);
    }

    public static void saveExitSessionAutosaveFile(Session session) throws IOException {
        new SessionWriter().saveSession(session, directory().resolve(EXIT).toFile());
    }

    static File[] files(Path dir, boolean withExit) {
        File[] matches = dir.toFile().listFiles(file -> (TIMED.matcher(file.getName()).matches()
                || withExit && EXIT.equals(file.getName())) && regular(file));
        if (matches == null) return new File[0];
        Arrays.sort(matches, NEWEST);
        return matches;
    }

    public static File[] getTimedSessionAutosaveFiles() { return files(directory(), false); }

    static Path nextFile(Path dir) {
        return dir.resolve("session_autosave" + STAMP.format(Instant.now()) + "-"
                + UUID.randomUUID().toString().substring(0,8) + ".xml");
    }

    public static void saveTimedSessionAutosaveFile(Session session) throws IOException {
        int keep = PreferencesManager.getPreferences().getAsInt(Constants.AUTOSAVES_TO_KEEP);
        if (keep <= 0) return;
        Path target = nextFile(directory());
        // Snapshot the Swing models on the EDT. Never hold a directory lock while waiting for it.
        FutureTask<String> snapshot = new FutureTask<>(() -> {
            if (IGV.hasInstance() && IGV.getInstance().isRestoringSession()) return null;
            return new SessionWriter().createXmlFromSession(session, target.toFile());
        });
        if (SwingUtilities.isEventDispatchThread()) snapshot.run();
        else SwingUtilities.invokeLater(snapshot);
        try {
            String xml = snapshot.get();
            if (xml != null) publish(target, xml, keep);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Autosave interrupted", ex);
        } catch (ExecutionException ex) {
            throw new IOException("Failed to capture session", ex.getCause());
        }
    }

    static synchronized void publish(Path target, String xml, int keep) throws IOException {
        if (keep < 1 || !TIMED.matcher(target.getFileName().toString()).matches())
            throw new IOException("Invalid autosave target or retention.");
        if (xml == null || xml.isBlank() || !complete(new ByteArrayInputStream(
                xml.getBytes(java.nio.charset.StandardCharsets.UTF_8))))
            throw new IOException("Incomplete session. Previous backups retained.");
        SessionWriter.writeXml(target, xml);
        int remaining = keep - 1;
        for (File old : files(target.getParent(), false)) {
            if (old.toPath().equals(target) || !complete(old)) continue;
            if (remaining-- <= 0) Files.deleteIfExists(old.toPath());
        }
    }

    // Scan without loading another full document into memory. A partial latest
    // save must not hide the last usable recovery point.
    private static boolean complete(File file) {
        try (var stream = new BufferedInputStream(Files.newInputStream(file.toPath()))) {
            return complete(stream);
        } catch (IOException ex) { return false; }
    }

    private static boolean complete(InputStream stream) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            var reader = factory.createXMLStreamReader(stream);
            try {
                if (reader.nextTag() != XMLStreamConstants.START_ELEMENT
                        || !"Session".equalsIgnoreCase(reader.getLocalName())) return false;
                while (reader.hasNext()) reader.next();
                return true;
            } finally { reader.close(); }
        } catch (XMLStreamException ex) { return false; }
    }

    static Optional<File> latest(Path dir) {
        return Arrays.stream(files(dir,true)).filter(SessionAutosaveManager::complete).findFirst();
    }

    public static Optional<File> getMostRecentAutosaveFile() throws IOException { return latest(directory()); }
}
