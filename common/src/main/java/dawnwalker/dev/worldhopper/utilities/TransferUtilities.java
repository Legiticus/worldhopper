package dawnwalker.dev.worldhopper.utilities;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import org.bukkit.Bukkit;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;

import java.util.Iterator;

public class TransferUtilities {

    public static void transferPlayer(JavaPlugin plugin, Player player, String transferWorld) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Connect");
        out.writeUTF(transferWorld);
        player.sendPluginMessage(plugin, "BungeeCord", out.toByteArray());
    }

    public static void clearPlayer(Player player) {

        // Inventory
        player.getInventory().clear();

        // Health and Absorption
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);

        // Hunger, Saturation, Exhaustion
        player.setFoodLevel(20);
        player.setSaturation(5.0f);
        player.setExhaustion(5.0f);

        // Experience
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);

    }

    public static void clearPlayerEffects(Player player) {

        // Potion Effects
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }

        // Fire, Freezing, Air & Fall Distance
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setRemainingAir(player.getMaximumAir());
        player.setFallDistance(0.0f);

    }

    public static void totalPlayerReset(Player player) {

        // Inventory
        player.getInventory().clear();

        // Health and Absorption
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);

        // Hunger, Saturation, Exhaustion
        player.setFoodLevel(20);
        player.setSaturation(5.0f);
        player.setExhaustion(5.0f);

        // Experience
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);

        // Potion Effects
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }

        // Fire, Freezing, Air & Fall Distance
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setRemainingAir(player.getMaximumAir());
        player.setFallDistance(0.0f);

        // Advancements
        Iterator<Advancement> iterator = Bukkit.getServer().advancementIterator();
        while(iterator.hasNext()) {
            Advancement adv = iterator.next();
            AdvancementProgress prog = player.getAdvancementProgress(adv);
            for (String criteria : prog.getAwardedCriteria()) {
                prog.revokeCriteria(criteria);
            }
        }

    }

}
