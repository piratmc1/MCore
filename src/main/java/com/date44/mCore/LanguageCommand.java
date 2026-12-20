package com.date44.mCore;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Handles /language commands for viewing and changing the interface language.
 */
public final class LanguageCommand implements CommandExecutor, TabCompleter {
    private static final String NAMESPACE = "mcore";
    private static final String PERMISSION_USE = "mcore.language";
    private static final String PERMISSION_OTHERS = "mcore.language.others";
    private static final String LIST_SUBCOMMAND = "list";

    private final Localization localization;
    private final Logger logger;

    public LanguageCommand(Localization localization, Logger logger) {
        this.localization = localization;
        this.logger = logger;
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args) {
        if (args.length == 0) {
            showCurrentLanguage(sender);
            return true;
        }
        if (args[0].equalsIgnoreCase(LIST_SUBCOMMAND)) {
            listLanguages(sender);
            return true;
        }
        String code = args[0].toLowerCase(Locale.ROOT);
        if (args.length >= 2) {
            setOtherLanguage(sender, code, args[1]);
            return true;
        }
        setOwnLanguage(sender, code);
        return true;
    }

    private void showCurrentLanguage(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sendUsage(sender);
            return;
        }
        if (!hasPermission(sender, PERMISSION_USE)) {
            return;
        }
        localization.send(
                sender,
                NAMESPACE,
                "language-current",
                "%language%",
                localization.languageName(localization.languageOf(player)));
    }

    private void listLanguages(CommandSender sender) {
        if (!hasPermission(sender, PERMISSION_USE)) {
            return;
        }
        localization.send(sender, NAMESPACE, "language-list-header");
        for (String code : localization.languages()) {
            localization.send(
                    sender,
                    NAMESPACE,
                    "language-list-entry",
                    "%code%", code,
                    "%language%", localization.languageName(code));
        }
    }

    private void setOwnLanguage(CommandSender sender, String code) {
        if (!(sender instanceof Player player)) {
            localization.send(sender, NAMESPACE, "player-only");
            return;
        }
        if (!hasPermission(sender, PERMISSION_USE)) {
            return;
        }
        if (!requireKnownLanguage(sender, code)) {
            return;
        }
        if (!saveLanguage(sender, player.getUniqueId(), code)) {
            return;
        }
        localization.send(
                sender,
                NAMESPACE,
                "language-changed",
                "%language%",
                localization.languageName(code));
    }

    private void setOtherLanguage(CommandSender sender, String code, String targetName) {
        if (!hasPermission(sender, PERMISSION_OTHERS)) {
            return;
        }
        if (!requireKnownLanguage(sender, code)) {
            return;
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            localization.send(
                    sender,
                    NAMESPACE,
                    "language-player-not-found",
                    "%player%", targetName);
            return;
        }
        if (!saveLanguage(sender, target.getUniqueId(), code)) {
            return;
        }
        localization.send(
                sender,
                NAMESPACE,
                "language-changed-other",
                "%player%", target.getName(),
                "%language%", localization.languageName(code));
        localization.send(
                target,
                NAMESPACE,
                "language-changed-target",
                "%language%", localization.languageName(code));
    }

    private boolean requireKnownLanguage(CommandSender sender, String code) {
        if (localization.isKnownLanguage(code)) {
            return true;
        }
        localization.send(
                sender,
                NAMESPACE,
                "language-unknown",
                "%language%", code,
                "%available%", String.join(", ", localization.languages()));
        return false;
    }

    private boolean saveLanguage(CommandSender sender, UUID playerId, String code) {
        try {
            localization.setLanguage(playerId, code);
            return true;
        } catch (SQLException exception) {
            logger.log(Level.SEVERE, "Could not save player language", exception);
            localization.send(sender, NAMESPACE, "language-save-failed");
            return false;
        }
    }

    private boolean hasPermission(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        localization.send(sender, NAMESPACE, "no-permission");
        return false;
    }

    private void sendUsage(CommandSender sender) {
        localization.send(sender, NAMESPACE, "language-usage");
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            if (sender.hasPermission(PERMISSION_USE)) {
                options.add(LIST_SUBCOMMAND);
                options.addAll(localization.languages());
            }
            return filter(options, args[0]);
        }
        if (args.length == 2
                && !args[0].equalsIgnoreCase(LIST_SUBCOMMAND)
                && sender.hasPermission(PERMISSION_OTHERS)) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filter(names, args[1]);
        }
        return List.of();
    }

    private static List<String> filter(Collection<String> options, String prefix) {
        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lowerPrefix)) {
                matches.add(option);
            }
        }
        return matches;
    }
}
