package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.i18n.GuizhanLibArgument;
import net.guizhanss.minecraft.guizhanlib.i18n.GuizhanLibTranslator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Renders updater messages and delivers them on the console and to a calling player. */
final class UpdaterOutput {

    @Nonnull
    static Component singleLine(
            @Nonnull GuizhanLibTranslator translator,
            @Nullable Player player,
            @Nonnull UpdatePass.Result result) {
        String name = result.record().displayName();
        String key =
                switch (result.status()) {
                    case UP_TO_DATE -> "updater.manual.up-to-date";
                    case FAILED -> "updater.manual.failed";
                    case UPDATED -> "updater.manual.updated";
                    // a blocked external project is reported like any other available update
                    case HAS_UPDATE ->
                            result.reason() == UpdatePass.Reason.EXTERNAL
                                    ? "updater.manual.external"
                                    : "updater.manual.check";
                };
        Component line =
                translator.component(
                        player,
                        key,
                        GuizhanLibArgument.of("plugin", name),
                        GuizhanLibArgument.of(
                                "current",
                                result.localVersion() == null ? "" : result.localVersion()),
                        GuizhanLibArgument.of(
                                "latest",
                                result.remoteVersion() == null ? "" : result.remoteVersion()));
        URI url = result.downloadUrl();
        if (url != null) {
            // clickable for players, plain text for the console
            line =
                    line.append(
                            Component.text(" " + url)
                                    .clickEvent(ClickEvent.openUrl(url.toString())));
        }
        return line;
    }

    @Nonnull
    static Component errorLine(
            @Nonnull GuizhanLibTranslator translator,
            @Nullable Player player,
            @Nonnull UpdatePass.Reason reason,
            String name) {
        return translator.component(
                player, errorKey(reason), GuizhanLibArgument.of("plugin", name));
    }

    @Nonnull
    static Component externalLine(
            @Nonnull GuizhanLibTranslator translator,
            @Nullable Player player,
            @Nonnull String name) {
        return translator.component(
                player, "updater.download.external", GuizhanLibArgument.of("plugin", name));
    }

    /**
     * Builds the summary lines for a finished pass; shared by the console (default language) and
     * player (own locale) output tracks.
     */
    @Nonnull
    static List<Component> summaryLines(
            @Nonnull GuizhanLibTranslator translator,
            @Nullable Player player,
            @Nonnull List<UpdatePass.Result> results,
            boolean check) {
        List<Component> lines = new ArrayList<>();
        lines.add(
                translator.component(
                        player,
                        "updater.summary.total",
                        GuizhanLibArgument.of("count", results.size())));
        List<String> sections =
                check
                        ? List.of(
                                "updater.summary.up-to-date",
                                "updater.summary.failed",
                                "updater.summary.has-update")
                        : List.of(
                                "updater.summary.up-to-date",
                                "updater.summary.failed",
                                "updater.summary.updated",
                                "updater.summary.has-update");
        for (String section : sections) {
            List<String> names = new ArrayList<>();
            for (var result : results) {
                if (matches(result, section)) {
                    names.add(displayName(result));
                }
            }
            if (!names.isEmpty()) {
                lines.add(
                        translator.component(
                                player,
                                section,
                                GuizhanLibArgument.of("plugins", String.join(", ", names))));
            }
        }
        if (results.stream().anyMatch(UpdaterOutput::isFailure)) {
            lines.add(translator.component(player, "updater.summary.view-errors"));
        }
        if (check && results.stream().anyMatch(UpdaterOutput::hasUpdate)) {
            lines.add(translator.component(player, "updater.summary.hint-check"));
        }
        if (!check && results.stream().anyMatch(UpdaterOutput::downloadBlocked)) {
            lines.add(translator.component(player, "updater.summary.hint-download"));
        }
        if (!check && results.stream().anyMatch(r -> r.status() == UpdatePass.Status.UPDATED)) {
            lines.add(translator.component(player, "updater.summary.restart"));
        }
        return lines;
    }

    private static boolean isFailure(@Nonnull UpdatePass.Result result) {
        return result.status() == UpdatePass.Status.FAILED;
    }

    private static boolean hasUpdate(@Nonnull UpdatePass.Result result) {
        return result.status() == UpdatePass.Status.HAS_UPDATE;
    }

    private static boolean downloadBlocked(@Nonnull UpdatePass.Result result) {
        return result.status() == UpdatePass.Status.HAS_UPDATE
                && result.reason() == UpdatePass.Reason.DOWNLOAD_DISABLED;
    }

    /** Appends " (local → remote)" for available updates whose versions are known. */
    @Nonnull
    private static String displayName(@Nonnull UpdatePass.Result result) {
        String name = result.record().displayName();
        String local = result.localVersion();
        String remote = result.remoteVersion();
        if (result.status() != UpdatePass.Status.HAS_UPDATE
                || local == null
                || local.isBlank()
                || remote == null
                || remote.isBlank()) {
            return name;
        }
        return name + " (" + local + " → " + remote + ")";
    }

    private static boolean matches(@Nonnull UpdatePass.Result result, @Nonnull String section) {
        return switch (section) {
            case "updater.summary.up-to-date" -> result.status() == UpdatePass.Status.UP_TO_DATE;
            case "updater.summary.failed" -> isFailure(result);
            case "updater.summary.updated" -> result.status() == UpdatePass.Status.UPDATED;
            case "updater.summary.has-update" -> hasUpdate(result);
            default -> false;
        };
    }

    @Nonnull
    private static String errorKey(@Nonnull UpdatePass.Reason reason) {
        return switch (reason) {
            case NO_MAPPING -> "updater.check.no-mapping";
            case MAPPING_INCOMPLETE, VERSION_UNKNOWN -> "updater.check.info-incomplete";
            case RESOLVE_UNAVAILABLE, LATEST_FAILED -> "updater.check.resolve-unavailable";
            case PROJECT_MISSING -> "updater.check.project-missing";
            case CHANNEL_MISSING -> "updater.check.channel-missing";
            case CHECKSUM_MISSING -> "updater.check.checksum-missing";
            case PREPARE_FAILED -> "updater.download.download-io";
            case COMMIT_FAILED -> "updater.download.publish-failed";
            case COMMIT_STALE -> "updater.download.record-stale";
            // never emitted as an error line
            case EXTERNAL, DOWNLOAD_DISABLED ->
                    throw new IllegalStateException("Unexpected error reason: " + reason);
        };
    }

    @Nullable private final CommandSender sender;
    private final UpdatePass.Mode mode;
    @Nullable private final Player player;

    UpdaterOutput(@Nullable CommandSender sender, UpdatePass.Mode mode) {
        this.sender = sender;
        this.mode = mode;
        this.player = sender instanceof Player online ? online : null;
    }

    void startLine() {
        var translator = GuizhanLib.getTranslator();
        emit(player -> List.of(translator.component(player, "updater.task.start")));
    }

    void singleLine(UpdatePass.Result result) {
        var translator = GuizhanLib.getTranslator();
        emit(player -> List.of(singleLine(translator, player, result)));
    }

    void errorLine(UpdatePass.Reason reason, String name) {
        var translator = GuizhanLib.getTranslator();
        emit(player -> List.of(errorLine(translator, player, reason, name)));
    }

    void externalLine(String name) {
        var translator = GuizhanLib.getTranslator();
        emit(player -> List.of(externalLine(translator, player, name)));
    }

    void commandError(String key) {
        var translator = GuizhanLib.getTranslator();
        emit(player -> List.of(translator.component(player, key)));
    }

    void summary(List<UpdatePass.Result> results) {
        var translator = GuizhanLib.getTranslator();
        var check = mode == UpdatePass.Mode.CHECK;
        // gold double rules bracket the console summary so it stands out in long logs
        emit(
                player -> summaryLines(translator, player, results, check),
                Component.text("═".repeat(40), NamedTextColor.GOLD));
    }

    private void emit(@Nonnull Function<Player, List<Component>> lines) {
        emit(lines, null);
    }

    private void emit(
            @Nonnull Function<Player, List<Component>> lines, @Nullable Component border) {
        // console renders components (ANSI colors), prefixed to keep the source visible in
        // mixed logs; a calling player gets a component in its own locale
        var prefix = Component.text("[" + GuizhanLib.getInstance().getName() + "] ");
        var console = Bukkit.getConsoleSender();
        try {
            if (border != null) {
                console.sendMessage(prefix.append(border));
            }
            for (Component line : lines.apply(null)) {
                console.sendMessage(prefix.append(line));
            }
            if (border != null) {
                console.sendMessage(prefix.append(border));
            }
        } catch (RuntimeException ex) {
            warn("Unable to deliver update output to console", ex);
        }
        if (sender != null && sender != console) {
            List<Component> rendered;
            try {
                rendered = lines.apply(player);
            } catch (RuntimeException ex) {
                warn("Unable to render update output for command sender", ex);
                return;
            }
            try {
                for (Component line : rendered) {
                    sender.sendMessage(line);
                }
            } catch (RuntimeException ex) {
                // the recipient may have left during the pass
                warn("Unable to deliver update output to command sender", ex);
            }
        }
    }

    private static void warn(String message, RuntimeException ex) {
        var plugin = GuizhanLib.getInstance();
        if (plugin != null) {
            plugin.getLogger()
                    .log(
                            java.util.logging.Level.WARNING,
                            message + " (" + ex.getClass().getSimpleName() + ")");
        }
    }
}
