package com.winterplugin;

import io.netty.buffer.Unpooled;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket.ChunkBiomeData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.LevelChunk;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.craftbukkit.v1_20_R1.CraftWorld;
import org.bukkit.craftbukkit.v1_20_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Client menentukan hujan/salju dari biome. Kelas ini hanya mengubah biome
 * yang DILIHAT client; biome asli di world tidak disentuh.
 */
final class BiomeSender {

    /** Kirim ulang biome semua chunk di sekitar player (salju atau asli). */
    static void refresh(Player player, boolean snowy) {
        World world = player.getWorld();
        if (!WinterPlugin.isOverworld(world)) return;

        ServerLevel level = ((CraftWorld) world).getHandle();
        int radius = Math.min(player.getClientViewDistance(), world.getViewDistance());
        int centerX = player.getLocation().getBlockX() >> 4;
        int centerZ = player.getLocation().getBlockZ() >> 4;

        List<ChunkBiomeData> data = new ArrayList<>();
        for (int x = centerX - radius; x <= centerX + radius; x++) {
            for (int z = centerZ - radius; z <= centerZ + radius; z++) {
                if (!world.isChunkLoaded(x, z)) continue;
                LevelChunk chunk = level.getChunk(x, z);
                data.add(snowy ? fakeSnowy(level, chunk) : new ChunkBiomeData(chunk));
            }
        }
        send(player, data);
    }

    /** Dipakai tepat setelah server mengirim satu chunk ke player. */
    static void sendSnowy(Player player, Chunk chunk) {
        ServerLevel level = ((CraftWorld) chunk.getWorld()).getHandle();
        send(player, List.of(fakeSnowy(level, level.getChunk(chunk.getX(), chunk.getZ()))));
    }

    private static ChunkBiomeData fakeSnowy(ServerLevel level, LevelChunk chunk) {
        Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        int biomeId = registry.getId(registry.getOrThrow(Biomes.SNOWY_PLAINS));

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            buf.writeByte(0);          // 0 bit: satu biome untuk seluruh section
            buf.writeVarInt(biomeId);
            buf.writeVarInt(0);        // tanpa data array
        }
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return new ChunkBiomeData(chunk.getPos(), bytes);
    }

    private static void send(Player player, List<ChunkBiomeData> data) {
        if (data.isEmpty()) return;
        ((CraftPlayer) player).getHandle().connection.send(new ClientboundChunksBiomesPacket(data));
    }

    private BiomeSender() {
    }
}
