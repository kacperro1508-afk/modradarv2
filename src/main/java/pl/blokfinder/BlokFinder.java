package pl.blokfinder;

import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class BlokFinder implements ClientModInitializer {
    private final Set<String> wybrane = new TreeSet<>();
    private final Path plik = FabricLoader.getInstance().getConfigDir().resolve("blokfinder.txt");

    @Override
    public void onInitializeClient() {
        try {
            if (Files.exists(plik)) wybrane.addAll(Files.readAllLines(plik));
        } catch (IOException e) {
            System.err.println("BlokFinder: " + e.getMessage());
        }
        ClientCommandRegistrationCallback.EVENT.register((d, access) -> d.register(literal("bloki")
            .then(literal("dodaj").then(argument("blok", IdentifierArgumentType.identifier())
                .suggests((c, b) -> CommandSource.suggestIdentifiers(Registries.BLOCK.getIds(), b))
                .executes(c -> zmien(c, true))))
            .then(literal("usun").then(argument("blok", IdentifierArgumentType.identifier())
                .suggests((c, b) -> CommandSource.suggestMatching(wybrane, b))
                .executes(c -> zmien(c, false))))
            .then(literal("lista").executes(c -> {
                c.getSource().sendFeedback(Text.literal("Wybrane: " + String.join(", ", wybrane)));
                return 1;
            }))
            .then(literal("szukaj").executes(this::szukaj))));
    }

    private int zmien(CommandContext<FabricClientCommandSource> c, boolean dodaj) {
        Identifier id = c.getArgument("blok", Identifier.class);
        if (dodaj && !Registries.BLOCK.containsId(id)) {
            c.getSource().sendError(Text.literal("Nie ma bloku: " + id));
            return 0;
        }
        if (dodaj) wybrane.add(id.toString());
        else wybrane.remove(id.toString());
        try {
            Files.write(plik, wybrane);
        } catch (IOException e) {
            c.getSource().sendError(Text.literal("Nie udało się zapisać konfiguracji"));
        }
        c.getSource().sendFeedback(Text.literal((dodaj ? "Dodano " : "Usunięto ") + id));
        return 1;
    }

    private int szukaj(CommandContext<FabricClientCommandSource> c) {
        var src = c.getSource();
        var world = src.getWorld();
        BlockPos ja = src.getPlayer().getBlockPos();
        Set<Block> cele = new HashSet<>();
        for (String s : wybrane) {
            Identifier id = Identifier.tryParse(s);
            if (id != null && Registries.BLOCK.containsId(id)) cele.add(Registries.BLOCK.get(id));
        }
        if (cele.isEmpty()) {
            src.sendError(Text.literal("Najpierw: /bloki dodaj <blok>"));
            return 0;
        }
        List<BlockPos> wyniki = new ArrayList<>();
        int r = src.getClient().options.getViewDistance().getValue();
        for (int cx = (ja.getX() >> 4) - r; cx <= (ja.getX() >> 4) + r; cx++) {
            for (int cz = (ja.getZ() >> 4) - r; cz <= (ja.getZ() >> 4) + r; cz++) {
                Chunk chunk = world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                ChunkSection[] sekcje = chunk.getSectionArray();
                for (int i = 0; i < sekcje.length; i++) {
                    if (!sekcje[i].hasAny(st -> cele.contains(st.getBlock()))) continue;
                    for (int x = 0; x < 16; x++)
                        for (int y = 0; y < 16; y++)
                            for (int z = 0; z < 16; z++)
                                if (cele.contains(sekcje[i].getBlockState(x, y, z).getBlock()))
                                    wyniki.add(new BlockPos(cx * 16 + x, world.getBottomY() + i * 16 + y, cz * 16 + z));
                }
            }
        }
        wyniki.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(ja)));
        src.sendFeedback(Text.literal("Znaleziono: " + wyniki.size() + " (pokazuję maks. 10 najbliższych)"));
        for (BlockPos p : wyniki.subList(0, Math.min(10, wyniki.size()))) {
            String nazwa = world.getBlockState(p).getBlock().getName().getString();
            src.sendFeedback(Text.literal(nazwa + ": X " + p.getX() + "  Y " + p.getY() + "  Z " + p.getZ()));
        }
        return 1;
    }
}
