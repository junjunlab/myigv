package org.broad.igv.ui.panel;

import org.broad.igv.hic.HiCTrack;
import org.broad.igv.hic.HiCTrack.LegendPosition;
import org.broad.igv.track.Track;
import org.broad.igv.ui.panel.CircularViewPanel.CircularLayer;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.Dimension;
import java.util.List;

/** Edit a draft until OK. Row identities are independent of display names. */
public final class RingLayerEditor {
    private static final String DEFAULT = "Inherit";
    private RingLayerEditor() {}

    static DefaultTableModel draft(CircularViewPanel panel, List<Object> rows) {
        var model = new DefaultTableModel(new String[]{"Show","Lock","Type","Name","Legend"},0) {
            public Class<?> getColumnClass(int c) {return c<2 ? Boolean.class : Object.class;}
            public boolean isCellEditable(int r,int c) {
                Object item=rows.get(r);
                if (item instanceof CircularLayer l) {
                    if (c==1) return true;
                    if (Boolean.TRUE.equals(getValueAt(r,1))) return false;
                    return c==0 || c==3 || c==4 && l.kind==CircularLayer.Kind.HEATMAP;
                }
                return c==0 || c==4 && item instanceof HiCTrack;
            }
        };
        for (Object item:rows) {
            if (item instanceof CircularLayer l) {
                model.addRow(new Object[]{l.visible,l.locked,l.kind,l.name,
                        l.kind==CircularLayer.Kind.HEATMAP ? choice(l.legend) : "—"});
            } else if (item instanceof Track t) {
                model.addRow(new Object[]{!panel.isRingTrackHidden(t),null,t instanceof HiCTrack ? "Hi-C":"Track",
                        t.getName(),t instanceof HiCTrack ? choice(panel.getRingConfig(t).legend) : "—"});
            }
        }
        return model;
    }

    private static Object choice(LegendPosition position) {return position==null ? DEFAULT : position;}

    static void apply(CircularViewPanel panel,List<Object> rows,DefaultTableModel model) {
        for(int i=0;i<rows.size();i++) {
            boolean show=Boolean.TRUE.equals(model.getValueAt(i,0));
            LegendPosition position=model.getValueAt(i,4) instanceof LegendPosition pos ? pos : null;
            if(rows.get(i) instanceof CircularLayer l) {
                l.visible=show;
                l.locked=Boolean.TRUE.equals(model.getValueAt(i,1));
                String name=String.valueOf(model.getValueAt(i,3)).trim();
                if(!name.isBlank()) l.name=name;
                l.legend=position;
            } else if(rows.get(i) instanceof Track t) {
                if(show) panel.showRingTrack(t); else panel.hideRingTrack(t);
                if(t instanceof HiCTrack) panel.getRingConfig(t).legend=position;
            }
        }
    }

    public static boolean edit(CircularViewPanel panel,List<Object> rows) {
        var model=draft(panel,rows);
        var table=new JTable(model);
        table.setRowHeight(26);
        table.putClientProperty("terminateEditOnFocusLost",true);
        table.setPreferredScrollableViewportSize(new Dimension(680,300));
        var choices=new JComboBox<Object>();
        choices.addItem(DEFAULT);
        for(var pos:LegendPosition.values()) choices.addItem(pos);
        table.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(choices));
        table.getColumnModel().getColumn(3).setPreferredWidth(270);
        JPanel actions=new JPanel();
        for(boolean show:new boolean[]{true,false}) {
            var button=new JButton(show?"Show selected":"Hide selected");
            button.addActionListener(e->{
                for(int r:table.getSelectedRows()) if(model.isCellEditable(r,0)) model.setValueAt(show,r,0);
            });
            actions.add(button);
        }
        Object[] controls={"Ring only • unlock imported layers to rename them or change visibility.",
                new JScrollPane(table), actions,
                "Inherit uses the track or heatmap default. The heatmap legend switch applies to all heatmaps."};
        if(JOptionPane.showConfirmDialog(panel,controls,"Layers and legends",JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return false;
        if(table.isEditing()) table.getCellEditor().stopCellEditing();
        apply(panel,rows,model);
        return true;
    }
}
