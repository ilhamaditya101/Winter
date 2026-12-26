package com.winterplugin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Snowable;
import org.bukkit.block.data.type.Snow;
import org.bukkit.craftbukkit.v1_20_R1.CraftWorld;
import org.bukkit.entity.Boat;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Menumpuk salju dan membekukan air saat winter, lalu mencairkannya saat winter
 * dimatikan. Posisi buatan plugin disimpan di data chunk, jadi yang asli aman.
 */
public final class SnowLayers implements Listener {

    private final WinterPlugin plugin;
    private final NamespacedKey snowKey;
    private final NamespacedKey iceKey;
    private final Queue<Chunk> meltQueue = new ArrayDeque<>();

    SnowLayers(WinterPlugin plugin) {
        this.plugin = plugin;
        this.snowKey = new NamespacedKey(plugin, "snow");
        this.iceKey = new NamespacedKey(plugin, "ice");
    }

    /** Tiap 5 tick: coba titik acak pada chunk sekitar player. */
    void accumulate() {
        if (!plugin.isWinter()) return;
        int radius = plugin.getConfig().getInt("snow.radius", 6);
        int speed = plugin.getConfig().getInt("snow.speed", 1);
        int maxLayers = Math.max(1, Math.min(8, plugin.getConfig().getInt("snow.max-layers", 1)));
        boolean freeze = plugin.getConfig().getBoolean("snow.freeze-water", true);
        ThreadLocalRandom random = ThreadLocalRandom.current();

        for (World world : Bukkit.getWorlds()) {
            if (!WinterPlugin.isOverworld(world) || !world.hasStorm()) continue;
            ServerLevel level = ((CraftWorld) world).getHandle();
            Set<Long> done = new HashSet<>(); // supaya player berdekatan tidak dobel
            for (Player player : world.getPlayers()) {
                int centerX = player.getLocation().getBlockX() >> 4;
                int centerZ = player.getLocation().getBlockZ() >> 4;
                for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
                    for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                        if (!done.add(((long) cx << 32) | (cz & 0xffffffffL))) continue;
                        if (!world.isChunkLoaded(cx, cz)) continue;
                        for (int i = 0; i < speed; i++) {
                            int x = (cx << 4) + random.nextInt(16);
                            int z = (cz << 4) + random.nextInt(16);
                            tryPlace(level, x, z, maxLayers, freeze);
                        }
                    }
                }
            }
        }
    }

    private void tryPlace(ServerLevel level, int x, int z, int maxLayers, boolean freezeWater) {
        // Aturannya seperti vanilla, hanya tanpa syarat biome dingin
        BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
        BlockState below = level.getBlockState(pos.below());
        if (freezeWater && below.is(Blocks.WATER) && below.getFluidState().isSource()) {
            tryFreeze(level, pos.below());
            return;
        }
        if (below.is(Blocks.SNOW)) pos = pos.below();
        if (level.getBrightness(LightLayer.BLOCK, pos) >= 10) return; // dekat obor dll.

        BlockState current = level.getBlockState(pos);
        if (!current.isAir() && !current.is(Blocks.SNOW)) return;
        int layers = current.is(Blocks.SNOW) ? current.getValue(SnowLayerBlock.LAYERS) : 0;
        if (layers >= maxLayers || !Blocks.SNOW.defaultBlockState().canSurvive(level, pos)) return;

        Block block = level.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
        if (layers > 0 && !isTracked(block, snowKey)) return; // salju asli jangan diubah

        Snow snow = (Snow) Material.SNOW.createBlockData();
        snow.setLayers(layers + 1);
        if (!form(block, snow)) return;
        setSnowy(block.getRelative(BlockFace.DOWN), true);
        remember(block, snowKey);
    }

    private void tryFreeze(ServerLevel level, BlockPos pos) {
        if (level.getBrightness(LightLayer.BLOCK, pos) >= 10) return; // dekat obor tidak beku
        Block block = level.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
        // jangan bekukan air yang sedang ditempati pemain, mob, atau perahu
        boolean occupied = !block.getWorld().getNearbyEntities(BoundingBox.of(block),
                e -> e instanceof LivingEntity || e instanceof Boat).isEmpty();
        if (!occupied && form(block, Material.ICE.createBlockData())) remember(block, iceKey);
    }

    /** Pasang block lewat BlockFormEvent supaya bisa dicegah plugin proteksi. */
    private boolean form(Block block, BlockData data) {
        org.bukkit.block.BlockState newState = block.getState();
        newState.setBlockData(data);
        BlockFormEvent event = new BlockFormEvent(block, newState);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return false;
        // false = tanpa physics, supaya block custom di sekitarnya tidak ter-update
        block.setBlockData(data, false);
        return true;
    }

    /** Antrekan semua chunk ter-load yang punya salju atau es buatan plugin. */
    void queueMelt() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                if (hasFrozen(chunk)) meltQueue.add(chunk);
            }
        }
    }

    /** Cairkan bertahap (4 chunk per tick) supaya tidak lag. */
    void meltTick() {
        if (plugin.isWinter()) {
            meltQueue.clear();
            return;
        }
        for (int i = 0; i < 4 && !meltQueue.isEmpty(); i++) {
            Chunk chunk = meltQueue.poll();
            if (chunk.isLoaded()) melt(chunk);
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        if (!plugin.isWinter() && hasFrozen(event.getChunk())) meltQueue.add(event.getChunk());
    }

    private void melt(Chunk chunk) {
        for (int packed : read(chunk, snowKey)) {
            Block block = unpack(chunk, packed);
            if (block.getType() != Material.SNOW) continue; // sudah diambil atau diganti player
            block.setType(Material.AIR, false);
            setSnowy(block.getRelative(BlockFace.DOWN), false);
        }
        for (int packed : read(chunk, iceKey)) {
            Block block = unpack(chunk, packed);
            if (block.getType() == Material.ICE) block.setType(Material.WATER); // air mengalir lagi
        }
        chunk.getPersistentDataContainer().remove(snowKey);
        chunk.getPersistentDataContainer().remove(iceKey);
    }

    private boolean hasFrozen(Chunk chunk) {
        PersistentDataContainer data = chunk.getPersistentDataContainer();
        return data.has(snowKey, PersistentDataType.INTEGER_ARRAY)
                || data.has(iceKey, PersistentDataType.INTEGER_ARRAY);
    }

    private static int[] read(Chunk chunk, NamespacedKey key) {
        return chunk.getPersistentDataContainer()
                .getOrDefault(key, PersistentDataType.INTEGER_ARRAY, new int[0]);
    }

    private static boolean isTracked(Block block, NamespacedKey key) {
        int packed = pack(block);
        return Arrays.stream(read(block.getChunk(), key)).anyMatch(p -> p == packed);
    }

    private static void remember(Block block, NamespacedKey key) {
        if (isTracked(block, key)) return;
        int[] old = read(block.getChunk(), key);
        int[] updated = Arrays.copyOf(old, old.length + 1);
        updated[old.length] = pack(block);
        block.getChunk().getPersistentDataContainer().set(key, PersistentDataType.INTEGER_ARRAY, updated);
    }

    private static int pack(Block block) {
        return (block.getX() & 15) | ((block.getZ() & 15) << 4)
                | ((block.getY() - block.getWorld().getMinHeight()) << 8);
    }

    private static Block unpack(Chunk chunk, int packed) {
        int y = (packed >> 8) + chunk.getWorld().getMinHeight();
        return chunk.getBlock(packed & 15, y, (packed >> 4) & 15);
    }

    // Tekstur sisi rumput/podzol ikut bersalju
    private static void setSnowy(Block block, boolean snowy) {
        if (block.getBlockData() instanceof Snowable data) {
            data.setSnowy(snowy);
            block.setBlockData(data, false);
        }
    }
}
