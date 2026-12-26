package org.broad.igv.session;

import org.broad.igv.Globals;
import org.broad.igv.util.FileUtils;
import org.w3c.dom.Element;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.concurrent.FutureTask;

/** Explicit, per-file replacements for moved local resources. Never edit the source XML. */
final class SessionRelocation {
    private static final List<String> PATHS = List.of(SessionAttribute.PATH,SessionAttribute.INDEX,
            SessionAttribute.COVERAGE, SessionAttribute.MAPPING);

    static Set<String> missing(Element root, String sessionPath) {
        Set<String> result = new LinkedHashSet<>();
        var resources = root.getElementsByTagName(SessionElement.RESOURCE);
        for (int i=0; i<resources.getLength(); i++) {
            Element resource = (Element) resources.item(i);
            if (resource.hasAttribute(SessionAttribute.SERVER_URL)) continue;
            for (String key : PATHS) {
                String value = resource.getAttribute(key);
                if (value.isBlank() || value.equals(".") || value.startsWith("~") || value.startsWith("data:")
                        || value.contains("://") || FileUtils.isRemote(value)) continue;
                File file = new File(FileUtils.getAbsolutePath(value,sessionPath));
                if (!file.exists()) result.add(value);
            }
        }
        return result;
    }

    static void apply(Element root, Map<String,String> changes, String sessionPath) {
        Map<String,String> paths = new HashMap<>(changes);
        changes.forEach((from,to) -> paths.put(FileUtils.getAbsolutePath(from,sessionPath),to));
        var elements = root.getElementsByTagName("*");
        for (int i=0; i<elements.getLength(); i++) {
            Element el = (Element)elements.item(i);
            if (el.getTagName().equals(SessionElement.RESOURCE)) {
                for (String key : PATHS) replace(el,key,paths);
            } else if (el.getTagName().equals("Track")) {
                replace(el,SessionAttribute.ID,paths);
            }
        }
    }

    private static void replace(Element element,String key,Map<String,String> paths) {
        String replacement = paths.get(element.getAttribute(key));
        if (replacement != null) element.setAttribute(key,replacement);
    }

    static void prompt(Element root, String sessionPath, Component parent) {
        if (sessionPath == null || Globals.isBatch() || Globals.isHeadless() || GraphicsEnvironment.isHeadless()
                || FileUtils.isRemote(sessionPath) || !new File(sessionPath).isFile()) return;
        Set<String> absent = missing(root,sessionPath);
        if (absent.isEmpty()) return;
        FutureTask<Map<String,String>> choose = new FutureTask<>(() -> chooseFiles(parent,absent));
        if (SwingUtilities.isEventDispatchThread()) choose.run();
        else SwingUtilities.invokeLater(choose);
        try {
            apply(root,choose.get(),sessionPath);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Session opening interrupted",ex);
        } catch (java.util.concurrent.ExecutionException ex) {
            throw new IllegalStateException("Cannot select replacement files",ex.getCause());
        }
    }

    private static Map<String,String> chooseFiles(Component parent,Set<String> absent) {
        Map<String,String> selected = new LinkedHashMap<>();
        var list = new JList<>(absent.toArray(String[]::new));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setSelectedIndex(0);
        list.setCellRenderer(new DefaultListCellRenderer() {
            public Component getListCellRendererComponent(JList<?> l,Object value,int i,boolean on,boolean focus) {
                String from = value.toString();
                return super.getListCellRendererComponent(l,selected.containsKey(from)
                        ? from+"  →  "+selected.get(from) : from,i,on,focus);
            }
        });
        var scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(680,200));
        JButton locate = new JButton("Locate selected file…");
        JFileChooser chooser = new JFileChooser();
        locate.addActionListener(event -> {
            String from = list.getSelectedValue();
            if (from == null) return;
            chooser.setDialogTitle("Locate "+new File(from).getName());
            if (chooser.showOpenDialog(list) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile().isFile()) {
                selected.put(from,chooser.getSelectedFile().getAbsolutePath());
                list.repaint();
            }
        });
        Object[] form = {"Some local files have moved. Select a row to locate its replacement.",scroll,locate,
                "Unresolved tracks may be unavailable. Save a new session to keep replacements."};
        int action = JOptionPane.showOptionDialog(parent,form,"Missing session files",JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE,null,new String[]{"Use replacements","Keep original paths"},"Use replacements");
        return action == 0 ? selected : Map.of();
    }
}
