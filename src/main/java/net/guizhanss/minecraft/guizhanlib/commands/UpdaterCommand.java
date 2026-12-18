package net.guizhanss.minecraft.guizhanlib.commands;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import net.guizhanss.guizhanlib.minecraft.commands.BaseCommand;
import net.guizhanss.guizhanlib.minecraft.commands.SubCommand;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.i18n.GuizhanLibArgument;
import net.guizhanss.minecraft.guizhanlib.updater.universal.UniversalUpdater;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;

/**
 * The updater command tree ({@code check}, {@code download}, {@code list}, {@code set}) on the
 * library's command framework. Bukkit enforces the plugin.yml permission before any executor code
 * runs, so no permission checks are needed here.
 */
public final class UpdaterCommand extends BaseCommand {

    private final UniversalUpdater updater;

    /**
     * Call {@link #register()} to wire the command up.
     *
     * @param command Bukkit command to register
     * @param updater updater receiving command operations
     */
    public UpdaterCommand(@Nonnull PluginCommand command, @Nonnull UniversalUpdater updater) {
        super(
                command,
                (cmd, sender) -> GuizhanLib.getTranslator().textFor(sender, "command.help.root"),
                "check|download|list|set");
        this.updater = updater;
        addSubCommand(
                new CheckSub(this), new DownloadSub(this), new ListSub(this), new SetSub(this));
    }

    @Override
    @ParametersAreNonnullByDefault
    public void onExecute(CommandSender sender, String[] args) {
        throw new UnsupportedOperationException("The updater command only runs sub-commands");
    }

    private List<String> targets() {
        List<String> targets = new ArrayList<>(List.of("all"));
        targets.addAll(updater.registeredNames());
        return targets;
    }

    private static List<String> filtered(List<String> choices, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return choices.stream()
                .filter(choice -> choice.toLowerCase(Locale.ROOT).startsWith(p))
                .toList();
    }

    private static void sendResult(
            CommandSender sender, UniversalUpdater.CommandResult result, String target) {
        if (result.message() != null) {
            sender.sendMessage(result.message());
        } else if (!result.ok()) {
            sender.sendMessage(
                    GuizhanLib.getTranslator()
                            .component(
                                    sender,
                                    "command.download.failed",
                                    GuizhanLibArgument.of("plugin", target)));
        }
    }

    private static final class CheckSub extends SubCommand {
        private final UpdaterCommand root;

        CheckSub(UpdaterCommand root) {
            super(
                    root,
                    "check",
                    (cmd, sender) ->
                            GuizhanLib.getTranslator().textFor(sender, "command.help.check"),
                    "[target]");
            this.root = root;
        }

        @Override
        @ParametersAreNonnullByDefault
        public void onExecute(CommandSender sender, String[] args) {
            sendResult(sender, root.updater.check(args.length > 0 ? args[0] : null, sender), "all");
        }

        @Override
        @ParametersAreNonnullByDefault
        public List<String> onTab(CommandSender sender, String[] args) {
            return args.length == 1 ? filtered(root.targets(), args[0]) : List.of();
        }
    }

    private static final class DownloadSub extends SubCommand {
        private final UpdaterCommand root;

        DownloadSub(UpdaterCommand root) {
            super(
                    root,
                    "download",
                    (cmd, sender) ->
                            GuizhanLib.getTranslator().textFor(sender, "command.help.download"),
                    "[target]");
            this.root = root;
        }

        @Override
        @ParametersAreNonnullByDefault
        public void onExecute(CommandSender sender, String[] args) {
            sendResult(
                    sender, root.updater.download(args.length > 0 ? args[0] : null, sender), "all");
        }

        @Override
        @ParametersAreNonnullByDefault
        public List<String> onTab(CommandSender sender, String[] args) {
            return args.length == 1 ? filtered(root.targets(), args[0]) : List.of();
        }
    }

    private static final class ListSub extends SubCommand {
        private final UpdaterCommand root;

        ListSub(UpdaterCommand root) {
            super(
                    root,
                    "list",
                    (cmd, sender) ->
                            GuizhanLib.getTranslator().textFor(sender, "command.help.list"),
                    "");
            this.root = root;
        }

        @Override
        @ParametersAreNonnullByDefault
        public void onExecute(CommandSender sender, String[] args) {
            root.updater.list(sender).forEach(sender::sendMessage);
        }
    }

    private static final class SetSub extends SubCommand {
        private final UpdaterCommand root;

        SetSub(UpdaterCommand root) {
            super(
                    root,
                    "set",
                    (cmd, sender) -> GuizhanLib.getTranslator().textFor(sender, "command.help.set"),
                    "<enabled|download> <target> <true|false>");
            this.root = root;
        }

        @Override
        @ParametersAreNonnullByDefault
        public void onExecute(CommandSender sender, String[] args) {
            sendResult(sender, root.updater.set(args[1], args[0], args[2], sender), args[1]);
        }

        @Override
        @ParametersAreNonnullByDefault
        public List<String> onTab(CommandSender sender, String[] args) {
            return switch (args.length) {
                case 1 -> filtered(List.of("enabled", "download"), args[0]);
                case 2 -> filtered(root.targets(), args[1]);
                case 3 -> filtered(List.of("true", "false"), args[2]);
                default -> List.of();
            };
        }
    }
}
