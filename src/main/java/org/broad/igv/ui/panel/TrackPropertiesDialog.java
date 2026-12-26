package org.broad.igv.ui.panel;

import org.broad.igv.hic.*;
import org.broad.igv.renderer.DataRange;
import org.broad.igv.track.*;
import org.broad.igv.ui.IGV;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.*;

public final class TrackPropertiesDialog extends JDialog {
    private record State(Track track,String name,Color color,int height,boolean auto,DataRange range,
                         double min,double max,HiCColorScale.Palette palette) {
        static State read(Track t) {
            HiCTrack h=t instanceof HiCTrack hic?hic:null;
            return new State(t,t.getName(),t.getColor(),t.getHeight(),t.getAutoScale(),t.getDataRange(),
                    h==null?0:h.getMinValue(),h==null?1:h.getMaxValue(),h==null?null:h.getPalette());
        }
        void restore() {
            track.setName(name);track.setColor(color);track.setHeight(height,true);
            if(track instanceof HiCTrack hic){hic.setColorLimits(min,max);hic.setPalette(palette);}
            if(track instanceof DataTrack){if(range!=null)track.setDataRange(range);track.setAutoScale(auto);}
        }
    }
    enum Colors {
        SINGLE(), OKABE_ITO(0x0072B2,0xD55E00,0x009E73,0xCC79A7,0xE69F00,0x56B4E9,0xF0E442,0x000000),
        PAIRED(0x1F78B4,0xA6CEE3,0x33A02C,0xB2DF8A,0xE31A1C,0xFB9A99,0x6A3D9A,0xCAB2D6),
        GRAYS(0x262626,0x595959,0x808080,0xA6A6A6,0xCCCCCC);
        final int[] rgb;
        Colors(int... rgb){this.rgb=rgb;}
        Color at(int i,Color single){return rgb.length==0?single:new Color(rgb[i%rgb.length]);}
    }
    static String expand(String pattern,int index,String old) {
        return pattern.replace("{n}",Integer.toString(index+1)).replace("{name}",Objects.toString(old,""));
    }
    private final JComboBox<Colors> scheme=new JComboBox<>(Colors.values());
    private final JCheckBox rename=new JCheckBox("Rename");
    private final IGV app;
    private final JList<Track> tracks;
    private final Deque<List<State>> history=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final JTextField name=new JTextField(),hex=new JTextField(),lo=new JTextField(),hi=new JTextField();
    private final JSpinner height=new JSpinner(new SpinnerNumberModel(80,1,5000,1));
    private final JCheckBox size=new JCheckBox("Height"),color=new JCheckBox("Color"),range=new JCheckBox("Range"),
            auto=new JCheckBox("Automatic"),palette=new JCheckBox("Hi-C palette");
    private final JComboBox<HiCColorScale.Palette> ramp=new JComboBox<>(HiCColorScale.Palette.values());
    public static void open(IGV igv){new TrackPropertiesDialog(igv).setVisible(true);}
    private TrackPropertiesDialog(IGV igv) {
        super(igv.getMainFrame(),"Track properties",false); app=igv;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        tracks=new JList<>(igv.getAllTracks().toArray(Track[]::new));
        tracks.setCellRenderer(new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> list,Object obj,int i,boolean selected,boolean focus){
                Track t=(Track)obj;
                JLabel label=(JLabel)super.getListCellRendererComponent(list,(i+1)+"   "+t.getName(),i,selected,focus);
                label.setToolTipText(t.getId());return label;
            }
        });
        JPanel form=new JPanel(new GridLayout(0,2,6,8));
        form.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        form.add(rename);form.add(name);
        form.add(new JLabel("Use {n} and {name}"));form.add(new JLabel("e.g. Sample {n} • {name}"));
        form.add(new JLabel("Color sequence"));form.add(scheme);
        scheme.addActionListener(e->{color.setSelected(true);hex.setEnabled(scheme.getSelectedItem()==Colors.SINGLE);});
        form.add(size);form.add(height);form.add(color);form.add(hex);
        JButton choose=new JButton("Pick color…");form.add(choose);
        choose.addActionListener(e->{
            Color c=JColorChooser.showDialog(this,"Track color",Color.BLUE);
            if(c!=null){scheme.setSelectedItem(Colors.SINGLE);hex.setText(rgb(c));color.setSelected(true);}
        });
        JButton copy=new JButton("Copy style");form.add(copy);
        copy.addActionListener(e->{if(tracks.getSelectedValue()!=null){size.setSelected(false);color.setSelected(false);range.setSelected(false);palette.setSelected(false);
            refresh();scheme.setSelectedItem(Colors.SINGLE);size.setSelected(true);color.setSelected(true);
            Track source=tracks.getSelectedValue();
            range.setSelected(source instanceof DataTrack || source instanceof HiCTrack);
            palette.setSelected(source instanceof HiCTrack h && h.getPalette()!=HiCColorScale.Palette.CUSTOM);}});
        form.add(range);form.add(auto);
        form.add(new JLabel("Minimum"));form.add(lo);form.add(new JLabel("Maximum"));form.add(hi);
        form.add(palette);form.add(ramp);
        ramp.removeItem(HiCColorScale.Palette.CUSTOM);
        JButton apply=new JButton("Apply selected fields"),undo=new JButton("Undo"),again=new JButton("Redo");
        apply.addActionListener(e->{try{apply();}catch(RuntimeException ex){JOptionPane.showMessageDialog(this,ex.getMessage());}});
        undo.addActionListener(e->revert(history,redo));again.addActionListener(e->revert(redo,history));
        JPanel buttons=new JPanel();buttons.add(undo);buttons.add(again);buttons.add(apply);
        JPanel controls=new JPanel(new BorderLayout());controls.add(form,BorderLayout.NORTH);controls.add(buttons,BorderLayout.SOUTH);
        add(new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(tracks),controls));
        tracks.addListSelectionListener(e->{if(!e.getValueIsAdjusting())refresh();});
        if(tracks.getModel().getSize()>0)tracks.setSelectedIndex(0);
        setSize(780,540);setLocationRelativeTo(igv.getMainFrame());
    }
    private static String rgb(Color c){return String.format("#%06X",c==null?0:c.getRGB()&0xffffff);}
    private void refresh(){
        Track t=tracks.getSelectedValue();if(t==null)return;
        if(!rename.isSelected())name.setText(tracks.getSelectedIndices().length==1?t.getName():"{name}");
        if(!size.isSelected())height.setValue(Math.max(1,t.getHeight()));
        if(!color.isSelected())hex.setText(rgb(t.getColor()));
        if(!range.isSelected()){
            DataRange r=t.getDataRange();
            double a=r==null?0:r.getMinimum(),b=r==null?1:r.getMaximum();
            auto.setSelected(t.getAutoScale());
            if(t instanceof HiCTrack h){a=h.getMinValue();b=h.getMaxValue();auto.setSelected(!Double.isFinite(a)&&!Double.isFinite(b));}
            lo.setText(Double.isFinite(a)?Double.toString(a):"0");hi.setText(Double.isFinite(b)?Double.toString(b):"1");
        }
        if(!palette.isSelected() && t instanceof HiCTrack h)ramp.setSelectedItem(h.getPalette());
    }
    private void updateView(){
        app.getContentPane().refreshDataColumn();app.getContentPane().revalidate();app.repaint();tracks.repaint();refresh();
    }
    private void revert(Deque<List<State>> from,Deque<List<State>> to){
        if(from.isEmpty())return;
        if(from.peek().stream().anyMatch(s->!app.getAllTracks().contains(s.track))){
            JOptionPane.showMessageDialog(this,"Tracks changed. Reopen Track properties.");return;
        }
        List<State> prior=from.pop();to.push(prior.stream().map(s->State.read(s.track)).toList());
        prior.forEach(State::restore);updateView();
    }
    private void apply(){
        var selection=tracks.getSelectedValuesList();if(selection.isEmpty())return;
        Colors sequence=(Colors)scheme.getSelectedItem();
        Color c=color.isSelected() && sequence==Colors.SINGLE?Color.decode(hex.getText().trim()):null;
        String pattern=name.getText().trim();
        if(rename.isSelected() && (pattern.isBlank() || (selection.size()>1 && !pattern.contains("{n}") && !pattern.contains("{name}"))))
            throw new IllegalArgumentException("For multiple tracks include {n} or {name} in the name pattern.");
        if(size.isSelected())try{height.commitEdit();}catch(java.text.ParseException bad){throw new IllegalArgumentException("Invalid height.");}
        float a=0,b=1;
        if(range.isSelected()&&!auto.isSelected()){
            a=Float.parseFloat(lo.getText());b=Float.parseFloat(hi.getText());
            if(!(a<b)||!Float.isFinite(a)||!Float.isFinite(b))throw new IllegalArgumentException("Use finite limits with minimum < maximum.");
        }
        if(!app.getAllTracks().containsAll(selection))throw new IllegalArgumentException("Tracks changed. Reopen Track properties.");
        history.push(selection.stream().map(State::read).toList());redo.clear();
        if(history.size()>50)history.removeLast();
        int index=0;
        for(Track t:selection){
            if(rename.isSelected())t.setName(expand(pattern,index,t.getName()));
            if(color.isSelected())t.setColor(sequence.at(index,c));
            index++;
            if(size.isSelected())t.setHeight((Integer)height.getValue(),true);
            if(t instanceof HiCTrack h){
                if(palette.isSelected())h.setPalette((HiCColorScale.Palette)ramp.getSelectedItem());
                if(range.isSelected())h.setColorLimits(auto.isSelected()?Double.NaN:a,auto.isSelected()?Double.NaN:b);
            } else if(range.isSelected()&&t instanceof DataTrack) {
                t.setAutoScale(auto.isSelected());
                if(!auto.isSelected())t.setDataRange(new DataRange(a,b));
            }
        }
        updateView();
    }
}
