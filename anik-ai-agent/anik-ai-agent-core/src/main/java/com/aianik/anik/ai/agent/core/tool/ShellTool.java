package com.aianik.anik.ai.agent.core.tool;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Runs commands for skills. The command gets neither the environment of this process (it holds tokens
 * and keys) nor a working directory outside of the skill directory, and is ended at the time limit.
 * This is no sandbox: the command still has the rights of the user this process runs as.
 *
 * @author opensnail
 */
@Slf4j
public class ShellTool {

    private static final Set<String> SAFE_ENVIRONMENT = Set.of(
            "PATH", "LANG", "LC_ALL", "TZ", "TMPDIR", "TEMP", "TMP", "SystemRoot", "PATHEXT", "ComSpec");
    private static final int MAX_LINE = 4000;

    private final Path root;
    private final long commandTimeout;
    private final int maxOutputLines;

    public ShellTool(String workingDirectory, long commandTimeout, int maxOutputLines) {
        this.root = Path.of(workingDirectory).toAbsolutePath().normalize();
        this.commandTimeout = commandTimeout;
        this.maxOutputLines = maxOutputLines;
    }

    @Tool(name = "shell", description = "Execute a shell command. Can be used to run scripts in the skill directory and view files. "
            + "Supports chained commands (&& or ;).")
    public String execute(
            @ToolParam(description = "The shell command to execute") String command,
            @ToolParam(description = "Working directory inside the skill directory (optional)", required = false) String workDir) {
        if (command == null || command.isBlank()) {
            return "Error: command cannot be empty";
        }
        log.info("shell: {}", command);
        Process process = null;
        try {
            Files.createDirectories(root);
            Path directory = workDir == null || workDir.isBlank() ? root : root.resolve(workDir.trim()).normalize();
            if (!Files.isDirectory(directory) || !directory.toRealPath().startsWith(root.toRealPath())) {
                return "Error: the working directory has to be inside of " + root;
            }
            boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
            ProcessBuilder builder = windows
                    ? new ProcessBuilder("cmd", "/c", command) : new ProcessBuilder("/bin/sh", "-c", command);
            Map<String, String> environment = builder.environment();
            environment.keySet().removeIf(name -> !SAFE_ENVIRONMENT.contains(name));
            environment.put("HOME", root.toString());
            process = builder.directory(directory.toFile()).redirectErrorStream(true).start();
            process.getOutputStream().close();

            Output output = new Output();
            Process running = process;
            Thread reader = Thread.ofVirtual().start(() -> output.read(running));
            if (!process.waitFor(commandTimeout, TimeUnit.MILLISECONDS)) {
                stop(process);
                reader.join(1000);
                return output.text() + "\n\nError: stopped after " + commandTimeout / 1000.0 + " seconds";
            }
            // a program left running in the background can keep the output open
            reader.join(1000);
            String text = output.text();
            return process.exitValue() == 0 ? text : text + "\n\nExit code: " + process.exitValue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Error: interrupted";
        } catch (Exception e) {
            log.warn("Shell command failed", e);
            return "Error: " + e.getMessage();
        } finally {
            if (process != null) {
                stop(process);
            }
        }
    }

    private static void stop(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    private final class Output {
        private final StringBuilder text = new StringBuilder();
        private int lines;

        void read(Process process) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    add(line);
                }
            } catch (IOException ignored) {
                // the process was ended
            }
        }

        private synchronized void add(String line) {
            if (++lines <= maxOutputLines) {
                text.append(line, 0, Math.min(line.length(), MAX_LINE)).append('\n');
            }
        }

        synchronized String text() {
            if (lines == 0) {
                return "<No output>";
            }
            return text.toString().stripTrailing()
                    + (lines > maxOutputLines ? "\n\n... only the first " + maxOutputLines + " of " + lines + " lines" : "");
        }
    }
}
