package com.date44.mCore;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.DoubleSupplier;
import java.util.logging.Level;

/**
 * Thread-safe registry of plugin counters and gauges exposed through the
 * MCore metrics HTTP endpoint.
 *
 * <p>Counters are cumulative values increased by plugins. Gauges can be set
 * directly or registered as suppliers evaluated on the server main thread
 * when a snapshot is built, so suppliers may safely read Bukkit state.</p>
 */
public final class Metrics {
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, LongAdder>> counters =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, Double>> gauges =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, DoubleSupplier>> gaugeSuppliers =
            new ConcurrentHashMap<>();
    private final Set<String> failedGauges = ConcurrentHashMap.newKeySet();

    Metrics() {
    }

    public void increment(Plugin plugin, String name) {
        add(plugin, name, 1L);
    }

    public void add(Plugin plugin, String name, long delta) {
        String pluginName = pluginName(plugin);
        String metricName = metricName(name);
        counters.computeIfAbsent(pluginName, key -> new ConcurrentHashMap<>())
                .computeIfAbsent(metricName, key -> new LongAdder())
                .add(delta);
    }

    public void setGauge(Plugin plugin, String name, double value) {
        if (!Double.isFinite(value)) {
            return;
        }
        gauges.computeIfAbsent(pluginName(plugin), key -> new ConcurrentHashMap<>())
                .put(metricName(name), value);
    }

    /**
     * Registers a gauge supplier. The supplier runs on the server main thread
     * while building a metrics snapshot; exceptions are logged once and the
     * gauge is skipped.
     */
    public void registerGauge(Plugin plugin, String name, DoubleSupplier supplier) {
        Objects.requireNonNull(supplier, "supplier");
        String pluginName = pluginName(plugin);
        String metricName = metricName(name);
        gaugeSuppliers.computeIfAbsent(pluginName, key -> new ConcurrentHashMap<>())
                .put(metricName, supplier);
        failedGauges.remove(pluginName + "." + metricName);
    }

    public void removeGauge(Plugin plugin, String name) {
        String pluginName = pluginName(plugin);
        String metricName = metricName(name);
        ConcurrentHashMap<String, DoubleSupplier> suppliers = gaugeSuppliers.get(pluginName);
        if (suppliers != null) {
            suppliers.remove(metricName);
        }
        ConcurrentHashMap<String, Double> values = gauges.get(pluginName);
        if (values != null) {
            values.remove(metricName);
        }
        failedGauges.remove(pluginName + "." + metricName);
    }

    public void clearGauges(Plugin plugin) {
        String pluginName = pluginName(plugin);
        gaugeSuppliers.remove(pluginName);
        gauges.remove(pluginName);
        failedGauges.removeIf(key -> key.startsWith(pluginName + "."));
    }

    public void clear(Plugin plugin) {
        String pluginName = pluginName(plugin);
        counters.remove(pluginName);
        gaugeSuppliers.remove(pluginName);
        gauges.remove(pluginName);
        failedGauges.removeIf(key -> key.startsWith(pluginName + "."));
    }

    /**
     * Builds a stable snapshot of all counters and gauges. Evaluate it on the
     * server main thread when suppliers read Bukkit state.
     */
    public Map<String, PluginMetrics> snapshot() {
        Map<String, Map<String, Long>> counterSnapshot = new TreeMap<>();
        for (Map.Entry<String, ConcurrentHashMap<String, LongAdder>> entry : counters.entrySet()) {
            Map<String, Long> values = new TreeMap<>();
            for (Map.Entry<String, LongAdder> metric : entry.getValue().entrySet()) {
                values.put(metric.getKey(), metric.getValue().sum());
            }
            counterSnapshot.put(entry.getKey(), values);
        }

        Set<String> pluginNames = new TreeSet<>();
        pluginNames.addAll(counterSnapshot.keySet());
        pluginNames.addAll(gauges.keySet());
        pluginNames.addAll(gaugeSuppliers.keySet());

        Map<String, PluginMetrics> result = new TreeMap<>();
        for (String pluginName : pluginNames) {
            Map<String, Double> gaugeValues = new TreeMap<>();
            Map<String, Double> directValues = gauges.get(pluginName);
            if (directValues != null) {
                gaugeValues.putAll(directValues);
            }
            Map<String, DoubleSupplier> suppliers = gaugeSuppliers.get(pluginName);
            if (suppliers != null) {
                for (Map.Entry<String, DoubleSupplier> entry : new TreeMap<>(suppliers).entrySet()) {
                    try {
                        double value = entry.getValue().getAsDouble();
                        if (Double.isFinite(value)) {
                            gaugeValues.put(entry.getKey(), value);
                        }
                    } catch (RuntimeException exception) {
                        String key = pluginName + "." + entry.getKey();
                        if (failedGauges.add(key)) {
                            Bukkit.getLogger().log(
                                    Level.WARNING,
                                    "Could not evaluate metrics gauge '" + key + "'",
                                    exception);
                        }
                    }
                }
            }
            result.put(pluginName, new PluginMetrics(
                    Collections.unmodifiableMap(counterSnapshot.getOrDefault(pluginName, Map.of())),
                    Collections.unmodifiableMap(gaugeValues)));
        }
        return Collections.unmodifiableMap(result);
    }

    private static String pluginName(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        return Objects.requireNonNull(plugin.getName(), "plugin name");
    }

    private static String metricName(String name) {
        String value = Objects.requireNonNull(name, "name").trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Metric name must not be blank");
        }
        return value;
    }

    public record PluginMetrics(Map<String, Long> counters, Map<String, Double> gauges) {
    }
}
