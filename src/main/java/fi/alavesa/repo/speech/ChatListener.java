package fi.alavesa.repo.speech;

import fi.alavesa.repo.RepoPlugin;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Speaks what players type in chat. Read-only: the chat line itself is not touched (other plugins decide who sees it),
 * and a message that another plugin cancelled is not spoken.
 */
public final class ChatListener implements Listener {

    private final RepoPlugin plugin;

    public ChatListener(RepoPlugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        var player = event.getPlayer();
        // the event is asynchronous; speech and entities belong to the server thread
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) plugin.speech().say(player, text);
        });
    }
}
