package org.broad.igv.ui.panel;

import org.broad.igv.Globals;
import org.broad.igv.feature.Chromosome;
import org.broad.igv.feature.genome.Genome;
import org.broad.igv.feature.genome.GenomeManager;
import org.broad.igv.feature.GeneSearchIndex;
import org.broad.igv.feature.GeneSearchSources;
import org.broad.igv.track.*;
import org.broad.igv.util.ResourceLocator;
import java.nio.file.*;
import java.util.*;
import static org.broad.igv.ui.panel.FigureGrid.*;
import static org.broad.igv.ui.panel.FigureMath.*;

/** Local, headless rendering using the same model and renderer as Figure Designer. */
public final class FigureBatch {
    private final Properties p;
    FigureBatch(){this(new Properties());}
    FigureBatch(Properties properties){p=properties;}
    private int integer(String k,int d){
        String value=p.getProperty(k);
        if(value==null) return d;
        try{return Integer.parseInt(value.trim());}
        catch(NumberFormatException e){throw new IllegalArgumentException("Expected a whole number for "+k+", got '"+value+"'.");}
    }
    private double decimal(String k,double d){
        String value=p.getProperty(k);
        if(value==null) return d;
        try{return Double.parseDouble(value.trim());}
        catch(NumberFormatException e){throw new IllegalArgumentException("Expected a number for "+k+", got '"+value+"'.");}
    }
    /** Canvas size in pixels, converting physical units with the configured DPI. Height 0 means auto. */
    int[] canvasPixels() {
        int dpi=integer("DPI",300);
        if(dpi<36 || dpi>2400) throw new IllegalArgumentException("DPI must be 36–2400, got "+dpi+".");
        String units=p.getProperty("Units","px").trim();
        double factor=switch(units) {
            case "mm"->dpi/25.4;
            case "cm"->dpi/2.54;
            case "inch"->dpi;
            case "px"->1;
            default->throw new IllegalArgumentException("Unknown size units '"+units+"' for Units (expected px, mm, cm or inch).");
        };
        String widthText=p.getProperty("Width","1600"), heightText=p.getProperty("Height (0 auto)","0");
        double w=decimal("Width",1600)*factor, h=decimal("Height (0 auto)",0)*factor;
        if(!Double.isFinite(w) || !Double.isFinite(h) || w<0 || h<0 || w>20000.0 || h>20000.0)
            throw new IllegalArgumentException("Invalid canvas dimensions for Width="+widthText+" and Height (0 auto)="+heightText
                    +" ("+units+" at "+dpi+" DPI).");
        int width=(int)Math.round(w), height=(int)Math.round(h);
        if(width<100 || width>20000 || height>20000)
            throw new IllegalArgumentException("Invalid canvas dimensions: "+width+" x "+height+" px (width 100–20000, height 0–20000).");
        return new int[]{width,height};
    }
    private boolean flag(String k){
        String value=p.getProperty(k,"false").trim();
        if(!value.equalsIgnoreCase("true")&&!value.equalsIgnoreCase("false"))
            throw new IllegalArgumentException("Expected true or false for "+k);
        return Boolean.parseBoolean(value);
    }
    private <T extends Enum<T>> T choice(String k,T fallback) {
        return Enum.valueOf(fallback.getDeclaringClass(),p.getProperty(k,fallback.name()));
    }
    public static void main(String[] args) {
        try {
            if(args.length==1 && args[0].equals("--version")){System.out.println(Globals.VERSION);return;}
            if(args.length==1 && args[0].equals("--help")){
                System.out.println("FigureBatch sizes.chrom.sizes figure.properties new-output-folder [tracks...]");
                System.out.println("Set Grid=true to export one grid. Default: one file per region. See examples/figure-grid.properties.");
                return;
            }
            if(args.length<3) throw new IllegalArgumentException("Usage: FigureBatch sizes.chrom.sizes figure.properties new-output-folder [track files...]");
            Globals.setHeadless(true);
            new FigureBatch().run(args);
        }catch(Exception e){e.printStackTrace();System.exit(1);}
    }
    void run(String[] args)throws Exception {
        Path sizes=Path.of(args[0]), file=Path.of(args[1]), output=Path.of(args[2]);
        try(var reader=Files.newBufferedReader(file)){p.load(reader);}
        var chromosomes=new ArrayList<Chromosome>();
        for(String line:Files.readAllLines(sizes)) {
            if(line.isBlank()||line.startsWith("#"))continue;
            String[] f=line.trim().split("\\s+");
            chromosomes.add(new Chromosome(chromosomes.size(),f[0],Integer.parseInt(f[1])));
        }
        var genome=new Genome(sizes.getFileName().toString().replace(".chrom.sizes",""),chromosomes);
        GenomeManager.getInstance().setCurrentGenome(genome);
        List<String> files=new ArrayList<>();
        if(args.length>3) files.addAll(Arrays.asList(args).subList(3,args.length));
        else for(int i=0;p.containsKey("track."+i)||p.containsKey("source."+i);i++) {
            String path=p.getProperty("source."+i);
            if(path==null)throw new IllegalArgumentException("Supply local track files for all selected tracks.");
            files.add(path);
        }
        if(args.length>3) {
            p.stringPropertyNames().stream().filter(k->k.matches("(source|track|name|color)\\.[0-9]+")).toList().forEach(p::remove);
            for(int i=0;i<files.size();i++) p.setProperty("source."+i,Path.of(files.get(i)).toAbsolutePath().normalize().toString());
        }
        if(files.isEmpty())throw new IllegalArgumentException("No local track files.");
        List<Track> tracks=new ArrayList<>();
        try {
            for(int filesIndex=0;filesIndex<files.size();filesIndex++) {
                String path=files.get(filesIndex);
                if(!Files.isRegularFile(Path.of(path)))throw new IllegalArgumentException("Missing local file: "+path);
                var locator=new ResourceLocator(Path.of(path).toAbsolutePath().toString());
                List<Track> loaded=new TrackLoader().load(locator,genome);
                if(loaded.isEmpty())throw new IllegalArgumentException("Unsupported or empty track "+path);
                if(args.length==3 && p.containsKey("track."+filesIndex) && loaded.size()>1) {
                    String id=p.getProperty("track."+filesIndex);
                    var matches=loaded.stream().filter(t->Objects.equals(id,t.getId())).toList();
                    if(matches.size()!=1) throw new IllegalArgumentException("Cannot identify saved track "+id);
                    for(var t:loaded) if(t!=matches.get(0)) t.unload();
                    loaded=matches;
                }
                if(args.length==3 && loaded.size()==1) {
                    int i=filesIndex;
                    Track track=loaded.get(0);
                    if(p.containsKey("name."+i))track.setName(p.getProperty("name."+i));
                    if(p.containsKey("color."+i))track.setColor(new java.awt.Color(integer("color."+i,0),true));
                }
                tracks.addAll(loaded);
                if(path.toLowerCase(Locale.ROOT).matches(".*\\.(gtf|gff3?|gvf)(\\.gz)?")) {
                    var index=new GeneSearchIndex(locator.getPath(),path);
                    index.build();GeneSearchSources.setSelected(index);
                }
            }
            draw(tracks,output);
        } finally {for (var track:tracks)track.unload();}
    }
    static Settings settings(Properties properties, boolean grid) {
        return new FigureBatch(properties).parse(grid);
    }
    private Settings parse(boolean grid) {
        var contact=choice("Comparison",Contact.INDIVIDUAL);
        if(contact!=Contact.INDIVIDUAL&&!flag("Matched inputs"))throw new IllegalArgumentException("Confirm assembly and normalization by setting Matched\\ inputs=true");
        return new Settings(grid?integer("Columns",2):1,integer("Spacing (px)",24),integer("Font size",17),integer("Flank (bp)",0),
                choice("Align",Align.REGION),flag("Orient by strand"),flag("Shared ranges"),choice("Transform",Transform.RAW),
                choice("Operation",Operation.INDIVIDUAL),choice("Style",DEFAULT_STYLE),integer("Smooth radius",0),
                decimal("Multiplier",1),contact,integer("Bin bp (0 auto)",0),choice("Normalization",Normalization.AS_STORED),
                decimal("Pseudocount",1),decimal("Pseudocount Hi-C",1),decimal("Loop min. score",-1e30),
                flag("Longest per name"),p.getProperty("Title",""),p.getProperty("Font","SansSerif"),integer("Row height (px)",110),
                decimal("Clip percentile",100),choice("Palette",org.broad.igv.hic.HiCColorScale.Palette.VIRIDIS),
                p.getProperty("Only this gene",""),p.getProperty("Highlight gene",""),integer("Exon height",8),integer("Arrow spacing",28),
                new Details(integer("Signal bins",800),integer("Loop min bp",0),integer("Loop max bp (0 off)",0),
                        flag("Weight loop lines"),flag("Panel letters"),flag("Genomic axis"),choice("Signal colors",TrackPropertiesDialog.Colors.SINGLE)));
    }
    private void draw(List<Track> tracks, Path output)throws Exception {
        boolean asGrid=flag("Grid");
        var cfg=parse(asGrid);
        if(cfg.op()!=Operation.INDIVIDUAL && tracks.stream().noneMatch(t->t instanceof DataTrack))
            throw new IllegalArgumentException("No signal tracks selected.");
        int dpi=integer("DPI",300);
        int[] canvas=canvasPixels();
        int w=canvas[0], height=canvas[1];
        String name=p.getProperty("Format","PNG");
        var format=Arrays.stream(CircularExporter.Format.values()).filter(f->f.name().equals(name)||f.toString().equals(name)).findFirst().orElseThrow();
        List<String> missing=new ArrayList<>();
        var regions=FigureGrid.regions(p.getProperty("regions",""),cfg,missing);
        if(regions.isEmpty() && missing.isEmpty()) throw new IllegalArgumentException("No regions supplied.");
        if(asGrid) {
            if(regions.size()>60) throw new IllegalArgumentException("Grid requires 1–60 regions.");
            if(regions.isEmpty()) throw new IllegalArgumentException("Grid requires 1–60 regions. Unresolved: "+missing);
        }
        Files.createDirectory(output);
        try(var out=Files.newBufferedWriter(output.resolve("figure.properties"))) {
            p.store(out,"myIGV Figure Designer");
        }
        if(asGrid) {
            List<Facet> facets=new ArrayList<>();
            int span=FigureGrid.gridSpan(regions,cfg);
            for(var r:regions) facets.add(FigureGrid.load(r,tracks,cfg,span));
            var grid=new FigureGrid(cfg,facets);
            grid.shareRanges();
            Path path=output.resolve("grid."+format.extension);
            CircularExporter.export(grid,path.toFile(),format,w,height>0?height:grid.autoHeight(),dpi);
            try(var out=Files.newBufferedWriter(output.resolve("export_report.tsv"))) {
                out.write("region\tlocus\tresult\n");
                for(String m:missing)out.write(m+"\t-\tUnresolved\n");
                for(var r:regions)out.write(r.label()+"\t"+r.locus()+"\t"+path.getFileName()+"\n");
            }
            if(!missing.isEmpty()) throw new IllegalArgumentException(
                    "Check export_report.tsv for "+missing.size()+" unresolved regions.");
            return;
        }
        List<Path> pdfs=new ArrayList<>();
        try(var out=Files.newBufferedWriter(output.resolve("export_report.tsv"))) {
            out.write("region\tlocus\tresult\n");
            for(String m:missing)out.write(m+"\t-\tUnresolved\n");
            int i=0;
            for(var region:regions) {
                String stem=String.format(Locale.ROOT,"%04d_",++i)+region.label().replaceAll("[^\\p{L}\\p{N}_.-]","_");
                Path path=output.resolve(stem+"."+format.extension);
                try {
                    var facet=FigureGrid.load(region,tracks,cfg,0);
                    var grid=new FigureGrid(cfg,List.of(facet));
                    grid.shareRanges();
                    int h=height>0?height:grid.autoHeight();
                    CircularExporter.export(grid,path.toFile(),format,w,h,dpi);
                    if(format==CircularExporter.Format.PDF)pdfs.add(path);
                    out.write(region.label()+"\t"+region.locus()+"\t"+path.getFileName()+"\n");
                }catch(Exception e){
                    missing.add(region.label());out.write(region.label()+"\t"+region.locus()+"\t"+e.getMessage()+"\n");
                }
            }
        }
        CircularExporter.mergePdf(pdfs,output.resolve("combined.pdf"));
        if(!missing.isEmpty())throw new IllegalArgumentException("Check export_report.tsv for "+missing.size()+" unresolved or failed regions.");
    }
}
