package org.broad.igv.ui.panel;

import org.junit.Test;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import static org.broad.igv.ui.panel.FigureGrid.*;
import static org.junit.Assert.*;

public class BarsMyIgvRegressionTest {
    private BufferedImage plot(float[] values, float[] errors, int width, double scale) {
        Properties props=new Properties();
        props.setProperty("Spacing (px)","0");
        if(errors!=null)props.setProperty("Operation","MEAN_SEM");
        Settings cfg=FigureBatch.settings(props,true);
        Row row=new Row("constant",Color.BLUE);
        row.series(new FigureMath.Series(values,errors==null?new float[values.length]:errors),Color.BLUE);
        var grid=new FigureGrid(cfg,List.of(new Facet(new Region("one","chr1",0,8000,false),List.of(row))));
        var image=new BufferedImage((int)(width*scale),(int)(220*scale),BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0,0,image.getWidth(),image.getHeight());
            g.scale(scale,scale);
            grid.renderTo(g,width,220);
        } finally {g.dispose();}
        return image;
    }

    @Test public void defaultBarsRespectExplicitStyles() {
        var props=new Properties();
        assertEquals(Style.BARS,FigureBatch.settings(props,true).style());
        assertEquals(Style.BARS,FigureBatch.settings(props,false).style());
        for(var style:Style.values()) {
            props.setProperty("Style",style.name());
            assertEquals(style,FigureBatch.settings(props,false).style());
        }
    }

    @Test public void constantSignalHasNoSeamsEvenAtFractionalPreviewScale() {
        float[] values=new float[800];
        Arrays.fill(values,1);
        for(double scale:new double[]{1,.5,1400.0/2400}) {
            var image=plot(values,null,1020,scale);
            for(int x=1;x<image.getWidth()-1;x++)
                assertEquals(Color.BLUE.getRGB(),image.getRGB(x,(int)(160*scale)));
        }
    }

    @Test public void preserveZeroMissingSignedAndSteppedBins() {
        var image=plot(new float[]{1,.25f,0,Float.NaN,-1,1},null,600,1);
        int blue=Color.BLUE.getRGB(),white=Color.WHITE.getRGB();
        assertEquals(blue,image.getRGB(50,105));
        assertEquals(white,image.getRGB(150,105));
        assertEquals(blue,image.getRGB(150,142));
        for(int x:new int[]{250,350})for(int y:new int[]{105,180})assertEquals(white,image.getRGB(x,y));
        assertEquals(blue,image.getRGB(450,180));
        assertEquals(white,image.getRGB(450,105));
        assertEquals(blue,image.getRGB(550,105));
    }

    @Test public void constantErrorBandHasNoSeams() {
        float[] values=new float[800],errors=new float[800];
        Arrays.fill(values,1); Arrays.fill(errors,.5f);
        var image=plot(values,errors,1020,1);
        int band=image.getRGB(1,105);
        assertNotEquals(Color.WHITE.getRGB(),band);
        assertNotEquals(Color.BLUE.getRGB(),band);
        for(int x=2;x<1019;x++)assertEquals(band,image.getRGB(x,105));
    }
}
