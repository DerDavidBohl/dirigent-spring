import java.io.IOException;
import java.io.File;
import java.util.List;
import java.util.Map;

import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.davidbohl.dirigent.utility.process.ProcessRunner;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class ProcessRunnerTest {

    @Test
    void testProcessRunnerWithEnv() throws IOException {

        ProcessRunner runner = new ProcessRunner();

        ProcessResult executeCommand = runner.executeCommand(List.of("printenv"), Map.of("MY_ENV", "TEST"));

        Assertions.assertEquals(0, executeCommand.exitCode());
        

    }

    @Test
    void redactMasksCredentialsInUrls() {
        Assertions.assertEquals("git clone https://***@github.com/o/r.git",
                ProcessRunner.redact("git clone https://user:token@github.com/o/r.git"));
        Assertions.assertEquals("git clone https://github.com/o/r.git",
                ProcessRunner.redact("git clone https://github.com/o/r.git"));
    }

    @Test
    void terminatesACommandThatExceedsItsTimeout() {
        ProcessRunner runner = new ProcessRunner();
        ProcessResult result = runner.executeCommand(List.of("cat"), new File("."), Map.of(), 200);

        Assertions.assertTrue(result.timedOut());
        Assertions.assertNotEquals(0, result.exitCode());
    }

}
