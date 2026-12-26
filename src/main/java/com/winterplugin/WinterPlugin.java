package com.winterplugin;

import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Locale;

public final class WinterPlugin extends JavaPlugin implements Listener {

    private boolean winter;
    private boolean infinite;
    private SnowLayers snowLayers;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true); // tambah opsi baru ke config lama
        saveConfig();
        winter = getConfig().getBoolean("winter");
        infinite = getConfig().getBoolean("infinite");
        getServer().getPluginManager().registerEvents(this, this);
        snowLayers = new SnowLayers(this);
        getServer().getPluginManager().registerEvents(snowLayers, this);
        getServer().getScheduler().runTaskTimer(this, snowLayers::accumulate, 5L, 5L);
        getServer().getScheduler().runTaskTimer(this, snowLayers::meltTick, 1L, 1L);
        if (!winter) snowLayers.queueMelt();
        if (winter) refreshPlayers(true);
        // Jaga cuaca tiap 5 detik (termasuk world yang baru di-load)
        getServer().getScheduler().runTaskTimer(this, this::enforceWeather, 1L, 100L);
    }

    @Override
    public void onDisable() {
        if (winter) refreshPlayers(false);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (String.join(" ", args).toLowerCase(Locale.ROOT)) {
            case "on" -> {
                winter = true;
                enforceWeather();
                refreshPlayers(true);
                reply(sender, "Winter aktif: hujan sekarang turun sebagai salju.", NamedTextColor.AQUA);
            }
            case "off" -> {
                stopInfinite();
                winter = false;
                refreshPlayers(false);
                snowLayers.queueMelt();
                reply(sender, "Winter mati: cuaca normal, salju di tanah mencair.", NamedTextColor.YELLOW);
            }
            case "infinite on" -> {
                infinite = true;
                enforceWeather();
                if (winter) {
                    reply(sender, "Salju turun tanpa henti.", NamedTextColor.AQUA);
                } else {
                    reply(sender, "Winter belum aktif, jadi yang turun hujan biasa. Ketik /winter on.", NamedTextColor.YELLOW);
                }
            }
            case "infinite off" -> {
                stopInfinite();
                reply(sender, "Mode infinite mati.", NamedTextColor.YELLOW);
            }
            default -> {
                return false;
            }
        }
        getConfig().set("winter", winter);
        getConfig().set("infinite", infinite);
        saveConfig();
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("on", "off", "infinite");
        if (args.length == 2 && args[0].equalsIgnoreCase("infinite")) return List.of("on", "off");
        return List.of();
    }

    // Setiap chunk yang baru dikirim ke player langsung dibuat "bersalju"
    @EventHandler
    public void onChunkSent(PlayerChunkLoadEvent event) {
        if (winter && isOverworld(event.getWorld())) {
            BiomeSender.sendSnowy(event.getPlayer(), event.getChunk());
        }
    }

    // Mode infinite: hujan tidak boleh berhenti (tidur, /weather clear, dll.)
    @EventHandler
    public void onWeatherChange(WeatherChangeEvent event) {
        if (infinite && isOverworld(event.getWorld()) && !event.toWeatherState()) {
            event.setCancelled(true);
        }
    }

    // Mode winter: tidak ada petir
    @EventHandler
    public void onThunderChange(ThunderChangeEvent event) {
        if (winter && isOverworld(event.getWorld()) && event.toThunderState()) {
            event.setCancelled(true);
        }
    }

    boolean isWinter() {
        return winter;
    }

    static boolean isOverworld(World world) {
        return world.getEnvironment() == World.Environment.NORMAL;
    }

    private void enforceWeather() {
        for (World world : getServer().getWorlds()) {
            if (!isOverworld(world)) continue;
            if (winter && world.isThundering()) world.setThundering(false);
            if (infinite) {
                world.setClearWeatherDuration(0);
                if (!world.hasStorm()) world.setStorm(true);
                world.setWeatherDuration(Integer.MAX_VALUE);
            }
        }
    }

    private void stopInfinite() {
        if (!infinite) return;
        infinite = false; // harus sebelum setStorm, kalau tidak diblokir listener
        for (World world : getServer().getWorlds()) {
            if (isOverworld(world)) world.setStorm(false);
        }
    }

    private void refreshPlayers(boolean snowy) {
        for (Player player : getServer().getOnlinePlayers()) {
            BiomeSender.refresh(player, snowy);
        }
    }

    private void reply(CommandSender sender, String text, NamedTextColor color) {
        sender.sendMessage(Component.text(text, color));
    }
}
