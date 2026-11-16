package org.broad.igv.sam.reader;

import htsjdk.samtools.SamInputResource;
import htsjdk.samtools.SamReader;
import htsjdk.samtools.SamReaderFactory;
import htsjdk.samtools.ValidationStringency;
import htsjdk.samtools.seekablestream.ByteArraySeekableStream;
import htsjdk.samtools.seekablestream.SeekableStream;
import org.broad.igv.logging.LogManager;
import org.broad.igv.logging.Logger;
import org.broad.igv.exceptions.DataLoadException;
import org.broad.igv.sam.cram.IGVReferenceSource;
import org.broad.igv.ui.util.MessageUtils;
import org.broad.igv.ui.util.UIUtilities;
import org.broad.igv.util.FileUtils;
import org.broad.igv.util.HttpUtils;
import org.broad.igv.util.ResourceLocator;
import org.broad.igv.util.URLUtils;
import org.broad.igv.util.stream.IGVSeekableStreamFactory;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Simple pool for reusing SamReader instances.  The SamReader query object is not thread safe, so if triggering
 * multiple queries in parallel, which can easily occur in IGV,  a new SamReader instance is needed for each query.
 * When the query is completed "freeReader(reader)" is called which makes the reader available for future queries.
 * Its assumed that SamReader is lightweight, no attempt is made to limit the pool size or dispose of old instances.
 * In practice the pool will rarely grow to more than a few readers.
 */
public class SamReaderPool {

    public static final int BUFFER_SIZE = 512000;
    private static Logger log = LogManager.getLogger(SamReaderPool.class);
    private ResourceLocator locator;
    private boolean requireIndex;
    private List<SamReader> availableReaders;
    byte [] indexBytes;

    /**
     * Serializes index creation so that concurrent readers (IGV loads tracks from several
     * threads) do not try to build the same .bai twice.
     */
    private static final Object BAM_INDEX_LOCK = new Object();

    /**
     * Reason the most recent automatic BAM index creation failed, if any. Used to explain the
     * failure in the fallback "enter index path" dialog.
     */
    private String indexCreationError;

    public SamReaderPool(ResourceLocator locator, boolean requireIndex) {
        this.locator = locator;
        this.requireIndex = requireIndex;
        availableReaders = Collections.synchronizedList(new ArrayList<>());
    }

    public synchronized SamReader getReader() throws IOException {
        if (availableReaders.size() > 0) {
            return availableReaders.remove(0);
        } else {
            return createReader();
        }
    }

    public synchronized SamReader getReaderIterator() throws IOException {
        return createReader(1000000);
    }

    public void freeReader(SamReader reader) {
        availableReaders.add(reader);
    }

    public void close() throws IOException {
        for (SamReader reader : availableReaders) {
            reader.close();
        }
        availableReaders.clear();
    }

    private SamReader createReader() throws IOException {
        return createReader(BUFFER_SIZE);
    }

    private SamReader createReader(int bufferSize) throws IOException {

        boolean isLocal = locator.isLocal();
        final SamReaderFactory factory = SamReaderFactory.makeDefault().
                referenceSource(new IGVReferenceSource()).
                validationStringency(ValidationStringency.SILENT).
                enable(SamReaderFactory.Option.DONT_MEMORY_MAP_INDEX);
        SamInputResource resource;

        if (isLocal) {
            resource = SamInputResource.of(new File(locator.getPath()));
        } else if (locator.isHtsget()) {
            requireIndex = false;
            URI uri = null;
            try {
                // This looks very hacky, but the htsjdk will not recognize an htsget server with https (or http) scheme
                String htsgetUriString = locator.getPath()
                        .replace("https://", "htsget://")
                        .replace("http://", "htsget://");
                uri = new URI(htsgetUriString);
            } catch (URISyntaxException e) {
                throw new RuntimeException(e);
            }
            resource = SamInputResource.of(uri);
        } else if (isSftp(locator.getPath())) {
            // java.net.URL has no handler for sftp, so the String overload of the factory is
            // required here: it dispatches to IGVSeekableSftpStream.
            String path = locator.getPath();
            SeekableStream ss = IGVSeekableStreamFactory.getInstance().getStreamFor(path);
            resource = requireIndex
                    ? SamInputResource.of(bufferSize == 0 ? ss :
                        IGVSeekableStreamFactory.getInstance().getBufferedStream(ss, bufferSize))
                    : SamInputResource.of(new BufferedInputStream(ss, 512000));
        } else {
            URL url = HttpUtils.createURL(locator.getPath());
            if (requireIndex) {
                // If using an index need a seekable stream
                SeekableStream ss = IGVSeekableStreamFactory.getInstance().getStreamFor(url);
                resource = SamInputResource.of(
                        bufferSize == 0 ? ss :
                        IGVSeekableStreamFactory.getInstance().getBufferedStream(ss, bufferSize));
            } else {
                resource = SamInputResource.of(new BufferedInputStream(HttpUtils.getInstance().openConnectionStream(url), 512000));
            }
        }

        if (requireIndex) {

            String indexPath = getExplicitIndexPath(locator);
            if (indexPath == null || indexPath.length() == 0) {
                indexPath = getIndexPath(locator.getPath());
            }
            if (isLocal) {
                File indexFile = new File(indexPath);
                resource = resource.index(indexFile);
            } else {
                // Don't use seekable stream for remoted indeces, can result in hundreds of http requests.
                if(indexBytes == null) {
                    if (isSftp(indexPath)) {
                        indexBytes = readAllBytes(indexPath);
                    } else {
                        indexBytes = HttpUtils.getInstance().getContentsAsBytes(HttpUtils.createURL(indexPath), null);
                    }
                }
                ByteArraySeekableStream stream = new ByteArraySeekableStream(indexBytes);
                resource = resource.index(stream);
            }
        }

        return factory.open(resource);
    }

    /**
     * java.net.URL has no URLStreamHandler for sftp, so sftp paths must go through the
     * String overload of the seekable stream factory instead of being wrapped in a URL.
     */
    private static boolean isSftp(String path) {
        return path != null && path.toLowerCase().startsWith("sftp:");
    }

    /**
     * Read a remote index fully into memory over SFTP.  The HTTP helper cannot be used here:
     * it starts by constructing a java.net.URL, which rejects the sftp protocol.
     */
    private static byte[] readAllBytes(String indexPath) throws IOException {
        try (SeekableStream stream = IGVSeekableStreamFactory.getInstance().getStreamFor(indexPath)) {
            long length = stream.length();
            if (length < 0 || length > Integer.MAX_VALUE) {
                throw new IOException("Unsupported index length: " + length);
            }
            byte[] bytes = new byte[(int) length];
            stream.readFully(bytes);
            return bytes;
        } catch (IOException e) {
            throw new DataLoadException("Error reading SFTP index " + indexPath + ": " + e.getMessage(), indexPath);
        }
    }

    /**
     * Existence check for a (possibly remote) index.  SFTP needs the seekable stream factory;
     * every other protocol keeps its original code path.
     */
    private static boolean remoteResourceExists(String path) {
        if (isSftp(path)) {
            try (SeekableStream stream = IGVSeekableStreamFactory.getInstance().getStreamFor(path)) {
                return stream.length() > 0;
            } catch (IOException e) {
                return false;
            }
        }
        return FileUtils.resourceExists(path);
    }

    /**
     * Fetch an explicitly set index path, either via the ResourceLocator or as a parameter in a URL
     *
     * @param locator
     * @return the index path, or null if no index path is set
     */
    private String getExplicitIndexPath(ResourceLocator locator) {

        String p = locator.getPath().toLowerCase();
        String idx = locator.getIndexPath();

        if (idx == null && (p.startsWith("http://") || p.startsWith("https://"))) {
            try {
                URL url = HttpUtils.createURL(locator.getPath());
                String queryString = url.getQuery();
                if (queryString != null) {
                    Map<String, String> parameters = URLUtils.parseQueryString(queryString);
                    if (parameters.containsKey("index")) {
                        idx = parameters.get("index");

                    }
                }
            } catch (MalformedURLException e) {
                log.error("Error parsing url: " + locator.getPath());
            }
        }
        return idx;
    }

    /**
     * Try to guess the index path.
     *
     * @param pathOrURL
     * @return
     * @throws IOException
     */
    private String getIndexPath(String pathOrURL) throws IOException {

        List<String> pathsTried = new ArrayList<String>();

        String indexPath;

        if (URLUtils.isURL(pathOrURL)) {

            String path = URLUtils.getPath(pathOrURL);

            if (path.endsWith(".bam")) {
                // Try .bam.bai
                indexPath = URLUtils.addExtension(pathOrURL, ".bai");
                pathsTried.add(indexPath);
                if (remoteResourceExists(indexPath)) {
                    return indexPath;
                }

                // Try .bai
                indexPath = URLUtils.replaceExtension(pathOrURL, ".bam", ".bai");
                pathsTried.add(indexPath);
                if (remoteResourceExists(indexPath)) {
                    return indexPath;
                }

                // Try .bam.csi
                indexPath = URLUtils.addExtension(pathOrURL, ".csi");
                pathsTried.add(indexPath);
                if (remoteResourceExists(indexPath)) {
                    return indexPath;
                }

                // Try .csi
                indexPath = URLUtils.replaceExtension(pathOrURL, ".bam", ".csi");
                pathsTried.add(indexPath);
                if (remoteResourceExists(indexPath)) {
                    return indexPath;
                }
            }

            //  cram
            if (path.endsWith(".cram")) {
                indexPath = URLUtils.addExtension(pathOrURL, ".crai");
                if (remoteResourceExists(indexPath)) {
                    pathsTried.add(indexPath);
                    return indexPath;
                } else {
                    indexPath = pathOrURL.substring(0, pathOrURL.length() - 5) + ".crai";
                    if (remoteResourceExists(indexPath)) {
                        return indexPath;
                    }
                }
            }


        } else {
            // Local file

            indexPath = pathOrURL + ".bai";

            if (FileUtils.resourceExists(indexPath)) {
                return indexPath;
            }

            if (indexPath.contains(".bam.bai")) {
                indexPath = indexPath.replaceFirst(".bam.bai", ".bai");
                pathsTried.add(indexPath);
                if (FileUtils.resourceExists(indexPath)) {
                    return indexPath;
                }
            } else {
                indexPath = indexPath.replaceFirst(".bai", ".bam.bai");
                pathsTried.add(indexPath);
                if (FileUtils.resourceExists(indexPath)) {
                    return indexPath;
                }
            }


            // Try .bam.csi
            indexPath = pathOrURL + ".csi";
            pathsTried.add(indexPath);
            if (FileUtils.resourceExists(indexPath)) {
                return indexPath;
            }

            // Try .csi
            if (pathOrURL.endsWith(".bam")) {
                indexPath = pathOrURL.substring(0, pathOrURL.length() - 4) + ".csi";
                pathsTried.add(indexPath);
                if (FileUtils.resourceExists(indexPath)) {
                    return indexPath;
                }
            }

            if (pathOrURL.endsWith(".cram")) {
                indexPath = pathOrURL + ".crai";
                if (FileUtils.resourceExists(indexPath)) {
                    return indexPath;
                } else {
                    indexPath = pathOrURL.substring(0, pathOrURL.length() - 5) + ".crai";
                    if (FileUtils.resourceExists(indexPath)) {
                        return indexPath;
                    }
                }
            }


        }

        // Local BAM without an index: build one next to the BAM and use it.  Aligners such as
        // STAR / HISAT2 write <sample>.bam without a .bai, which used to stop the load with a
        // "please enter path to index file" prompt.
        final boolean isLocalBam = !URLUtils.isURL(pathOrURL) && pathOrURL.toLowerCase().endsWith(".bam");
        if (isLocalBam) {
            String createdIndex = createBamIndexNearby(pathOrURL);
            if (createdIndex != null) {
                locator.setIndexPath(createdIndex);
                return createdIndex;
            }
        }

        String defaultValue = pathOrURL + (pathOrURL.endsWith(".cram") ? ".crai" : ".bai");
        indexPath = MessageUtils.showInputDialog(buildIndexPrompt(pathOrURL, isLocalBam, defaultValue), defaultValue);
        if (indexPath != null && remoteResourceExists(indexPath)) {
            locator.setIndexPath(indexPath);
            return indexPath;
        }

        StringBuilder msg = new StringBuilder();
        if (isLocalBam) {
            msg.append("An index is required to view this BAM file, but none was found and creating one automatically failed.<br>");
            if (indexCreationError != null) {
                msg.append("<br><b>Reason:</b> ").append(escapeHtml(indexCreationError)).append("<br>");
            }
        } else {
            msg.append("An index is required to view this file, but none was found.<br>");
        }
        msg.append("<br>Paths tried:");
        for (String p : pathsTried) {
            msg.append("<br>&nbsp;&nbsp;").append(escapeHtml(p));
        }
        throw new DataLoadException(msg.toString(), indexPath);
    }

    /**
     * Create a .bai index next to a local BAM file.
     *
     * @return the path of the usable index, or null if it could not be created
     */
    private String createBamIndexNearby(String bamPath) {

        final File bamFile = new File(bamPath);
        final File indexFile = new File(bamPath + ".bai");

        synchronized (BAM_INDEX_LOCK) {

            // Another reader may have finished the job while we were waiting for the lock.
            if (indexFile.isFile() && indexFile.length() > 0) {
                return indexFile.getAbsolutePath();
            }

            indexCreationError = null;

            if (!bamFile.isFile()) {
                indexCreationError = "BAM file not found: " + bamPath;
                return null;
            }

            log.info("No index found for " + bamPath + ", creating " + indexFile.getAbsolutePath());
            setStatusMessage("No index found - creating " + indexFile.getName() + " ...");

            try {
                BamIndexBuilder.createIndex(bamFile, indexFile);
                setStatusMessage("BAM index created: " + indexFile.getAbsolutePath());
                return indexFile.getAbsolutePath();
            } catch (Exception e) {
                indexCreationError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.error("Failed to create BAM index for " + bamPath, e);
                setStatusMessage("Failed to create BAM index: " + indexCreationError);
                return null;
            }
        }
    }

    /**
     * Build the prompt shown when the index could not be located or created automatically.
     */
    private String buildIndexPrompt(String pathOrURL, boolean isLocalBam, String defaultIndexPath) {
        StringBuilder sb = new StringBuilder("<html>");
        sb.append("<b>No index (.bai / .csi) was found for this file.</b><br><br>");
        sb.append(escapeHtml(pathOrURL)).append("<br><br>");

        if (isLocalBam) {
            sb.append("Tried to create one automatically at:<br>&nbsp;&nbsp;")
                    .append(escapeHtml(defaultIndexPath))
                    .append("<br>");
            if (indexCreationError != null) {
                sb.append("<br><font color='#b00020'>Automatic index creation failed: ")
                        .append(escapeHtml(indexCreationError))
                        .append("</font><br>");
            }
            sb.append("<br>Enter the path to an existing index file, or Cancel to abort loading:");
        } else {
            sb.append("Remote files cannot be indexed automatically.<br><br>")
                    .append("Please enter the path to an index file:");
        }
        return sb.toString();
    }

    private static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static void setStatusMessage(final String message) {
        UIUtilities.invokeOnEventThread(() -> MessageUtils.setStatusBarMessage(message));
    }

}
