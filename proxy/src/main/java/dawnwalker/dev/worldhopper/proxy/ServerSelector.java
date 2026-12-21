package dawnwalker.dev.worldhopper.proxy;

import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import dawnwalker.dev.worldhopper.utilities.ProxyDatabase;

public class ServerSelector {

    private ProxyDatabase database;

    public ServerSelector(ProxyDatabase database) {
        this.database = database;
    }


}
