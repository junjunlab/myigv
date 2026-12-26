package org.broad.igv.ui.panel;

import org.broad.igv.feature.Chromosome;
import org.broad.igv.feature.GeneSearchSources;
import org.broad.igv.feature.genome.Genome;
import org.broad.igv.feature.genome.GenomeManager;
import org.broad.igv.hic.HiCColorScale;
import org.broad.igv.ui.IGV;
import org.broad.igv.ui.action.SearchCommand;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.broad.igv.ui.panel.FigureGrid.*;
import static org.junit.Assert.*;

/** Regression tests for Figure batch robustness, settings save and physical canvas sizes. */
public class CoreRobustnessMyIgvRegressionTest {

    private Genome previousGenome;

    @Before
    public void rememberGenome() {
        previousGenome = GenomeManager.getInstance().getCurrentGenome();
        GeneSearchSources.clear();
    }

    @After
    public void restoreGenome() {
        GenomeManager.getInstance().setCurrentGenomeForTest(previousGenome);
        GeneSearchSources.clear();
    }

    private static void toyGenome() {
        GenomeManager.getInstance().setCurrentGenomeForTest(new Genome("toy",
                new ArrayList<>(List.of(new Chromosome(0, "chr1", 10000)))));
    }

    private static Settings settings() {
        return new Settings(1, 20, 14, 0, Align.REGION, false, true, FigureMath.Transform.RAW,
                FigureMath.Operation.INDIVIDUAL, Style.BARS, 0, 1, FigureMath.Contact.INDIVIDUAL, 0,
                FigureMath.Normalization.AS_STORED, 1, 1, 0, false, "", "SansSerif", 200, 100,
                HiCColorScale.Palette.VIRIDIS, "", "", 8, 28, Details.defaults());
    }

    private static Path wig(Path dir) throws Exception {
        StringBuilder text = new StringBuilder("fixedStep chrom=chr1 start=1 step=100\n");
        for (int i = 1; i <= 90; i++) text.append(i % 7 + 1).append('\n');
        Path path = dir.resolve("signal.wig");
        Files.writeString(path, text.toString());
        return path;
    }

    private static Path properties(Path dir, String... lines) throws Exception {
        Path path = dir.resolve("figure.properties");
        Files.writeString(path, String.join("\n", lines) + "\n");
        return path;
    }

    @Test
    public void unknownGeneIsUnresolvedWithoutAnIgvInstance() {
        toyGenome();
        List<SearchCommand.SearchResult> results =
                new SearchCommand(FrameManager.getDefaultFrame(), "MY_UNKNOWN_GENE", false)
                        .runSearch("MY_UNKNOWN_GENE");
        if (!IGV.hasInstance()) assertTrue("no IGV instance => no track lookup result", results.isEmpty());

        List<String> misses = new ArrayList<>();
        List<Region> regions = FigureGrid.regions("MY_UNKNOWN_GENE\nchr1:100-900", settings(), misses);
        assertEquals(1, regions.size());
        assertEquals("chr1:100-900", regions.get(0).locus());
        assertEquals(List.of("MY_UNKNOWN_GENE"), misses);
    }

    @Test
    public void batchExportsValidRegionsWhenATokenIsUnresolved() throws Exception {
        Path dir = Files.createTempDirectory("figure-batch-unresolved");
        Path sizes = dir.resolve("toy.chrom.sizes");
        Files.writeString(sizes, "chr1\t10000\n");
        Path wig = wig(dir);
        Path props = properties(dir,
                "Grid=false", "Units=px", "Width=600", "Height=300",
                "Row\\ height\\ (px)=80", "Font\\ size=14",
                "regions=MY_UNKNOWN_GENE\\nchr1:100-900");
        Path out = dir.resolve("out");

        Throwable error = assertThrows(Throwable.class, () ->
                new FigureBatch().run(new String[]{sizes.toString(), props.toString(), out.toString(), wig.toString()}));
        String message = String.valueOf(error.getMessage());
        assertFalse("batch crashed with: " + message, message.contains("IGV has not been initialized"));
        assertTrue("expected the summary unresolved error, got: " + message,
                message.contains("unresolved or failed"));

        String report = Files.readString(out.resolve("export_report.tsv"));
        assertTrue("unresolved row missing from report:\n" + report,
                report.contains("MY_UNKNOWN_GENE\t-\tUnresolved"));
        List<Path> images;
        try (var list = Files.list(out)) {
            images = list.filter(p -> p.getFileName().toString().endsWith(".png")).toList();
        }
        assertEquals("the valid region must still be exported", 1, images.size());
        assertTrue(Files.size(images.get(0)) > 1000);
        assertFalse("no failed row expected:\n" + report, report.contains("\tFailed:"));
    }

    @Test
    public void gridBatchExportsValidRegionsWhenATokenIsUnresolved() throws Exception {
        Path dir = Files.createTempDirectory("figure-grid-unresolved");
        Path sizes = dir.resolve("toy.chrom.sizes");
        Files.writeString(sizes, "chr1\t10000\n");
        Path wig = wig(dir);
        Path props = properties(dir,
                "Grid=true", "Columns=1", "Units=px", "Width=600", "Height=300",
                "Row\\ height\\ (px)=80", "Font\\ size=14",
                "regions=MY_UNKNOWN_GENE\\nchr1:100-900");
        Path out = dir.resolve("out");

        Throwable error = assertThrows(Throwable.class, () ->
                new FigureBatch().run(new String[]{sizes.toString(), props.toString(), out.toString(), wig.toString()}));
        String message = String.valueOf(error.getMessage());
        assertFalse(message, message.contains("IGV has not been initialized"));
        assertTrue("expected the unresolved summary, got: " + message, message.contains("unresolved"));

        String report = Files.readString(out.resolve("export_report.tsv"));
        assertTrue(report, report.contains("MY_UNKNOWN_GENE\t-\tUnresolved"));
        assertTrue(report, report.contains("chr1:100-900\tchr1:100-900\tgrid.png"));
        Path image = out.resolve("grid.png");
        assertTrue("valid regions should still be drawn as a grid", Files.isRegularFile(image) && Files.size(image) > 1000);
    }

    @Test
    public void saveSettingsOverwritesExistingFileAtomically() throws Exception {
        Path dir = Files.createTempDirectory("figure-settings");
        Path target = dir.resolve("figure.properties");
        Properties first = new Properties();
        first.setProperty("Title", "first");
        FigureDesigner.writeSettings(target, first);
        assertEquals("first", load(target).getProperty("Title"));

        Properties second = new Properties();
        second.setProperty("Title", "second");
        FigureDesigner.writeSettings(target, second);
        assertEquals("second", load(target).getProperty("Title"));
        try (var list = Files.list(dir)) {
            assertEquals("no temporary files should remain", 1, list.count());
        }
    }

    private static Properties load(Path path) throws Exception {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(path)) {
            p.load(in);
        }
        return p;
    }

    @Test
    public void physicalCanvasUnitsAcceptDecimals() {
        Properties mm = new Properties();
        mm.setProperty("Units", "mm");
        mm.setProperty("Width", "85");
        mm.setProperty("Height (0 auto)", "60");
        mm.setProperty("DPI", "300");
        assertArrayEquals(new int[]{1004, 709}, new FigureBatch(mm).canvasPixels());

        Properties inch = new Properties();
        inch.setProperty("Units", "inch");
        inch.setProperty("Width", "7.5");
        inch.setProperty("Height (0 auto)", "4");
        inch.setProperty("DPI", "300");
        assertArrayEquals(new int[]{2250, 1200}, new FigureBatch(inch).canvasPixels());

        Properties auto = new Properties();
        auto.setProperty("Units", "mm");
        auto.setProperty("Width", "85");
        auto.setProperty("Height (0 auto)", "0");
        int[] size = new FigureBatch(auto).canvasPixels();
        assertEquals(1004, size[0]);
        assertEquals("height 0 keeps the auto semantics", 0, size[1]);

        Properties badNumber = new Properties();
        badNumber.setProperty("Units", "mm");
        badNumber.setProperty("Width", "seven");
        IllegalArgumentException numberError = assertThrows(IllegalArgumentException.class,
                () -> new FigureBatch(badNumber).canvasPixels());
        assertTrue(numberError.getMessage().contains("Width"));
        assertTrue(numberError.getMessage().contains("seven"));

        Properties badHeight = new Properties();
        badHeight.setProperty("Units", "mm");
        badHeight.setProperty("Height (0 auto)", "tall");
        IllegalArgumentException heightError = assertThrows(IllegalArgumentException.class,
                () -> new FigureBatch(badHeight).canvasPixels());
        assertTrue(heightError.getMessage().contains("Height (0 auto)"));
        assertTrue(heightError.getMessage().contains("tall"));
    }

    @Test
    public void batchExportsMillimetreSizesAtConfiguredDpi() throws Exception {
        Path dir = Files.createTempDirectory("figure-batch-mm");
        Path sizes = dir.resolve("toy.chrom.sizes");
        Files.writeString(sizes, "chr1\t10000\n");
        Path wig = wig(dir);
        Path props = properties(dir,
                "Grid=false", "Units=mm", "Width=85", "Height\\ (0\\ auto)=60", "DPI=300",
                "Row\\ height\\ (px)=80", "Font\\ size=14", "regions=chr1:100-900");
        Path out = dir.resolve("out");

        new FigureBatch().run(new String[]{sizes.toString(), props.toString(), out.toString(), wig.toString()});
        List<Path> images;
        try (var list = Files.list(out)) {
            images = list.filter(p -> p.getFileName().toString().endsWith(".png")).toList();
        }
        assertEquals(1, images.size());
        BufferedImage image = ImageIO.read(images.get(0).toFile());
        assertEquals(1004, image.getWidth());
        assertEquals(709, image.getHeight());
    }
}
