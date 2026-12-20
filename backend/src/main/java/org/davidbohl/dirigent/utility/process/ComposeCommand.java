package org.davidbohl.dirigent.utility.process;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ComposeCommand {

    private ComposeCommand() {
    }

    public static List<String> split(String composeCommand) {
        return new ArrayList<>(Arrays.asList(composeCommand.trim().split("\\s+")));
    }
}
