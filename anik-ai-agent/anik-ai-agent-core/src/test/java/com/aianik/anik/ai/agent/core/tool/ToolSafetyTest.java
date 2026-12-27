package com.aianik.anik.ai.agent.core.tool;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolSafetyTest {

    @TempDir
    Path dir;

    @Test
    void shellRunsInsideTheSkillDirectory() throws Exception {
        Files.createDirectories(dir.resolve("7/1"));
        ShellTool shell = new ShellTool(dir.toString(), 5000, 100);
        assertEquals(dir.resolve("7/1").toRealPath().toString(), shell.execute("pwd", "7/1"));
        assertTrue(shell.execute("pwd", "/etc").startsWith("Error"));
        assertTrue(shell.execute("pwd", "../..").startsWith("Error"));
    }

    @Test
    void shellHidesTheEnvironmentOfTheProcess() {
        String names = new ShellTool(dir.toString(), 5000, 100).execute("env | cut -d= -f1", null);
        assertTrue(names.contains("PATH"), names);
        assertFalse(names.contains("JAVA_HOME") || names.contains("MAVEN"), names);
    }

    @Test
    void shellStopsAtTheTimeLimitAlsoWhileOutputComes() {
        long start = System.nanoTime();
        String result = new ShellTool(dir.toString(), 700, 5).execute("while true; do echo x; sleep 0.05; done", null);
        assertTrue(result.contains("stopped after"), result);
        assertTrue((System.nanoTime() - start) / 1_000_000 < 6000);
    }

    @Test
    void shellReportsExitCodeAndShortensOutput() {
        String result = new ShellTool(dir.toString(), 5000, 3).execute("seq 10; exit 4", null);
        assertTrue(result.startsWith("1\n2\n3\n") && result.contains("3 of 10") && result.endsWith("Exit code: 4"), result);
    }

    @Test
    void privateAddressesAreRecognized() throws Exception {
        for (String ip : List.of("127.0.0.1", "10.1.2.3", "172.20.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1",
                "0.0.0.0", "255.255.255.255", "::1", "fd00::1", "fe80::1", "64:ff9b::7f00:1", "2002:7f00:1::")) {
            assertTrue(HttpTool.isPrivate(InetAddress.getByName(ip)), ip);
        }
        for (String ip : List.of("1.1.1.1", "93.184.216.34", "172.32.0.1", "2606:4700::1111")) {
            assertFalse(HttpTool.isPrivate(InetAddress.getByName(ip)), ip);
        }
    }

    @Test
    void httpNeedsPermissionForTheOwnNetworkAlsoAfterARedirect() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/ok", exchange -> {
            byte[] body = "inside".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/away", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/ok");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://localhost:" + server.getAddress().getPort();
            assertTrue(new HttpTool(3000, List.of()).request(base + "/ok", null, null, null, null).contains("not allowed"));
            HttpTool allowed = new HttpTool(3000, List.of("localhost"));
            assertTrue(allowed.request(base + "/ok", null, null, null, null).contains("inside"));
            assertTrue(allowed.request(base + "/away", null, null, null, null).contains("not allowed"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void skillVersionIsNeverAPath() {
        assertEquals(dir.resolve("5").resolve("1"), ReadSkillTool.skillDir(dir.toString(), 5L, "../../x"));
        assertEquals(dir.resolve("5").resolve("12"), ReadSkillTool.skillDir(dir.toString(), 5L, "12"));
    }
}
