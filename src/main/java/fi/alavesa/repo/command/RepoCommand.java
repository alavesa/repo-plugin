package fi.alavesa.repo.command;

import fi.alavesa.repo.RepoPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /repo reload | status | say &lt;player&gt; &lt;text&gt;. */
public final class RepoCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION = "repo.admin";
    private static final List<String> SUB = List.of("reload", "status", "say");

    private final RepoPlugin plugin;

    public RepoCommand(RepoPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage("You do not have permission to use /repo.");
            return true;
        }
        if (args.length == 0) return false;
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> plugin.reloadAll(sender);
            case "status" -> status(sender);
            case "say" -> say(sender, args);
            default -> { return false; }
        }
        return true;
    }

    private void status(CommandSender sender) {
        var snap = plugin.packs().snapshot();
        sender.sendMessage("Model: " + (snap == null ? "NOT LOADED (see the console)" : snap.model().fileName + ", " + snap.model().bones.size() + " bones, animations " + snap.model().animations.keySet()));
        sender.sendMessage("Pack: " + (snap == null ? "-" : plugin.packs().url()));
        sender.sendMessage("Player models in the world: " + plugin.models().count() + "; text-to-speech: " + (plugin.voice().ready() ? "ready" : "dictionary not loaded"));
    }

    /** /repo say &lt;player&gt; &lt;text&gt;: the player "says" the text out loud, as if they had typed it (without the chat line). */
    private void say(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /repo say <player> <text>");
            return;
        }
        Player player = Bukkit.getPlayerExact(args[1]);
        if (player == null) {
            sender.sendMessage("No player called " + args[1] + " is online.");
            return;
        }
        String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        if (!plugin.speech().say(player, text)) sender.sendMessage("Nothing was said (text-to-speech is off, the text has no words, or the dictionary is not loaded - see the console).");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) return List.of();
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : SUB) if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("say")) {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
        }
        return out;
    }
}
