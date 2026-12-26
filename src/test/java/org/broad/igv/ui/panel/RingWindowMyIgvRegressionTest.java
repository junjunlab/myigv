package org.broad.igv.ui.panel;

import org.broad.igv.feature.Chromosome;
import org.broad.igv.feature.Cytoband;
import org.broad.igv.feature.genome.Genome;
import org.broad.igv.feature.genome.GenomeManager;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.*;

public class RingWindowMyIgvRegressionTest {
    @Test public void hg38SearchAndOverviewKeepIndependentWindows() throws Exception {
        Path pack=Path.of("pack");
        String path=Files.readAllLines(pack.resolve("manifest.tsv")).stream()
                .filter(line->line.contains("/hg38/cytoBandIdeo.txt.gz\t"))
                .findFirst().orElseThrow().split("\t")[1];
        var bands=new LinkedHashMap<String,List<Cytoband>>();
        try(var input=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(pack.resolve(path)))))) {
            for(String line;(line=input.readLine())!=null;) {
                String[] f=line.split("\t");
                bands.computeIfAbsent(f[0],k->new ArrayList<>()).add(
                        new Cytoband(f[0],Integer.parseInt(f[1]),Integer.parseInt(f[2]),f[3],f[4]));
            }
        }
        var genome=new Genome("hg38",new ArrayList<>(List.of(
                new Chromosome(0,"chr1",248956422),new Chromosome(1,"chr2",242193529))));
        genome.setCytobands(bands);
        var manager=GenomeManager.getInstance();
        var previous=manager.getCurrentGenome();
        try {
            manager.setCurrentGenomeForTest(genome);
            var panel=new CircularViewPanel();
            panel.showLocus("chr1",212320000,212400000);
            var state=panel.snapshot(false);
            var single=CircularViewPanel.buildOne(genome,"chr1",state.singleWindows,state.settings);
            assertEquals(1,visibleBands(single));
            var all=CircularViewPanel.buildAll(genome,state.zoom,state.windows,state.settings);
            assertEquals(63,visibleBands(all.stream().filter(s->s.name.equals("chr1")).findFirst().orElseThrow()));
            state.windows.put("chr1",new double[]{0,100000000});
            panel.apply(state);
            panel.showLocus("chr1",58778790,58786047);
            var file=Files.createTempDirectory("ring-zoom").resolve("windows.json");
            panel.snapshot(false).write(file);
            var restored=CircularProject.read(file);
            assertArrayEquals(new double[]{58778790,58786047},restored.singleWindows.get("chr1"),0);
            assertArrayEquals(new double[]{0,100000000},restored.windows.get("chr1"),0);
            panel.resetZoom();
            assertTrue(panel.snapshot(false).windows.isEmpty());
            assertTrue(panel.snapshot(false).singleWindows.isEmpty());
        } finally {manager.setCurrentGenomeForTest(previous);}
    }

    private long visibleBands(CircularViewPanel.ChrInfo sector) {
        return sector.cytobands.stream().filter(b->b.getEnd()>sector.viewStart && b.getStart()<sector.viewEnd).count();
    }
}
