package dawnwalker.dev.worldhopper.proxy;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

/**
 * Stops Velocity from moving players between worlds when a backend kicks them.
 * <p>
 * Velocity's default for a kick is "redirect to the next server in {@code try}". For WorldHopper that is wrong:
 * each world owns the player's inventory while they are on it, so a player who loses OtherWorld (shutdown or crash)
 * must be disconnected, not dropped into HomeWorld.
 */
public final class ServerKickHandler {

    private final Logger logger;

    public ServerKickHandler(Logger logger) {
        this.logger = logger;
    }

    @Subscribe
    public void onKicked(KickedFromServerEvent event) {
        String server = event.getServer().getServerInfo().getName();
        Component reason = event.getServerKickReason()
                .orElse(Component.text(server + " is unavailable. Please reconnect later."));

        // Note: in velocity-api 4.4.1 kickedDuringLogin() is just an alias of kickedDuringServerConnect(), so it
        // cannot tell a first connection from a server switch. Whether the player is still on another server can.
        boolean stillOnAnotherServer = event.getPlayer().getCurrentServer()
                .map(current -> !current.getServer().equals(event.getServer()))
                .orElse(false);

        // Every case disconnects. Set it as the event's result (don't call player.disconnect() here): Velocity acts
        // on the result after the event, so a direct disconnect would still be followed by the old result.
        event.setResult(KickedFromServerEvent.DisconnectPlayer.create(reason));

        if (event.kickedDuringServerConnect() && stillOnAnotherServer) {
            // A portal hop failed (target offline, or its pre-login refused them). The source server already saved
            // and released them, so disconnecting is safe: their quit is skipped and the next login restores the save.
            logger.info("{} could not join {}; disconnecting them", event.getPlayer().getUsername(), server);
        } else {
            // They lost the server they were playing on (shutdown/crash), or their first server is down at login.
            logger.info("{} was kicked from {}; disconnecting instead of moving them", event.getPlayer().getUsername(), server);
        }
    }
}
