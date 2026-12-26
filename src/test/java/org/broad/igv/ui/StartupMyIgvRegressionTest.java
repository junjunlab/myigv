package org.broad.igv.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class StartupMyIgvRegressionTest {
    @Test public void automaticRecoveryRespectsLaunchArguments() {
        assertTrue(new Main.IGVArgs(new String[0]).canRestoreAutosave());
        assertTrue(new Main.IGVArgs(new String[]{"--port","60151"}).canRestoreAutosave());
        for (String[] args : new String[][]{{"data.bw"},{"project.xml"},{"-g","hg38"},
                {"-l","chr1:1-500"},{"-b","commands.txt"}}) {
            assertFalse(args[0], new Main.IGVArgs(args).canRestoreAutosave());
        }
    }
}
