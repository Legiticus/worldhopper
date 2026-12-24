package dawnwalker.dev.worldhopper.proxy;

import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.google.inject.Inject;
import dawnwalker.dev.worldhopper.utilities.ProxyDatabase;
import org.slf4j.Logger;

import java.nio.file.Path;

@Plugin(
        id = "worldhopper-proxy",
        name = "WorldHopper Proxy",
        version = "1.0-SNAPSHOT",
        authors = {"Legiticus Smith"}
)
public final class WorldHopperProxy {
    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory; // proxy/run/plugins/worldhopper-proxy
    private final ProxyDatabase database;

    @Inject
    public WorldHopperProxy(ProxyServer server, Logger logger, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
        this.database = new ProxyDatabase(this.logger);
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {

        logger.info("Enabling WorldHopper Plugin...");

        logger.info("Unregistering commands...");
        CommandManager commands = server.getCommandManager();
        commands.unregister("server");
        commands.unregister("send");

        logger.info("Pulling database properties...");
        database.init();

        logger.info("Connecting to database...");
        database.connectToDatabase();

        logger.info("Registering kick handler...");
        server.getEventManager().register(this, new ServerKickHandler(logger));

    }

    @Subscribe
    public EventTask onChooseInitialServer(PlayerChooseInitialServerEvent event) {
        return EventTask.async(() -> {
            String target = database.getPlayerServerName(event.getPlayer().getUniqueId());
            if (target == null) {
                return; // new player (or database unavailable): keep Velocity's choice from 'try'
            }
            server.getServer(target).ifPresent(event::setInitialServer);
        });
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        database.close();
    }


}
