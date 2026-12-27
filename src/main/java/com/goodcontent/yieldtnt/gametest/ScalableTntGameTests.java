package com.goodcontent.yieldtnt.gametest;

import com.goodcontent.yieldtnt.ScalableTntMod;
import com.goodcontent.yieldtnt.block.ScalableTntContent;
import com.goodcontent.yieldtnt.policy.TntComposition;
import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class ScalableTntGameTests {
    private ScalableTntGameTests() {
    }

    @GameTest(templateNamespace = ScalableTntMod.MOD_ID, template = "empty")
    public static void authoredVariantsPrimeWithDistinctPowerAndVanillaRemainsUntagged(
            final GameTestHelper helper) {
        final var level = helper.getLevel();
        final BlockPos low = helper.absolutePos(new BlockPos(2, 2, 2));
        final BlockPos high = helper.absolutePos(new BlockPos(5, 2, 2));
        final BlockPos vanilla = helper.absolutePos(new BlockPos(8, 2, 2));

        level.setBlockAndUpdate(low.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(low, ScalableTntContent.LOW_YIELD_BLOCK.get().defaultBlockState().setValue(TntBlock.UNSTABLE, true));
        final var highBlock = ScalableTntContent.HIGH_YIELD_BLOCK.get();
        level.setBlockAndUpdate(high, highBlock.defaultBlockState());
        final var highState = level.getBlockState(high);
        final var veto = new InsertionVeto(level, high);
        MinecraftForge.EVENT_BUS.register(veto);
        try {
            highBlock.onCaughtFire(highState, level, high, Direction.UP, null);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(veto);
        }
        helper.assertTrue(veto.canceled == 1 && level.getBlockState(high) == highState
                        && level.getEntitiesOfClass(PrimedTnt.class, new AABB(high)).isEmpty(),
                "Canceled high-yield admission must leave the block and no primed entity");
        highBlock.onCaughtFire(highState, level, high, Direction.UP, null);
        highBlock.onCaughtFire(highState, level, high, Direction.UP, null);
        level.setBlockAndUpdate(vanilla, Blocks.TNT.defaultBlockState());
        Blocks.TNT.onCaughtFire(level.getBlockState(vanilla), level, vanilla, Direction.UP, null);

        final PrimedTnt lowPrimed = assertPower(helper, low, TntComposition.Variant.LOW_YIELD.power());
        final PrimedTnt highPrimed = assertPower(helper, high, TntComposition.Variant.HIGH_YIELD.power());
        final var ordinary = level.getEntitiesOfClass(PrimedTnt.class, new AABB(vanilla).inflate(1.0D));
        if (ordinary.size() != 1 || ordinary.get(0).getPersistentData().contains(
                ScalableTntMod.POWER_DATA_KEY, Tag.TAG_FLOAT)) {
            helper.fail("Vanilla TNT acquired an authored blast-power tag");
            return;
        }
        helper.assertTrue(level.getBlockState(low).isAir() && level.getBlockState(high).isAir(),
                "Committed priming must remove both authored blocks");
        final var radii = new BlastWitness(level, Map.of(lowPrimed.getUUID(), TntComposition.Variant.LOW_YIELD.power(),
                highPrimed.getUUID(), TntComposition.Variant.HIGH_YIELD.power(), ordinary.get(0).getUUID(), TntComposition.VANILLA_POWER));
        MinecraftForge.EVENT_BUS.register(radii);
        try {
            for (PrimedTnt entity : new PrimedTnt[]{lowPrimed, highPrimed, ordinary.get(0)}) {
                entity.setFuse(1);
                entity.tick(); // Production fuse-expiry path, synchronously scoped to our observer.
            }
        } finally {
            MinecraftForge.EVENT_BUS.unregister(radii);
            for (PrimedTnt entity : new PrimedTnt[]{lowPrimed, highPrimed, ordinary.get(0)}) entity.discard();
        }
        helper.assertTrue(radii.expected.equals(radii.actual) && radii.events == radii.expected.size(),
                "Wrong effective TNT blast radii or duplicate detonation: " + radii.actual);
        assertProjectilePermission(helper, high);
        LogUtils.getLogger().info("YIELD_TNT_NATIVE authored_variants_prime_with_distinct_power_and_vanilla_remains_untagged detonation=PASS");
        helper.succeed();
    }

    private static void assertProjectilePermission(GameTestHelper helper, BlockPos pos) {
        var level = helper.getLevel();
        var block = ScalableTntContent.HIGH_YIELD_BLOCK.get();
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        for (boolean allowed : new boolean[]{false, true}) {
            var projectile = new Arrow(EntityType.ARROW, level) {
                @Override public boolean mayInteract(Level candidate, BlockPos target) {
                    return allowed && candidate == level && target.equals(pos);
                }
            };
            projectile.setSecondsOnFire(5);
            block.onProjectileHit(level, level.getBlockState(pos), hit, projectile);
            helper.assertTrue(level.getBlockState(pos).is(block) != allowed, "Projectile permission was not respected");
            if (allowed) assertPower(helper, pos, TntComposition.Variant.HIGH_YIELD.power()).discard();
            else helper.assertTrue(level.getEntitiesOfClass(PrimedTnt.class, new AABB(pos)).isEmpty(),
                    "Denied projectile created a primed entity");
        }
    }

    public static final class InsertionVeto {
        private final Level level;
        private final BlockPos position;
        int canceled;
        private InsertionVeto(Level level, BlockPos position) { this.level = level; this.position = position; }

        @SubscribeEvent public void onJoin(EntityJoinLevelEvent event) {
            if (event.getLevel() == level && event.getEntity() instanceof PrimedTnt primed
                    && primed.blockPosition().equals(position)) {
                event.setCanceled(true);
                canceled++;
            }
        }
    }

    public static final class BlastWitness {
        private final Level level;
        private final Map<UUID, Float> expected;
        private final Map<UUID, Float> actual = new HashMap<>();
        private int events;
        private BlastWitness(Level level, Map<UUID, Float> expected) { this.level = level; this.expected = expected; }

        @SubscribeEvent public void onBlast(ExplosionEvent.Start event) {
            var blast = event.getExplosion();
            var source = blast.getExploder();
            if (event.getLevel() != level || source == null || !expected.containsKey(source.getUUID())) return;
            event.setCanceled(true);
            // No public radius accessor in Forge 1.20.1; observe the constructed native explosion.
            actual.put(source.getUUID(), ObfuscationReflectionHelper.getPrivateValue(Explosion.class, blast, "f_46017_"));
            events++;
        }
    }

    private static PrimedTnt assertPower(final GameTestHelper helper, final BlockPos position, final float expected) {
        final var primed = helper.getLevel().getEntitiesOfClass(
                PrimedTnt.class, new AABB(position).inflate(1.0D));
        if (primed.size() != 1 || !primed.get(0).getPersistentData().contains(
                ScalableTntMod.POWER_DATA_KEY, Tag.TAG_FLOAT)
                || primed.get(0).getPersistentData().getFloat(ScalableTntMod.POWER_DATA_KEY) != expected) {
            helper.fail("Expected one primed TNT with blast power " + expected + " at " + position
                    + "; found=" + primed.size() + " tags="
                    + primed.stream().map(entity -> entity.position() + " " + entity.getPersistentData()).toList());
        }
        return primed.get(0);
    }
}
