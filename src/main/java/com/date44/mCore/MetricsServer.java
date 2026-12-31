package com.date44.mCore;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.management.OperatingSystemMXBean;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Small HTTP server exposing a JSON snapshot of server and plugin metrics.
 * The server binds to localhost by default and is consumed by MetricPirats.
 */
final class MetricsServer {
    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final MCore plugin;
    private final String host;
    private final int port;
    private final String token;
    private final long snapshotIntervalTicks;
    private final Logger logger;

    private HttpServer server;
    private ExecutorService executor;
    private BukkitTask snapshotTask;
    private volatile String cachedSnapshot;

    MetricsServer(
            MCore plugin,
            String host,
            int port,
            String token,
            long snapshotIntervalTicks) {
        this.plugin = plugin;
        this.host = host;
        this.port = port;
        this.token = token == null ? "" : token.trim();
        this.snapshotIntervalTicks = Math.max(1L, snapshotIntervalTicks);
        this.logger = plugin.getLogger();
    }

    boolean start() {
        try {
            server = HttpServer.create(new InetSocketAddress(host, port), 0);
        } catch (IOException | IllegalArgumentException exception) {
            logger.log(
                    Level.SEVERE,
                    "Could not start metrics HTTP server on " + host + ":" + port,
                    exception);
            server = null;
            return false;
        }

        executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "MCore-Metrics-HTTP");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/metrics", exchange -> handle(exchange, false));
        server.createContext("/health", exchange -> handle(exchange, true));
        server.start();

        refreshSnapshot();
        snapshotTask = Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::refreshSnapshot,
                snapshotIntervalTicks,
                snapshotIntervalTicks);
        logger.info("Metrics HTTP server started on http://" + host + ":" + port + "/metrics");
        return true;
    }

    void stop() {
        if (snapshotTask != null) {
            snapshotTask.cancel();
            snapshotTask = null;
        }
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        cachedSnapshot = null;
    }

    private void refreshSnapshot() {
        try {
            cachedSnapshot = GSON.toJson(buildSnapshot());
        } catch (RuntimeException exception) {
            logger.log(Level.WARNING, "Could not build metrics snapshot", exception);
        }
    }

    private JsonObject buildSnapshot() {
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA_VERSION);
        root.addProperty("collected_at", Instant.now().toString());
        root.add("server", buildServerSection());
        root.add("plugins", buildPluginsSection());
        return root;
    }

    private JsonObject buildServerSection() {
        JsonObject serverJson = new JsonObject();
        serverJson.addProperty("name", Bukkit.getName());
        serverJson.addProperty("version", Bukkit.getVersion());
        serverJson.addProperty("minecraft_version", Bukkit.getMinecraftVersion());
        serverJson.addProperty("bukkit_version", Bukkit.getBukkitVersion());

        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        serverJson.addProperty("uptime_seconds", runtime.getUptime() / 1000L);

        serverJson.addProperty("online_players", Bukkit.getOnlinePlayers().size());
        serverJson.addProperty("max_players", Bukkit.getMaxPlayers());

        double[] tps = Bukkit.getTPS();
        JsonObject tpsJson = new JsonObject();
        tpsJson.addProperty("1m", valueAt(tps, 0));
        tpsJson.addProperty("5m", valueAt(tps, 1));
        tpsJson.addProperty("15m", valueAt(tps, 2));
        serverJson.add("tps", tpsJson);

        serverJson.add("mspt", buildMspt());
        serverJson.add("memory", buildMemory());
        serverJson.add("process", buildProcess());
        serverJson.add("worlds", buildWorlds());
        return serverJson;
    }

    private JsonObject buildMspt() {
        JsonObject mspt = new JsonObject();
        mspt.addProperty("average", Bukkit.getAverageTickTime());

        long[] tickTimes = Bukkit.getTickTimes();
        double min = 0.0;
        double max = 0.0;
        double last = 0.0;
        if (tickTimes.length > 0) {
            min = Double.MAX_VALUE;
            for (long tickTime : tickTimes) {
                double millis = tickTime / 1_000_000.0;
                min = Math.min(min, millis);
                max = Math.max(max, millis);
            }
            last = tickTimes[tickTimes.length - 1] / 1_000_000.0;
        }
        mspt.addProperty("min", min);
        mspt.addProperty("max", max);
        mspt.addProperty("last", last);
        return mspt;
    }

    private static JsonObject buildMemory() {
        Runtime runtime = Runtime.getRuntime();
        JsonObject memory = new JsonObject();
        memory.addProperty("used_bytes", runtime.totalMemory() - runtime.freeMemory());
        memory.addProperty("committed_bytes", runtime.totalMemory());
        memory.addProperty("max_bytes", runtime.maxMemory());

        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = memoryBean.getHeapMemoryUsage();
        memory.addProperty("heap_used_bytes", heap.getUsed());
        memory.addProperty("heap_committed_bytes", heap.getCommitted());
        memory.addProperty("heap_max_bytes", heap.getMax());
        MemoryUsage nonHeap = memoryBean.getNonHeapMemoryUsage();
        memory.addProperty("non_heap_used_bytes", nonHeap.getUsed());
        return memory;
    }

    private static JsonObject buildProcess() {
        JsonObject process = new JsonObject();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        process.addProperty("thread_count", threads.getThreadCount());
        process.addProperty("peak_thread_count", threads.getPeakThreadCount());

        java.lang.management.OperatingSystemMXBean os =
                ManagementFactory.getOperatingSystemMXBean();
        process.addProperty("available_processors", os.getAvailableProcessors());
        process.addProperty("load_average", os.getSystemLoadAverage());
        if (os instanceof OperatingSystemMXBean extended) {
            process.addProperty("cpu_load", extended.getProcessCpuLoad());
            process.addProperty("system_cpu_load", extended.getCpuLoad());
            process.addProperty("free_physical_memory_bytes", extended.getFreeMemorySize());
            process.addProperty("total_physical_memory_bytes", extended.getTotalMemorySize());
        }
        return process;
    }

    private static JsonArray buildWorlds() {
        JsonArray worlds = new JsonArray();
        for (World world : Bukkit.getWorlds()) {
            JsonObject worldJson = new JsonObject();
            worldJson.addProperty("name", world.getName());
            worldJson.addProperty("environment", world.getEnvironment().name());
            worldJson.addProperty("players", world.getPlayers().size());
            worldJson.addProperty("chunks", world.getChunkCount());
            worldJson.addProperty("entities", world.getEntityCount());
            worldJson.addProperty("tile_entities", world.getTileEntityCount());
            worlds.add(worldJson);
        }
        return worlds;
    }

    private JsonArray buildPluginsSection() {
        Map<String, Metrics.PluginMetrics> metrics = plugin.metrics().snapshot();
        Plugin[] plugins = Bukkit.getPluginManager().getPlugins();
        Arrays.sort(plugins, (left, right) -> left.getName().compareToIgnoreCase(right.getName()));

        JsonArray pluginsJson = new JsonArray();
        for (Plugin current : plugins) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", current.getName());
            entry.addProperty("version", current.getPluginMeta().getVersion());
            entry.addProperty("enabled", current.isEnabled());
            JsonArray authors = new JsonArray();
            for (String author : current.getPluginMeta().getAuthors()) {
                authors.add(author);
            }
            entry.add("authors", authors);

            Metrics.PluginMetrics pluginMetrics = metrics.get(current.getName());
            JsonObject counters = new JsonObject();
            JsonObject gauges = new JsonObject();
            if (pluginMetrics != null) {
                for (Map.Entry<String, Long> counter : pluginMetrics.counters().entrySet()) {
                    counters.addProperty(counter.getKey(), counter.getValue());
                }
                for (Map.Entry<String, Double> gauge : pluginMetrics.gauges().entrySet()) {
                    gauges.addProperty(gauge.getKey(), gauge.getValue());
                }
            }
            entry.add("counters", counters);
            entry.add("gauges", gauges);
            pluginsJson.add(entry);
        }
        return pluginsJson;
    }

    private void handle(HttpExchange exchange, boolean health) throws IOException {
        try {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                plugin.metrics().increment(plugin, "http.requests_rejected");
                sendJson(exchange, 405, "{\"error\":\"method_not_allowed\"}");
                return;
            }
            if (!isAuthorized(exchange)) {
                plugin.metrics().increment(plugin, "http.requests_rejected");
                sendJson(exchange, 401, "{\"error\":\"unauthorized\"}");
                return;
            }
            plugin.metrics().increment(plugin, "http.requests");
            if (health) {
                sendJson(exchange, 200, "{\"status\":\"ok\"}");
                return;
            }
            String snapshot = cachedSnapshot;
            if (snapshot == null) {
                sendJson(exchange, 503, "{\"error\":\"snapshot_unavailable\"}");
                return;
            }
            sendJson(exchange, 200, snapshot);
        } catch (RuntimeException exception) {
            plugin.metrics().increment(plugin, "http.errors");
            logger.log(Level.WARNING, "Metrics HTTP request failed", exception);
            try {
                sendJson(exchange, 500, "{\"error\":\"internal_error\"}");
            } catch (IOException | RuntimeException ignored) {
                // The client may have disconnected before the response was written.
            }
        } finally {
            exchange.close();
        }
    }

    private boolean isAuthorized(HttpExchange exchange) {
        if (token.isEmpty()) {
            return true;
        }
        String provided = exchange.getRequestHeaders().getFirst("Authorization");
        if (provided != null && provided.startsWith("Bearer ")) {
            provided = provided.substring("Bearer ".length()).trim();
        }
        if (provided == null || provided.isEmpty()) {
            provided = exchange.getRequestHeaders().getFirst("X-Metrics-Token");
        }
        if (provided == null || provided.isEmpty()) {
            provided = queryParameter(exchange.getRequestURI().getRawQuery(), "token");
        }
        if (provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private static String queryParameter(String rawQuery, String name) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            String key = separator >= 0 ? pair.substring(0, separator) : pair;
            if (!name.equals(key)) {
                continue;
            }
            String value = separator >= 0 ? pair.substring(separator + 1) : "";
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        }
        return null;
    }

    private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static double valueAt(double[] values, int index) {
        return values != null && index >= 0 && index < values.length ? values[index] : 0.0;
    }
}
