package dawnwalker.dev.worldhopper.utilities;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public class TransferUtilities {

    public static void transferPlayer(JavaPlugin plugin, Player player, String transferWorld) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Connect");
        out.writeUTF(transferWorld);
        player.sendPluginMessage(plugin, "BungeeCord", out.toByteArray());
    }

    public static void clearPlayer(Player player) {
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);
        player.getInventory().clear();
    }

}
