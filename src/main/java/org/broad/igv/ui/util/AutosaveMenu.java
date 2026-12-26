package org.broad.igv.ui.util;

import org.broad.igv.session.autosave.SessionAutosaveManager;
import org.broad.igv.ui.IGV;
import org.broad.igv.ui.MenuSelectedListener;
import org.broad.igv.ui.action.OpenSessionMenuAction;

import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.io.File;
import org.broad.igv.prefs.Constants;
import org.broad.igv.prefs.PreferencesManager;
import java.util.Optional;

/**
 * A menu for listing currently available autosaved sessions that can be opened
 */
public class AutosaveMenu extends JMenu {

    public AutosaveMenu() {
        this("Autosaved Sessions");
    }

    private AutosaveMenu(String name) {
        super(name);

        this.addMenuListener((MenuSelectedListener) e -> fillAutosaveList());
    }

    /**
     * Fills this menu with options for opening each of the files in the autosave directory
     */
    private void fillAutosaveList() {
        // Get the exit session autosave file
        Optional<File> exitAutosave = SessionAutosaveManager.getExitSessionAutosaveFile();
        // Get a current list of timed autosaves
        File[] timedAutosaves = SessionAutosaveManager.getTimedSessionAutosaveFiles();
        // Remove what's in the menu right now
        this.removeAll();
        add("Autosave settings…").addActionListener(e -> settings());
        if (exitAutosave.isEmpty() && timedAutosaves.length == 0) {
            add("No recovery files yet").setEnabled(false);
            return;
        }
        addSeparator();
        // Add the exit session autosave file if it exists
        if(exitAutosave.isPresent()) {
            add(MenuAndToolbarUtils.createMenuItem(
                    new OpenSessionMenuAction(exitAutosave.get().getAbsolutePath(), IGV.getInstance())
            ));
            // Separate this from the timed autosaves
            if(timedAutosaves.length > 0) {
                addSeparator();
            }
        }
        // Create a menu item for each of the timed autosave files and add it to the menu
        for (File timedAutosave : timedAutosaves) {
            add(MenuAndToolbarUtils.createMenuItem(
                    new OpenSessionMenuAction(timedAutosave.getAbsolutePath(), IGV.getInstance())
            ));
        }
    }

    private void settings() {
        var prefs = PreferencesManager.getPreferences();
        var interval = new JSpinner(new SpinnerNumberModel(
                Math.max(1,prefs.getAsInt(Constants.AUTOSAVE_FREQUENCY)),1,Integer.MAX_VALUE,1));
        var count = new JSpinner(new SpinnerNumberModel(
                Math.max(0,prefs.getAsInt(Constants.AUTOSAVES_TO_KEEP)),0,Integer.MAX_VALUE,1));
        var exit = new JCheckBox("Save on exit",prefs.getAsBoolean(Constants.AUTOSAVE_ON_EXIT));
        var reopen = new JCheckBox("Open the most recent complete backup on startup",
                prefs.getAsBoolean(Constants.AUTOLOAD_LAST_AUTOSAVE));
        Object[] controls = {"Minutes between backups",interval,
                "Timed backups to keep (0 disables the timer)",count,exit,reopen,
                "Session XML includes file paths and imported circular data.",
                "Older timed backups are removed after the next successful save."};
        if (JOptionPane.showConfirmDialog(IGV.getInstance().getMainFrame(),controls,"Autosave settings",
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            interval.commitEdit();
            count.commitEdit();
        } catch (java.text.ParseException ex) {
            JOptionPane.showMessageDialog(this, "Enter whole numbers within the allowed range.");
            return;
        }
        prefs.put(Constants.AUTOSAVE_FREQUENCY,interval.getValue().toString());
        prefs.put(Constants.AUTOSAVES_TO_KEEP,count.getValue().toString());
        prefs.put(Constants.AUTOSAVE_ON_EXIT,exit.isSelected());
        prefs.put(Constants.AUTOLOAD_LAST_AUTOSAVE,reopen.isSelected());
        IGV.getInstance().configureTimedAutosave();
    }
}
