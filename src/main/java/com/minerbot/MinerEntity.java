package com.minerbot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Miner bot. Ishlash tartibi:
 *  MINING   -> eng yaqin tanlangan rudaga qarab tunnel qazadi (vertikal harakatda narvon qo'yadi)
 *  TO_HOME  -> o'zi qazgan yo'l bo'ylab crafting table yoniga qaytadi
 *  CRAFTING -> rudalarni blokka aylantiradi, yonidagi sandiqqa (bo'lsa) soladi
 *  TO_MINE  -> o'sha yo'l bilan mine'ga qaytadi
 */
public class MinerEntity extends PathfinderMob {

    public enum Phase { IDLE, MINING, TO_HOME, CRAFTING, TO_MINE, DONE }

    private record Rec(Item out, int need) {}

    private static final Map<Item, Rec> RECIPES = new LinkedHashMap<>();
    static {
        RECIPES.put(Items.DIAMOND, new Rec(Items.DIAMOND_BLOCK, 9));
        RECIPES.put(Items.EMERALD, new Rec(Items.EMERALD_BLOCK, 9));
        RECIPES.put(Items.RAW_IRON, new Rec(Items.RAW_IRON_BLOCK, 9));
        RECIPES.put(Items.RAW_GOLD, new Rec(Items.RAW_GOLD_BLOCK, 9));
        RECIPES.put(Items.RAW_COPPER, new Rec(Items.RAW_COPPER_BLOCK, 9));
        RECIPES.put(Items.COAL, new Rec(Items.COAL_BLOCK, 9));
        RECIPES.put(Items.LAPIS_LAZULI, new Rec(Items.LAPIS_BLOCK, 9));
        RECIPES.put(Items.REDSTONE, new Rec(Items.REDSTONE_BLOCK, 9));
        RECIPES.put(Items.QUARTZ, new Rec(Items.QUARTZ_BLOCK, 4));
    }

    private static final int MOVE_DELAY = 3, BREAK_DELAY = 6, CRAFT_DELAY = 30;

    private UUID owner;
    private BlockPos craftPos = BlockPos.ZERO, minPos = BlockPos.ZERO, maxPos = BlockPos.ZERO;
    private final Set<Block> ores = new HashSet<>();
    private int tripThreshold = 27, fortune = 3;

    private Phase phase = Phase.IDLE;
    private boolean finishing;
    private final SimpleContainer inv = new SimpleContainer(54);
    private final List<BlockPos> trail = new ArrayList<>();
    private int transitIdx;
    private final Set<BlockPos> candidates = new HashSet<>();
    private boolean scanned;
    private BlockPos goal;
    private int cooldown;
    private boolean blocked;

    public MinerEntity(EntityType<? extends MinerEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        setPersistenceRequired();
        setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_PICKAXE));
        setCustomName(Component.literal("Miner Bot"));
        setCustomNameVisible(true);
    }

    // ---------------------------------------------------------------- public API

    public UUID getOwnerId() { return owner; }

    public void configure(UUID owner, BlockPos craft, BlockPos min, BlockPos max, Set<Block> ores, int trip, int fortune) {
        this.owner = owner;
        this.craftPos = craft;
        this.minPos = min;
        this.maxPos = max;
        this.ores.clear();
        this.ores.addAll(ores);
        this.tripThreshold = trip;
        this.fortune = fortune;
    }

    public void begin(ServerLevel sl) {
        BlockPos home = findHome(sl);
        trail.clear();
        trail.add(home);
        transitIdx = 0;
        scanned = false;
        goal = null;
        finishing = false;
        blocked = false;
        moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0.0F, 0.0F);
        phase = Phase.MINING;
        cooldown = 10;
    }

    public String statusLine() {
        return "[Miner] holat: " + phase + ", ruda: " + craftableRaw() + "/" + tripThreshold
                + ", qolgan ruda: " + (scanned ? candidates.size() : "?") + ", yo'l: " + trail.size() + " blok";
    }

    public void dropAll() {
        if (level().isClientSide) return;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) spawnAtLocation(s);
            inv.setItem(i, ItemStack.EMPTY);
        }
    }

    // ---------------------------------------------------------------- misc overrides

    @Override public boolean isPushable() { return false; }
    @Override public boolean isPushedByFluid() { return false; }
    @Override public boolean removeWhenFarAway(double d) { return false; }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (owner != null && !owner.equals(player.getUUID())) return InteractionResult.PASS;
        int given = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            given += s.getCount();
            if (!player.getInventory().add(s)) player.drop(s, false);
            inv.setItem(i, ItemStack.EMPTY);
        }
        player.sendSystemMessage(Component.literal("[Miner] " + given + " ta narsa berildi. " + statusLine()));
        return InteractionResult.SUCCESS;
    }

    // ---------------------------------------------------------------- main loop

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || !(level() instanceof ServerLevel sl)) return;
        setDeltaMovement(Vec3.ZERO);
        if (phase == Phase.IDLE || phase == Phase.DONE) return;
        if (cooldown > 0) { cooldown--; return; }
        switch (phase) {
            case MINING -> doMining(sl);
            case TO_HOME -> doTransit(sl, -1);
            case CRAFTING -> doCrafting(sl);
            case TO_MINE -> doTransit(sl, +1);
            default -> { }
        }
    }

    // ---------------------------------------------------------------- mining

    private void doMining(ServerLevel sl) {
        if (craftableRaw() >= tripThreshold) { beginTrip(sl, false); return; }

        if (goal == null || !ores.contains(sl.getBlockState(goal).getBlock())) goal = nextTarget(sl);
        if (goal == null) { beginTrip(sl, true); return; }

        BlockPos cur = blockPosition();
        BlockPos next = nextStep(cur, goal);
        if (next == null) { goal = null; return; }

        if (!ensureClear(sl, next)) {
            if (blocked) { candidates.remove(goal); goal = null; blocked = false; }
            return;
        }
        stepInto(sl, cur, next);
        cooldown = MOVE_DELAY;
    }

    /** Avval vertikal (narvon bilan), keyin X, keyin Z. */
    private static BlockPos nextStep(BlockPos cur, BlockPos g) {
        int dx = g.getX() - cur.getX(), dy = g.getY() - cur.getY(), dz = g.getZ() - cur.getZ();
        if (dy != 0) return cur.offset(0, Integer.signum(dy), 0);
        if (dx != 0) return cur.offset(Integer.signum(dx), 0, 0);
        if (dz != 0) return cur.offset(0, 0, Integer.signum(dz));
        return null;
    }

    private void stepInto(ServerLevel sl, BlockPos from, BlockPos to) {
        if (from.getX() == to.getX() && from.getZ() == to.getZ()) {
            Direction pref = null;
            BlockState fs = sl.getBlockState(from);
            if (fs.is(Blocks.LADDER)) pref = fs.getValue(LadderBlock.FACING);
            placeLadder(sl, from, pref);
            fs = sl.getBlockState(from);
            if (fs.is(Blocks.LADDER)) pref = fs.getValue(LadderBlock.FACING);
            placeLadder(sl, to, pref);
        }
        hop(to);
        int j = trail.lastIndexOf(to);
        if (j >= 0) { while (trail.size() > j + 1) trail.remove(trail.size() - 1); }
        else trail.add(to);
    }

    private void placeLadder(ServerLevel sl, BlockPos cell, Direction pref) {
        BlockState cs = sl.getBlockState(cell);
        if (cs.is(Blocks.LADDER)) return;
        if (!cs.getCollisionShape(sl, cell).isEmpty()) return;
        List<Direction> order = new ArrayList<>();
        if (pref != null) order.add(pref);
        for (Direction d : Direction.Plane.HORIZONTAL) if (d != pref) order.add(d);
        for (Direction d : order) {
            BlockState ls = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, d);
            if (ls.canSurvive(sl, cell)) { sl.setBlock(cell, ls, 3); return; }
        }
    }

    private void hop(BlockPos to) {
        double dx = to.getX() + 0.5 - getX(), dz = to.getZ() + 0.5 - getZ();
        float yaw = getYRot();
        if (dx * dx + dz * dz > 1.0E-4) yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, yaw, 0.0F);
        yBodyRot = yaw;
        setYHeadRot(yaw);
    }

    /** Ikki blokli (oyoq + bosh) bo'sh joyni ta'minlaydi. Bitta blok sindirsa false qaytaradi. */
    private boolean ensureClear(ServerLevel sl, BlockPos pos) {
        for (int i = 0; i < 2; i++) {
            BlockPos p = i == 0 ? pos : pos.above();
            BlockState s = sl.getBlockState(p);
            if (s.getCollisionShape(sl, p).isEmpty()) continue;
            if (!canBreak(sl, p, s)) { blocked = true; return false; }
            breakBlock(sl, p, s);
            cooldown = BREAK_DELAY;
            return false;
        }
        return true;
    }

    private boolean canBreak(ServerLevel sl, BlockPos p, BlockState s) {
        return !p.equals(craftPos) && s.getDestroySpeed(sl, p) >= 0 && !s.hasBlockEntity() && !sl.isOutsideBuildHeight(p);
    }

    private void breakBlock(ServerLevel sl, BlockPos p, BlockState s) {
        swing(InteractionHand.MAIN_HAND);
        if (ores.contains(s.getBlock())) {
            ItemStack tool = new ItemStack(Items.NETHERITE_PICKAXE);
            if (fortune > 0) tool.enchant(Enchantments.BLOCK_FORTUNE, fortune);
            for (ItemStack d : Block.getDrops(s, sl, p, sl.getBlockEntity(p), this, tool)) inv.addItem(d);
        }
        sl.destroyBlock(p, false, this);
    }

    private BlockPos nextTarget(ServerLevel sl) {
        if (!scanned) scan(sl);
        BlockPos me = blockPosition(), best = null;
        double bd = Double.MAX_VALUE;
        Iterator<BlockPos> it = candidates.iterator();
        while (it.hasNext()) {
            BlockPos p = it.next();
            if (!ores.contains(sl.getBlockState(p).getBlock())) { it.remove(); continue; }
            double d = p.distSqr(me);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    private void scan(ServerLevel sl) {
        candidates.clear();
        for (BlockPos p : BlockPos.betweenClosed(minPos, maxPos)) {
            if (!sl.isLoaded(p)) continue;
            if (ores.contains(sl.getBlockState(p).getBlock())) candidates.add(p.immutable());
        }
        scanned = true;
    }

    // ---------------------------------------------------------------- trips

    private void beginTrip(ServerLevel sl, boolean last) {
        phase = Phase.TO_HOME;
        transitIdx = trail.size() - 1;
        finishing = last;
        blocked = false;
        goal = null;
        cooldown = 0;
        tell(sl, last ? "Hududdagi rudalar tugadi. Crafting tablega qaytyapman." : "Yetarlicha ruda yig'dim. Crafting tablega ketyapman.");
    }

    private void doTransit(ServerLevel sl, int dir) {
        int next = transitIdx + dir;
        if (next < 0 || next >= trail.size()) {
            if (dir < 0) { phase = Phase.CRAFTING; cooldown = CRAFT_DELAY; }
            else { phase = Phase.MINING; cooldown = 5; }
            return;
        }
        BlockPos p = trail.get(next);
        if (!ensureClear(sl, p)) {
            if (blocked) stuck(sl, "Yo'lim to'sib qoldi (olib bo'lmaydigan blok).");
            return;
        }
        hop(p);
        transitIdx = next;
        cooldown = MOVE_DELAY;
    }

    private void doCrafting(ServerLevel sl) {
        if (!sl.getBlockState(craftPos).is(Blocks.CRAFTING_TABLE)) { stuck(sl, "Crafting table topilmadi!"); return; }
        swing(InteractionHand.MAIN_HAND);
        int made = 0;
        for (Map.Entry<Item, Rec> e : RECIPES.entrySet()) {
            int need = e.getValue().need();
            int n = countItem(e.getKey()) / need;
            if (n <= 0) continue;
            inv.removeItemType(e.getKey(), n * need);
            int left = n;
            while (left > 0) {
                int k = Math.min(left, 64);
                inv.addItem(new ItemStack(e.getValue().out(), k));
                left -= k;
            }
            made += n;
        }
        int moved = deposit(sl);
        tell(sl, made + " ta blok yasaldi" + (moved > 0 ? ", " + moved + " ta narsa sandiqqa solindi." : "."));
        if (finishing) {
            phase = Phase.DONE;
            tell(sl, "Ish tugadi! Meni o'ng tugma bilan bossangiz narsalarni olasiz.");
        } else {
            phase = Phase.TO_MINE;
            transitIdx = 0;
            cooldown = 5;
        }
    }

    private int deposit(ServerLevel sl) {
        int moved = 0;
        for (Direction d : Direction.values()) {
            Storage<ItemVariant> st = ItemStorage.SIDED.find(sl, craftPos.relative(d), d.getOpposite());
            if (st == null) continue;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty()) continue;
                try (Transaction tx = Transaction.openOuter()) {
                    long ins = st.insert(ItemVariant.of(s), s.getCount(), tx);
                    if (ins > 0) {
                        tx.commit();
                        s.shrink((int) ins);
                        moved += (int) ins;
                        if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
        }
        return moved;
    }

    private void stuck(ServerLevel sl, String why) {
        phase = Phase.DONE;
        tell(sl, why + " To'xtadim.");
    }

    // ---------------------------------------------------------------- helpers

    private BlockPos findHome(ServerLevel sl) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = craftPos.relative(d);
            if (sl.getBlockState(p).getCollisionShape(sl, p).isEmpty()
                    && sl.getBlockState(p.above()).getCollisionShape(sl, p.above()).isEmpty()) return p;
        }
        return craftPos.relative(Direction.NORTH);
    }

    private int countItem(Item item) {
        int c = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(item)) c += s.getCount();
        }
        return c;
    }

    /** Hozir blokka aylantirsa bo'ladigan xom ruda soni. */
    private int craftableRaw() {
        int sum = 0;
        for (Map.Entry<Item, Rec> e : RECIPES.entrySet()) {
            int need = e.getValue().need();
            sum += (countItem(e.getKey()) / need) * need;
        }
        return sum;
    }

    private void tell(ServerLevel sl, String msg) {
        if (owner == null) return;
        Player p = sl.getPlayerByUUID(owner);
        if (p != null) p.sendSystemMessage(Component.literal("[Miner] " + msg));
    }

    // ---------------------------------------------------------------- save / load

    @Override
    public void addAdditionalSaveData(CompoundTag t) {
        super.addAdditionalSaveData(t);
        if (owner != null) t.putUUID("Owner", owner);
        t.putLong("Craft", craftPos.asLong());
        t.putLong("Min", minPos.asLong());
        t.putLong("Max", maxPos.asLong());
        t.putInt("Trip", tripThreshold);
        t.putInt("Fortune", fortune);
        t.putBoolean("Finishing", finishing);
        t.putInt("Phase", phase.ordinal());
        t.putInt("Transit", transitIdx);
        ListTag l = new ListTag();
        for (Block b : ores) {
            ResourceLocation k = BuiltInRegistries.BLOCK.getKey(b);
            if (k != null) l.add(StringTag.valueOf(k.toString()));
        }
        t.put("Ores", l);
        t.putLongArray("Trail", trail.stream().mapToLong(BlockPos::asLong).toArray());
        t.put("Inv", inv.createTag());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag t) {
        super.readAdditionalSaveData(t);
        owner = t.hasUUID("Owner") ? t.getUUID("Owner") : null;
        craftPos = BlockPos.of(t.getLong("Craft"));
        minPos = BlockPos.of(t.getLong("Min"));
        maxPos = BlockPos.of(t.getLong("Max"));
        tripThreshold = t.getInt("Trip") < 9 ? 27 : t.getInt("Trip");
        fortune = t.getInt("Fortune");
        finishing = t.getBoolean("Finishing");
        Phase[] all = Phase.values();
        phase = all[Mth.clamp(t.getInt("Phase"), 0, all.length - 1)];
        ores.clear();
        ListTag l = t.getList("Ores", Tag.TAG_STRING);
        for (int i = 0; i < l.size(); i++) {
            Block b = BuiltInRegistries.BLOCK.get(new ResourceLocation(l.getString(i)));
            if (b != Blocks.AIR) ores.add(b);
        }
        trail.clear();
        for (long v : t.getLongArray("Trail")) trail.add(BlockPos.of(v));
        if (trail.isEmpty()) trail.add(blockPosition());
        transitIdx = Mth.clamp(t.getInt("Transit"), 0, trail.size() - 1);
        if (t.contains("Inv")) inv.fromTag(t.getList("Inv", Tag.TAG_COMPOUND));
        scanned = false;
        goal = null;
    }
}
