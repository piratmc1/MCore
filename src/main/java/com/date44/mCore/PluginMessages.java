package com.date44.mCore;

import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;

/**
 * Sends localized messages for one plugin from the shared MCore language files.
 *
 * <p>Messages use the plugin namespace in {@code plugins/MCore/lang/<code>.yml}.
 * Optional {@code messages.<key>} entries in the plugin configuration override
 * individual shared translations.
 */
public final class PluginMessages {
    private static final String CONFIG_PREFIX = "messages.";

    private final Localization localization;
    private final String namespace;
    private final FileConfiguration overrides;

    PluginMessages(Localization localization, String namespace, FileConfiguration overrides) {
        this.localization = localization;
        this.namespace = namespace;
        this.overrides = overrides;
    }

    public void send(CommandSender receiver, String key, String... placeholders) {
        receiver.sendMessage(prefix(receiver).append(get(receiver, key, placeholders)));
    }

    public Component get(CommandSender receiver, String key, String... placeholders) {
        String configured = overrideString(key);
        if (configured != null) {
            return Localization.color(Localization.applyPlaceholders(configured, placeholders));
        }
        return localization.message(receiver, namespace, key, placeholders);
    }

    public List<Component> getList(CommandSender receiver, String key, String... placeholders) {
        List<String> configured = overrideList(key);
        if (!configured.isEmpty()) {
            List<Component> components = new ArrayList<>(configured.size());
            for (String line : configured) {
                components.add(Localization.color(
                        Localization.applyPlaceholders(line, placeholders)));
            }
            return List.copyOf(components);
        }
        return localization.lines(receiver, namespace, key, placeholders);
    }

    public void sendList(CommandSender receiver, String key, String... placeholders) {
        for (Component line : getList(receiver, key, placeholders)) {
            receiver.sendMessage(line);
        }
    }

    public String text(CommandSender receiver, String key, String... placeholders) {
        String configured = overrideString(key);
        if (configured != null) {
            return Localization.applyPlaceholders(configured, placeholders);
        }
        return localization.text(receiver, namespace, key, placeholders);
    }

    private Component prefix(CommandSender receiver) {
        String configured = overrideString("prefix");
        if (configured != null) {
            return Localization.color(configured);
        }
        return localization.prefix(receiver, namespace);
    }

    private String overrideString(String key) {
        if (overrides == null) {
            return null;
        }
        String path = CONFIG_PREFIX + key;
        return overrides.isString(path) ? overrides.getString(path, "") : null;
    }

    private List<String> overrideList(String key) {
        if (overrides == null) {
            return List.of();
        }
        return overrides.getStringList(CONFIG_PREFIX + key);
    }
}
