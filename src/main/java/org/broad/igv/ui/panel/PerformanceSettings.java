package org.broad.igv.ui.panel;

import org.broad.igv.DirectoryManager;
import org.broad.igv.util.DerivedFiles;
import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.util.Properties;

/** Per-installation performance defaults. Apply at startup so active readers never change policy mid-read. */
public final class PerformanceSettings {
    private static final Properties saved=new Properties();
    private static Path path(){return DirectoryManager.getIgvDirectory().toPath().resolve("performance.properties");}
    static {
        if(Files.isRegularFile(path()))try(var in=Files.newBufferedReader(path())){saved.load(in);}
        catch(IOException|IllegalArgumentException e){System.err.println("Cannot read performance settings: "+e.getMessage());}
    }
    private static int bounded(String key,int min,int max,int fallback) {
        try{return Math.max(min,Math.min(max,Integer.parseInt(saved.getProperty(key,""+fallback))));}
        catch(NumberFormatException e){return fallback;}
    }
    public static final int CONTACT_MB=bounded("hic",32,2048,256);
    public static final int SFTP_MB=bounded("sftp",2,256,32);
    public static final int PREFETCH=bounded("ahead",0,8,2);
    public static final int WINDOWS=bounded("windows",64,8192,2048);
    public static final int QUALITY=bounded("quality",0,2,1);
    public static final int WORKERS=bounded("workers",1,8,2);

    public static void show(Component parent) {
        JPanel fields=new JPanel(new GridLayout(0,2,8,7));
        var runtime=Runtime.getRuntime();
        fields.add(new JLabel("Java memory used / limit"));
        fields.add(new JLabel((runtime.totalMemory()-runtime.freeMemory())/1048576+" / "+runtime.maxMemory()/1048576+" MB"));
        String[] labels={"Hi-C cache per file (MB)","SFTP cache per stream (MB)","SFTP blocks ahead","Signal windows","Read workers"};
        String[] keys={"hic","sftp","ahead","windows","workers"};
        int[] values={CONTACT_MB,SFTP_MB,PREFETCH,WINDOWS,WORKERS};
        int[] lo={32,2,0,64,1},hi={2048,256,8,8192,8};
        JSpinner[] editors=new JSpinner[labels.length];
        for(int i=0;i<labels.length;i++){
            fields.add(new JLabel(labels[i]));
            fields.add(editors[i]=new JSpinner(new SpinnerNumberModel(values[i],lo[i],hi[i],1)));
        }
        JComboBox<String> quality=new JComboBox<>(new String[]{"Fast","Balanced","Publication"});
        quality.setSelectedIndex(QUALITY);
        fields.add(new JLabel("Circular signal quality")); fields.add(quality);
        int action=JOptionPane.showOptionDialog(parent,fields,"Performance • restart to apply",
                JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,new Object[]{"Save","Reset to defaults","Cancel"},"Save");
        if(action!=0 && action!=1)return;
        Properties p=new Properties();
        if(action==0){
            for(int i=0;i<keys.length;i++)p.setProperty(keys[i],editors[i].getValue().toString());
            p.setProperty("quality",""+quality.getSelectedIndex());
        }
        try {
            Path tmp=Files.createTempFile(path().getParent(),"performance-",".tmp");
            try {
                try(var out=Files.newBufferedWriter(tmp)){p.store(out,"myIGV rendering settings");}
                DerivedFiles.publish(tmp,path());
            } finally {Files.deleteIfExists(tmp);}
        }catch(IOException e){JOptionPane.showMessageDialog(parent,e.getMessage(),"Performance",JOptionPane.ERROR_MESSAGE);}
    }
}
