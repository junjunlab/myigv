package org.broad.igv.ui.panel;

import org.broad.igv.bedpe.InteractionTrack;
import org.broad.igv.feature.*;
import htsjdk.tribble.NamedFeature;
import org.broad.igv.feature.genome.GenomeManager;
import org.broad.igv.hic.*;
import org.broad.igv.track.*;
import org.broad.igv.ui.action.SearchCommand;
import static org.broad.igv.ui.panel.FigureMath.*;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/** Build a self-contained drawing from the selected region, without moving live IGV frames. */
final class FigureGrid implements CircularExporter.Figure {
    private static final org.broad.igv.logging.Logger log=org.broad.igv.logging.LogManager.getLogger(FigureGrid.class);
    enum Style { LINE, AREA, BARS, STEP, HEATMAP, OVERLAY, MIRROR }
    static final Style DEFAULT_STYLE=Style.BARS;
    enum Align { REGION, TSS, TES }
    record Details(int bins,int minDistance,int maxDistance,boolean weightLoops,boolean letters,boolean axis,TrackPropertiesDialog.Colors colors) {
        Details {
            if(bins<1 || bins>20000 || minDistance<0 || maxDistance<0 || (maxDistance!=0 && maxDistance<minDistance))
                throw new IllegalArgumentException("Signal bins must be 1–20000. Check the loop distance limits.");
        }
        static Details defaults(){return new Details(800,0,0,false,false,false,TrackPropertiesDialog.Colors.SINGLE);}
        boolean accepts(double distance){return distance>=minDistance && (maxDistance==0 || distance<=maxDistance);}
    }
    record Settings(int columns, int gap, int font, int flank, Align align, boolean orient, boolean shared,
                    Transform transform, Operation op, Style style, int smooth, double scale,
                    Contact contact, int resolution, Normalization normalization, double pseudo, double contactPseudo,
                    double loopThreshold, boolean longest, String title, String fontFamily, int rowHeight, double clipPercent, HiCColorScale.Palette palette,
                    String focus, String highlight, int exonHeight, int arrowSpacing, Details details) {
        int header(){return 3*font+12+(details.axis ? font+12 : 0);}
        Settings {
            if (columns<1 || columns>20 || gap<0 || gap>300 || font<1 || font>144 || rowHeight<1 || rowHeight>1200 || flank<0 || smooth<0 || smooth>1000
                    || !Double.isFinite(scale) || !Double.isFinite(pseudo) || !Double.isFinite(contactPseudo)
                    || pseudo<0 || contactPseudo<0 || !(clipPercent>0 && clipPercent<=100)
                    || resolution<0 || !Double.isFinite(loopThreshold) || exonHeight<1 || exonHeight>80 || arrowSpacing<1 || arrowSpacing>300)
                throw new IllegalArgumentException("Invalid figure settings.");
        }
    }
    record Region(String label, String chr, int start, int end, boolean reverse) {
        double pos(double bp) {
            double fraction = (bp-start)/(end-start);
            return reverse ? 1-fraction : fraction;
        }
        String locus() { return chr+":"+(start+1)+"-"+end; }
    }
    record Arc(double left,double right,double score) {}
    record Model(double begin,double end,String name,Boolean reverse,List<double[]> exons) {}
    static final class Row {
        String name;
        Color color;
        List<Series> signals = new ArrayList<>();
        List<Color> colors = new ArrayList<>();
        List<Arc> arcs;
        List<Model> models;
        Matrix matrix;
        double lo,hi;
        boolean signed;
        Row(String name, Color color) { this.name=name; this.color=color==null?new Color(35,110,145):color; }
        void include(double x) { if (Double.isFinite(x)) { lo=Math.min(lo,x); hi=Math.max(hi,x); } }
        void series(Series v, Color paint) {
            signals.add(v); colors.add(paint == null ? color : paint);
            for (int i=0;i<v.mean().length;i++) {
                include(v.mean()[i]-v.error()[i]); include(v.mean()[i]+v.error()[i]);
            }
        }
    }
    record Facet(Region region, List<Row> rows) {}
    final Settings cfg;
    final List<Facet> facets;
    FigureGrid(Settings cfg,List<Facet> facets) { this.cfg=cfg; this.facets=facets; }

    static List<Region> regions(String text,Settings cfg,List<String> misses) {
        var genome = GenomeManager.getInstance().getCurrentGenome();
        if (genome==null) throw new IllegalArgumentException("Load a genome first.");
        List<Region> result=new ArrayList<>();
        for (String line:text.lines().toList()) {
            line=line.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("track ")) continue;
            String[] fields=line.split("\\t");
            if (fields.length>=3 && fields[1].matches("\\d+") && fields[2].matches("\\d+")) {
                int a=Integer.parseInt(fields[1]), b=Integer.parseInt(fields[2]);
                addRegion(result, fields.length>3?fields[3]:fields[0]+":"+a, fields[0],a,b,
                        fields.length>=6 && fields[5].equals("-"),cfg,misses);
                continue;
            }
            for (String token:SearchCommand.separateQueries(line).split("\\s+")) {
                if(token.isBlank()) continue;
                int before=result.size(), failures=misses.size();
                List<SearchCommand.SearchResult> hits;
                try {
                    hits=new SearchCommand(FrameManager.getDefaultFrame(), token,false).runSearch(token);
                } catch(Exception e) {
                    // One bad gene name or coordinate must not abort the rest of the batch.
                    log.warn("Region token '"+token+"' could not be resolved: "+e.getMessage());
                    misses.add(token);
                    continue;
                }
                for(var hit:hits) if(hit.getChr()!=null && hit.getEnd()>hit.getStart()) {
                    boolean neg=hit.getFeature() instanceof IGVFeature f && f.getStrand()==Strand.NEGATIVE;
                    addRegion(result,hit.getFeature()==null?token:hit.getFeature().getName(),hit.getChr(),
                            hit.getStart(),hit.getEnd(),neg,cfg,misses);
                }
                if (before==result.size() && failures==misses.size()) misses.add(token);
            }
        }
        return result;
    }

    private static void addRegion(List<Region> out,String label,String chr,int start,int end,boolean neg,
                                  Settings cfg,List<String> misses) {
        var c=GenomeManager.getInstance().getCurrentGenome().getChromosome(chr);
        if(c==null || end<=start || start<0 || end>c.getLength()) { misses.add(label); return; }
        if(cfg.align!=Align.REGION) {
            if(cfg.flank<1) throw new IllegalArgumentException("Set flank > 0 for TSS/TES.");
            start=end=(cfg.align==Align.TSS) != neg ? start : end;
        }
        start=Math.max(0,start-cfg.flank);
        end=(int)Math.min(c.getLength(),(long)end+cfg.flank);
        out.add(new Region(label,c.getName(),start,end,neg&&cfg.orient));
    }

    static int gridSpan(List<Region> regions,Settings cfg) {
        if(!cfg.shared || regions.size()<2)return 0;
        return regions.stream().mapToInt(r->r.end-r.start).max().orElse(0);
    }

    static Facet load(Region r,List<Track> tracks,Settings cfg,int gridSpan) {
        List<Row> rows=new ArrayList<>();
        List<float[]> signals=new ArrayList<>();
        List<Matrix> maps=new ArrayList<>();
        List<HiCSource> sources=tracks.stream().filter(HiCTrack.class::isInstance)
                .map(t->((HiCTrack)t).getData()).toList();
        int resolution=cfg.resolution;
        if(cfg.contact!=Contact.INDIVIDUAL) {
            if(cfg.contact==Contact.MEAN ? sources.size()<2 : sources.size()!=2)
                throw new IllegalArgumentException(cfg.contact==Contact.MEAN ? "Select at least two Hi-C tracks." : "Choose two Hi-C tracks in A, B order.");
        }
        if(!sources.isEmpty() && (cfg.contact!=Contact.INDIVIDUAL || gridSpan>0 || cfg.shared && sources.size()>1)) {
            resolution=commonResolution(sources,Math.max(gridSpan,r.end-r.start),resolution);
        }
        int replicates=0, signalIndex=0;
        Row signalGroup=null, contactGroup=null;
        for (Track t:tracks) {
            if(Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            Row row=new Row(t.getName(), t.getColor());
            if (t instanceof DataTrack dt) {
                row.color=cfg.details.colors.at(signalIndex++,row.color);
                int span=r.end-r.start, count=Math.min(cfg.details.bins,span);
                int length=GenomeManager.getInstance().getCurrentGenome().getChromosome(r.chr).getLength();
                int zoom=Math.max(0,(int)Math.ceil(Math.log((double)length/span)/Math.log(2)));
                float[] values=SignalBins.read(dt,r.chr,r.start,r.end,zoom,count);
                if(r.reverse) for(int i=0;i<count/2;i++) {float a=values[i];values[i]=values[count-1-i];values[count-1-i]=a;}
                if(cfg.op!=Operation.INDIVIDUAL) {
                    if(signalGroup==null) { signalGroup=new Row(cfg.op.toString(),row.color); rows.add(signalGroup); }
                    signalGroup.name+="  "+row.name;
                    signals.add(values);
                } else {
                    values=transform(values,cfg.transform,cfg.smooth,cfg.scale);
                    boolean overlay=cfg.style==Style.OVERLAY || cfg.style==Style.MIRROR;
                    if (!overlay || signalGroup==null) { signalGroup=row; rows.add(row); }
                    if(overlay && signalGroup!=row) signalGroup.name+=" + "+row.name;
                    if(cfg.style==Style.MIRROR && signalGroup.signals.size()%2==1)
                        for(int i=0;i<count;i++) values[i]=-values[i];
                    signalGroup.series(new Series(values,new float[count]),row.color);
                }
            } else if(t instanceof HiCTrack hic) {
                if (hic.getData() instanceof HicFileSource source) {
                    String assembly=source.assembly();
                    String current=GenomeManager.getInstance().getCurrentGenome().getId();
                    if (assembly.matches("(?i)(hg|mm|rn)[0-9]+") && current.matches("(?i)(hg|mm|rn)[0-9]+")
                            && !assembly.equalsIgnoreCase(current))
                        throw new IllegalArgumentException("Genome mismatch: "+assembly+" and "+current);
                }
                Matrix matrix=FigureMath.read(hic.getData(),r.chr,r.start,r.end,resolution,cfg.normalization);
                if (cfg.contact==Contact.INDIVIDUAL) { row.matrix=matrix; rows.add(row); }
                else if(cfg.contact==Contact.MEAN) {
                    if(++replicates==1) {
                        contactGroup=new Row("MEAN  n="+sources.size(),row.color);
                        contactGroup.matrix=matrix;
                        rows.add(contactGroup);
                    } else updateMean(contactGroup.matrix,matrix,replicates);
                }
                else {
                    if(contactGroup==null) {
                        contactGroup=new Row(cfg.contact + "  A: " + row.name, row.color); rows.add(contactGroup);
                    } else contactGroup.name+="   B: "+row.name;
                    maps.add(matrix);
                }
            } else if(t instanceof InteractionTrack loops) {
                row.arcs=new ArrayList<>();
                for (var f:loops.getAllFeatures()) {
                    if(!r.chr.equals(f.getChr()) || !cfg.details.accepts(f.getMidEnd()-f.getMidStart()) || f.getScore()<cfg.loopThreshold || f.getStart()<r.start || f.getEnd()>r.end) continue;
                    row.arcs.add(new Arc(r.pos(f.getMidStart()),r.pos(f.getMidEnd()),f.getScore()));
                }
                rows.add(row);
            } else if(t instanceof FeatureTrack ft) {
                row.models=new ArrayList<>();
                var features=ft.getFeatures(r.chr,r.start,r.end);
                if(features!=null) for(var feature:features) {
                    if(feature.getEnd()<=r.start || feature.getStart()>=r.end) continue;
                    String name=feature instanceof NamedFeature named ? named.getName() : "";
                    if(!cfg.focus.isBlank() && !cfg.focus.equalsIgnoreCase(name)) continue;
                    List<double[]> exons=new ArrayList<>();
                    Boolean direction=null;
                    if(feature instanceof IGVFeature ig) {
                        if(ig.getStrand()==Strand.NEGATIVE || ig.getStrand()==Strand.POSITIVE)
                            direction=(ig.getStrand()==Strand.NEGATIVE)!=r.reverse;
                        if(ig.getExons()!=null) for(var e:ig.getExons()) exons.add(new double[]{r.pos(e.getStart()),r.pos(e.getEnd())});
                    }
                    row.models.add(new Model(r.pos(feature.getStart()),r.pos(feature.getEnd()),Objects.toString(name,""),direction,exons));
                }
                if(cfg.longest) {
                    Map<String,Model> unique=new LinkedHashMap<>();
                    for(var model:row.models) unique.merge(model.name.isBlank()?UUID.randomUUID().toString():model.name,model,
                            (a,b)->Math.abs(a.end-a.begin)>=Math.abs(b.end-b.begin)?a:b);
                    row.models=new ArrayList<>(unique.values());
                }
                row.models.sort(Comparator.comparingDouble(m->Math.min(m.begin,m.end)));
                rows.add(row);
            }
        }
        if (!signals.isEmpty()) {
            if(cfg.transform!=Transform.RAW || cfg.smooth>0 || cfg.scale!=1)
                throw new IllegalArgumentException("For signal operations select RAW, smoothing 0 and scale 1.");
            signalGroup.series(combine(signals,cfg.op,cfg.pseudo),signalGroup.color);
        }
        if(!maps.isEmpty()) {
            contactGroup.matrix=compare(maps.get(0),maps.get(1),cfg.contact,cfg.contactPseudo);
        }
        for(Row row:rows) if(row.matrix!=null) {
            row.signed=cfg.contact==Contact.LOG2_RATIO||cfg.contact==Contact.A_MINUS_B;
            for(double[] a:row.matrix.values()) for(double v:a) row.include(v);
            if(row.signed) { row.hi=Math.max(row.hi,-row.lo); row.lo=-row.hi; }
            if(cfg.clipPercent<100) {
                double[] sorted=Arrays.stream(row.matrix.values()).flatMapToDouble(Arrays::stream)
                        .filter(v->Double.isFinite(v)&&v!=0).map(Math::abs).sorted().toArray();
                if(sorted.length>0) {
                    row.hi=sorted[(int)Math.ceil(sorted.length*cfg.clipPercent/100.0)-1];
                    if(row.signed) row.lo=-row.hi;
                }
            }
        }
        return new Facet(r,rows);
    }

    void shareRanges() {
        if(!cfg.shared) return;
        Map<String,double[]> ranges=new HashMap<>();
        for(Facet f:facets) for(Row row:f.rows) {
            double[] range=ranges.computeIfAbsent(row.matrix==null?"signal":"matrix",k->new double[2]);
            range[0]=Math.min(row.lo,range[0]); range[1]=Math.max(row.hi,range[1]);
        }
        for(Facet f:facets) for(Row row:f.rows) {
            double[] range=ranges.get(row.matrix==null?"signal":"matrix"); row.lo=range[0]; row.hi=range[1];
        }
    }

    static String letter(int index) {
        StringBuilder s=new StringBuilder();
        for(int n=index+1;n>0;n=(n-1)/26) s.append((char)('A'+(n-1)%26));
        return s.reverse().toString();
    }

    int autoHeight() {
        int rows=(facets.size()+cfg.columns-1)/cfg.columns;
        int units=facets.stream().mapToInt(f->f.rows.stream().mapToInt(this::units).sum()).max().orElse(0);
        return Math.toIntExact(rows*(cfg.header()+(long)units*cfg.rowHeight+cfg.gap)+cfg.gap+(cfg.title.isBlank()?0:cfg.font*3));
    }

    public Color getBackground(){return Color.WHITE;}
    private static final Color INK=new Color(29,46,66), MUTED=new Color(78,99,117);
    private static String number(double x){return String.format(Locale.ROOT,"%.3g",x);}
    private int units(Row row){return row.matrix==null?1:3;}

    public void renderTo(Graphics2D g,int w,int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        int cols=Math.min(cfg.columns,facets.size()), rows=(facets.size()+cols-1)/cols;
        int gap=cfg.gap, top=cfg.title.isBlank()?gap:gap+cfg.font*3;
        int width=(w-gap*(cols+1))/cols, height=(h-top-gap*rows)/rows;
        if(width<130 || height<80) throw new IllegalArgumentException("Increase canvas dimensions or use fewer columns/regions.");
        g.setFont(new Font(cfg.fontFamily,Font.BOLD,cfg.font*2));
        g.setColor(INK); g.drawString(cfg.title,gap,gap+cfg.font*2);
        for(int i=0;i<facets.size();i++) {
            Facet f=facets.get(i);
            Graphics2D p=(Graphics2D)g.create(gap+(i%cols)*(width+gap),top+(i/cols)*(height+gap),width,height);
            try {
                p.setColor(INK); p.setFont(new Font(cfg.fontFamily,Font.BOLD,cfg.font+2));
                String heading=f.region.label.equals(f.region.locus()) ? f.region.chr : f.region.label;
                p.drawString((cfg.details.letters ? letter(i)+"   " : "")+heading,0,cfg.font+3);
                p.setColor(MUTED); p.setFont(new Font(cfg.fontFamily,Font.PLAIN,cfg.font));
                p.drawString(f.region.locus()+(f.region.reverse?"  ←":""),0,2*cfg.font+8);
                int y=cfg.header();
                if(cfg.details.axis) {
                    p.setFont(p.getFont().deriveFont(Math.max(8f,cfg.font*.82f)));
                    int steps=Math.max(1,Math.min(4,width/(p.getFontMetrics().stringWidth("2,147,483,647")+14)));
                    for(int tick=0;tick<=steps;tick++) {
                        int x=(width-1)*tick/steps;
                        long pos=f.region.start+1+Math.round((f.region.end-f.region.start-1)*
                                (f.region.reverse ? steps-tick : tick)/(double)steps);
                        String s=String.format(Locale.ROOT,"%,d",pos);
                        int len=p.getFontMetrics().stringWidth(s);
                        p.drawString(s,Math.max(0,Math.min(width-len,x-len/2)),y-9);
                        p.drawLine(x,y-6,x,y);
                    }
                    p.setFont(new Font(cfg.fontFamily,Font.PLAIN,cfg.font));
                }
                int unit=(height-y)/Math.max(1,f.rows.stream().mapToInt(this::units).sum());
                if(unit<cfg.font+10) throw new IllegalArgumentException("Increase canvas height or reduce selected tracks.");
                for(Row row:f.rows) {
                    int rh=unit*units(row);
                    p.setColor(new Color(210,221,230)); p.drawLine(0,y,width,y);
                    p.setColor(INK);
                    String label=row.name;
                    if(!row.signals.isEmpty()) label+="    "+number(row.lo)+" – "+number(row.hi);
                    if(row.matrix!=null) label+="    "+row.matrix.bp()+" bp   "+cfg.normalization;
                    int labelWidth=width-(row.matrix==null?0:146);
                    if(row.arcs!=null) label+="   n="+row.arcs.size();
                    if(p.getFontMetrics().stringWidth(label)>labelWidth && row.matrix!=null) {
                        String suffix = "   "+row.matrix.bp()+" bp   "+cfg.normalization;
                        int cut=row.name.length();
                        while(cut>0 && p.getFontMetrics().stringWidth(row.name.substring(0,cut)+"…"+suffix)>labelWidth) cut--;
                        label=row.name.substring(0,cut)+"…"+suffix;
                    }
                    if(row.matrix!=null && width>240) {
                        p.setClip(0,y,Math.max(1,labelWidth),cfg.font+5);
                        p.drawString(label,0,y+cfg.font+1);
                        p.setClip(0,0,width,height);
                        int x=width-138;
                        p.setFont(p.getFont().deriveFont(Math.max(8f,cfg.font*.73f)));
                        p.drawString(number(row.lo),x,y+cfg.font);
                        p.drawString(number(row.hi),width-p.getFontMetrics().stringWidth(number(row.hi)),y+cfg.font);
                        for (int k=0;k<56;k++) {
                            p.setColor(new Color(HiCColorScale.rgb(k,0,55,row.signed?HiCColorScale.Palette.DIVERGING:cfg.palette)));
                            p.drawLine(x+40+k,y+4,x+40+k,y+cfg.font);
                        }
                        p.setFont(new Font(cfg.fontFamily,Font.PLAIN,cfg.font));
                    } else p.drawString(label,0,y+cfg.font+1);
                    int drawH=rh-cfg.font-6;
                    Graphics2D plot=(Graphics2D)p.create(0,y+cfg.font+3,width,drawH);
                    try { draw(plot,row,f.region,width,drawH); } finally {plot.dispose();}
                    y+=rh;
                }
            } finally {p.dispose();}
        }
    }

    /** Sample partial boundary bins at pixel centres, including reversed loci. */
    static int[] pixelBins(int[] edges,int pixels,boolean reverse) {
        int[] indices=new int[pixels];
        int bin=0;
        for(int x=0;x<pixels;x++) {
            double bp=edges[0]+(edges[edges.length-1]-edges[0])*(x+.5)/pixels;
            while(bin<edges.length-2 && edges[bin+1]<=bp)bin++;
            indices[reverse?pixels-1-x:x]=bin;
        }
        return indices;
    }

    // Adjacent antialiased rectangles blend the background into each shared edge.
    // Fill the stepped outline once, with a separate subpath at each gap or sign change.
    private static void fillBars(Graphics2D g, Series series, int width, int zero, double step, boolean errors) {
        float[] values=series.mean(), spread=series.error();
        double dx=(double)width/values.length;
        Path2D.Double path=new Path2D.Double();
        int i=0;
        while(i<values.length) {
            float first=values[i];
            if(!Float.isFinite(first) || (errors ? !(spread[i]>0) : first==0)) { i++; continue; }
            int start=i;
            path.moveTo(i*dx, errors ? zero-(first+(double)spread[i])*step : zero);
            while(i<values.length && Float.isFinite(values[i]) &&
                    (errors ? spread[i]>0 : first>0 ? values[i]>0 : values[i]<0)) {
                double y=zero-(values[i]+(errors ? (double)spread[i] : 0))*step;
                path.lineTo(i*dx,y);
                path.lineTo((i+1)*dx,y);
                i++;
            }
            if(errors) {
                for(int j=i-1;j>=start;j--) {
                    double y=zero-(values[j]-(double)spread[j])*step;
                    path.lineTo((j+1)*dx,y);
                    path.lineTo(j*dx,y);
                }
            } else path.lineTo(i*dx,zero);
            path.closePath();
        }
        if(path.getCurrentPoint()!=null)g.fill(path);
    }

    private void draw(Graphics2D g,Row row,Region region,int w,int h) {
        g.setColor(row.color);
        if(row.matrix!=null) {
            double[][] data=row.matrix.values(); int n=data.length;
            var edges=row.matrix.edges();
            boolean regular=true;
            for(int i=1;i<n;i++) if(edges[i+1]-edges[i]!=edges[1]-edges[0]) {regular=false;break;}
            int nx=regular?n:Math.min(4096,w), ny=regular?n:Math.min(4096,h);
            int[] xs=pixelBins(edges,nx,region.reverse), ys=pixelBins(edges,ny,region.reverse);
            BufferedImage pixels=new BufferedImage(nx,ny,BufferedImage.TYPE_INT_RGB);
            int[][] colors=new int[n][n];
            for(int i=0;i<n;i++) for(int j=0;j<n;j++)
                colors[i][j]=Double.isFinite(data[i][j])?HiCColorScale.rgb(data[i][j],row.lo,row.hi,
                        row.signed?HiCColorScale.Palette.DIVERGING:cfg.palette):0xaaaaaa;
            // Transpose on reversal so that A stays in the upper triangle.
            for(int y=0;y<ny;y++) for(int x=0;x<nx;x++)
                pixels.setRGB(x,y,region.reverse?colors[xs[x]][ys[y]]:colors[ys[y]][xs[x]]);
            g.drawImage(pixels,0,0,w,h,null);
        } else if(row.arcs!=null) {
            double maxScore=cfg.details.weightLoops ? row.arcs.stream().mapToDouble(Arc::score)
                    .filter(Double::isFinite).max().orElse(0) : 0;
            for(Arc arc:row.arcs) {
                if(maxScore>0) g.setStroke(new BasicStroke((float)(.6+3.4*(Double.isFinite(arc.score) ?
                        Math.sqrt(Math.max(0,arc.score)/maxScore) : 0))));
                double left=Math.min(arc.left,arc.right)*w, right=Math.max(arc.left,arc.right)*w;
                g.draw(new QuadCurve2D.Double(left,h-1,(left+right)/2,h-1-2*(h-2)*Math.sqrt((right-left)/w),right,h-1));
            }
        } else if(row.models!=null) {
            int lane=Math.max(16,Math.max(cfg.font+5,cfg.exonHeight+5));
            int[] occupied=new int[Math.max(1,h/lane)];
            Arrays.fill(occupied,Integer.MIN_VALUE);
            int crowded=0;
            for(Model m:row.models) {
                g.setColor(!cfg.highlight.isBlank() && cfg.highlight.equalsIgnoreCase(m.name) ? new Color(192,52,32) : row.color);
                int x1=(int)(w*Math.max(0,Math.min(m.begin,m.end))),x2=(int)(w*Math.min(1,Math.max(m.begin,m.end)));
                int slot=0;
                while(slot<occupied.length && occupied[slot]>x1) slot++;
                boolean label=slot<occupied.length;
                if(!label) {
                    crowded++;
                    slot=0;
                    for(int k=1;k<occupied.length;k++) if(occupied[k]<occupied[slot])slot=k;
                }
                int y=Math.min(h/2,lane/2)+slot*lane;
                int length=g.getFontMetrics().stringWidth(m.name);
                int labelX=x2+6;
                if(labelX+length>w)labelX=x1-length-6;
                label=label && labelX>=Math.max(0,occupied[slot]) && !m.name.isBlank();
                occupied[slot]=Math.max(occupied[slot],Math.max(x2,label?labelX+length:x2)+5);
                g.drawLine(x1,y,x2,y);
                if(m.exons.isEmpty()) g.fillRect(x1,y-3,Math.max(1,x2-x1),6);
                for(double[] e:m.exons) g.fillRect((int)(Math.min(e[0],e[1])*w),y-cfg.exonHeight/2,Math.max(1,(int)(w*Math.abs(e[0]-e[1]))),cfg.exonHeight);
                if(m.reverse!=null) for(int x=Math.max(5,x1+8);x<Math.min(w,x2);x+=cfg.arrowSpacing) {
                    int dx=m.reverse?4:-4;
                    g.drawLine(x,y,x+dx,y-3); g.drawLine(x,y,x+dx,y+3);
                }
                if(label)g.drawString(m.name,labelX,y+g.getFontMetrics().getAscent()/2-1);
            }
            if(crowded>0) {
                String warning="Dense region • "+crowded+" overlapping";
                int len=g.getFontMetrics().stringWidth(warning);
                g.setColor(new Color(255,255,255,225));
                g.fillRect(w-len-5,h-g.getFontMetrics().getHeight(),len+5,g.getFontMetrics().getHeight());
                g.setColor(MUTED);g.drawString(warning,w-len-2,h-4);
            }
        } else {
            double step=(h-2)/(row.hi==row.lo?1:row.hi-row.lo);
            int zero=(int)Math.round(1+row.hi*step);
            for(int k=0;k<row.signals.size();k++) {
                Series series=row.signals.get(k);
                int n=series.mean().length; Color ink=row.colors.get(k);
                if(cfg.style==Style.BARS) {
                    g.setColor(ink);
                    fillBars(g,series,w,zero,step,false);
                    if(cfg.op==Operation.MEAN_SD || cfg.op==Operation.MEAN_SEM) {
                        g.setColor(new Color(ink.getRed(),ink.getGreen(),ink.getBlue(),65));
                        fillBars(g,series,w,zero,step,true);
                    }
                    continue;
                }
                double px=0, py=Double.NaN;
                if(cfg.style==Style.AREA) {
                    Path2D.Double area=new Path2D.Double();
                    int i=0;
                    while (i<n) {
                        while(i<n && !Float.isFinite(series.mean()[i])) i++;
                        if(i==n)break;
                        area.moveTo(w*i/(double)n,zero);
                        while(i<n&&Float.isFinite(series.mean()[i])){
                            area.lineTo(w*(i+.5)/n,zero-series.mean()[i]*step);i++;
                        }
                        area.lineTo(w*i/(double)n,zero);area.closePath();
                    }
                    g.setColor(ink);g.fill(area);
                }
                for(int i=0;i<n;i++) {
                    float v=series.mean()[i];
                    if(!Float.isFinite(v)){py=Double.NaN;continue;}
                    double x=w*(i+.5)/n,y=zero-v*step;
                    double bar=(double)w/n;
                    g.setColor(ink);
                    if(cfg.style==Style.HEATMAP) {
                        g.setColor(new Color(HiCColorScale.rgb(v,row.lo,row.hi,HiCColorScale.Palette.VIRIDIS)));
                        g.fill(new Rectangle2D.Double(x-bar/2,0,bar+.5,h));
                    } else if(Double.isFinite(py)) {
                        if(cfg.style==Style.STEP) {
                            g.draw(new Line2D.Double(px,py,x,py));g.draw(new Line2D.Double(x,py,x,y));
                        } else g.draw(new Line2D.Double(px,py,x,y));
                    }
                    double err=series.error()[i]*step;
                    if(err>0) {
                        g.setColor(new Color(ink.getRed(),ink.getGreen(),ink.getBlue(),65));
                        g.fill(new Rectangle2D.Double(x-bar/2,y-err,bar+.3,err*2));
                    }
                    px=x;py=y;
                }
            }
        }
    }
}
