package com.minerbot;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.*;

public class MinerCommand {

    static class Cfg {
        BlockPos craft, a, b;
        Set<Block> ores = new LinkedHashSet<>();
        int trip = 27, fortune = 3;
    }

    private static final Map<UUID, Cfg> CFG = new HashMap<>();
    private static final Map<String, Block[]> ORES = new LinkedHashMap<>();

    private static void ore(String name, Block... b) { ORES.put(name, b); }
    private static void alias(String alias, String name) { ORES.put(alias, ORES.get(name)); }

    static {
        ore("diamond", Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE);
        ore("emerald", Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
        ore("iron", Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE);
        ore("gold", Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE);
        ore("copper", Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE);
        ore("coal", Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE);
        ore("lapis", Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE);
        ore("redstone", Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE);
        ore("quartz", Blocks.NETHER_QUARTZ_ORE);
        alias("olmos", "diamond"); alias("zumrad", "emerald"); alias("temir", "iron");
        alias("oltin", "gold"); alias("mis", "copper"); alias("komir", "coal"); alias("lazurit", "lapis");
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("miner")
                .then(Commands.literal("craft")
                        .executes(MinerCommand::craftLook)
                        .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(MinerCommand::craftPos)))
                .then(Commands.literal("mine")
                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                .then(Commands.argument("to", BlockPosArgument.blockPos()).executes(MinerCommand::mine))))
                .then(Commands.literal("ores")
                        .then(Commands.argument("names", StringArgumentType.greedyString()).executes(MinerCommand::ores)))
                .then(Commands.literal("trip")
                        .then(Commands.argument("count", IntegerArgumentType.integer(9, 2000)).executes(MinerCommand::trip)))
                .then(Commands.literal("fortune")
                        .then(Commands.argument("level", IntegerArgumentType.integer(0, 3)).executes(MinerCommand::fortune)))
                .then(Commands.literal("start").executes(MinerCommand::start))
                .then(Commands.literal("stop").executes(MinerCommand::stop))
                .then(Commands.literal("status").executes(MinerCommand::status)));
    }

    private static Cfg cfg(ServerPlayer p) { return CFG.computeIfAbsent(p.getUUID(), k -> new Cfg()); }

    private static int ok(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendFailure(Component.literal(msg));
        return 0;
    }

    private static int setCraft(CommandContext<CommandSourceStack> c, ServerPlayer p, BlockPos pos) {
        if (!p.serverLevel().getBlockState(pos).is(Blocks.CRAFTING_TABLE))
            return fail(c, "Bu joyda crafting table yo'q: " + pos.toShortString());
        cfg(p).craft = pos.immutable();
        return ok(c, "Crafting table belgilandi: " + pos.toShortString());
    }

    private static int craftLook(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        HitResult hr = p.pick(6.0D, 0.0F, false);
        if (hr.getType() != HitResult.Type.BLOCK) return fail(c, "Crafting tablega qarab turing yoki koordinata yozing.");
        return setCraft(c, p, ((BlockHitResult) hr).getBlockPos());
    }

    private static int craftPos(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        return setCraft(c, p, BlockPosArgument.getBlockPos(c, "pos"));
    }

    private static int mine(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        BlockPos a = BlockPosArgument.getBlockPos(c, "from");
        BlockPos b = BlockPosArgument.getBlockPos(c, "to");
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        long vol = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1);
        if (vol > 3_000_000L) return fail(c, "Hudud juda katta (" + vol + " blok). Eng ko'pi 3 000 000.");
        Cfg cfg = cfg(p);
        cfg.a = min;
        cfg.b = max;
        return ok(c, "Mine hududi: " + min.toShortString() + " -> " + max.toShortString() + " (" + vol + " blok)");
    }

    private static int ores(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Set<Block> set = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        for (String n : StringArgumentType.getString(c, "names").toLowerCase().split("[,\\s]+")) {
            if (n.isEmpty()) continue;
            if (n.equals("all") || n.equals("hammasi")) {
                for (Block[] arr : ORES.values()) set.addAll(Arrays.asList(arr));
            } else if (ORES.containsKey(n)) {
                set.addAll(Arrays.asList(ORES.get(n)));
            } else unknown.add(n);
        }
        if (!unknown.isEmpty())
            return fail(c, "Noma'lum ruda: " + unknown + ". Mavjud: " + String.join(", ", ORES.keySet()) + ", all");
        if (set.isEmpty()) return fail(c, "Kamida bitta ruda yozing.");
        cfg(p).ores = set;
        return ok(c, "Qaziladigan rudalar tanlandi (" + set.size() + " ta blok turi).");
    }

    private static int trip(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        int n = IntegerArgumentType.getInteger(c, "count");
        cfg(p).trip = n;
        return ok(c, "Bot " + n + " ta ruda yig'ilganda crafting tablega boradi.");
    }

    private static int fortune(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        int n = IntegerArgumentType.getInteger(c, "level");
        cfg(p).fortune = n;
        return ok(c, "Fortune: " + n);
    }

    private static List<? extends MinerEntity> botsOf(ServerLevel sl, UUID owner) {
        return sl.getEntities(EntityTypeTest.forClass(MinerEntity.class), m -> owner.equals(m.getOwnerId()));
    }

    private static int start(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Cfg cfg = cfg(p);
        if (cfg.craft == null) return fail(c, "Avval: /miner craft");
        if (cfg.a == null) return fail(c, "Avval: /miner mine <x1 y1 z1> <x2 y2 z2>");
        if (cfg.ores.isEmpty()) return fail(c, "Avval: /miner ores diamond emerald ...");
        ServerLevel sl = p.serverLevel();
        for (MinerEntity m : botsOf(sl, p.getUUID())) { m.dropAll(); m.discard(); }
        MinerEntity bot = MinerMod.MINER.create(sl);
        if (bot == null) return fail(c, "Bot yaratib bo'lmadi.");
        bot.configure(p.getUUID(), cfg.craft, cfg.a, cfg.b, cfg.ores, cfg.trip, cfg.fortune);
        bot.begin(sl);
        sl.addFreshEntity(bot);
        return ok(c, "Bot ishga tushdi! Uni o'ng tugma bilan bosib, yig'ilgan narsalarni olishingiz mumkin.");
    }

    private static int stop(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        int n = 0;
        for (MinerEntity m : botsOf(p.serverLevel(), p.getUUID())) { m.dropAll(); m.discard(); n++; }
        return ok(c, n == 0 ? "Faol bot topilmadi." : "Bot to'xtatildi, narsalari tushirildi.");
    }

    private static int status(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        List<? extends MinerEntity> bots = botsOf(p.serverLevel(), p.getUUID());
        if (bots.isEmpty()) return ok(c, "Faol bot yo'q.");
        for (MinerEntity m : bots) ok(c, m.statusLine());
        return 1;
    }
}
