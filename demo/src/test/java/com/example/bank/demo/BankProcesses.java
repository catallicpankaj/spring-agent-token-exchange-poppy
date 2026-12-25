package com.example.bank.demo;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Starts the real jars, each in its own JVM, and stops them after the tests. */
class BankProcesses implements AutoCloseable {

    private static final Path ROOT = Path.of(System.getProperty("demo.root")).toAbsolutePath().normalize();
    private static final String VERSION = System.getProperty("demo.version");

    private record Running(String name, int port, Process process, Path log) {
    }

    private final Map<String, Running> running = new LinkedHashMap<>();

    static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    void start(String name, String module, int port, String... options) throws IOException {
        Path logs = Files.createDirectories(ROOT.resolve("demo/target/service-logs"));
        Path log = logs.resolve(name + ".log");
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx256m", "-XX:TieredStopAtLevel=1", "-jar",
                ROOT.resolve(module + "/target/" + module + "-" + VERSION + ".jar").toString(),
                "--server.port=" + port));
        command.addAll(Arrays.asList(options));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        running.put(name, new Running(name, port, process, log));
    }

    void waitUntilReady() throws IOException, InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        for (Running service : running.values()) {
            while (!accepts(service.port())) {
                if (!service.process().isAlive() || Instant.now().isAfter(deadline)) {
                    throw new IllegalStateException(service.name() + " did not start:\n"
                            + Files.readString(service.log()));
                }
                Thread.sleep(100);
            }
        }
    }

    private static boolean accepts(int port) {
        try (Socket socket = new Socket("localhost", port)) {
            return socket.isConnected();
        }
        catch (IOException notYet) {
            return false;
        }
    }

    @Override
    public void close() {
        running.values().forEach(service -> service.process().destroy());
        running.values().forEach(service -> service.process().onExit().join());
    }
}
