package com.goodcontent.yieldtnt.block;

import com.goodcontent.yieldtnt.ScalableTntMod;
import com.goodcontent.yieldtnt.policy.TntComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;

public final class ScalableTntBlock extends TntBlock {
    private final TntComposition.Variant variant;

    public ScalableTntBlock(final TntComposition.Variant variant) {
        super(Properties.copy(Blocks.TNT));
        this.variant = variant;
    }

    boolean dispensePrimed(Level level, BlockPos pos) {
        var primed = insertPrimed(level, pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, null, false);
        if (primed == null) return false;
        level.playSound(null, pos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.gameEvent(primed, GameEvent.ENTITY_PLACE, pos);
        return true;
    }

    private PrimedTnt insertPrimed(Level level, double x, double y, double z, LivingEntity owner, boolean chained) {
        if (level.isClientSide) return null;
        final PrimedTnt primed = new PrimedTnt(level, x, y, z, owner);
        if (chained) {
            final int fuse = primed.getFuse();
            primed.setFuse(level.random.nextInt(fuse / 4) + fuse / 8);
        }
        primed.getPersistentData().putFloat(ScalableTntMod.POWER_DATA_KEY, variant.power());
        final boolean inserted = level.addFreshEntity(primed);
        if (com.goodcontent.yieldtnt.PlaytestDiagnostics.LOG.enabled("priming")) {
            com.goodcontent.yieldtnt.diagnostics.TntTelemetry.primed(com.goodcontent.yieldtnt.PlaytestDiagnostics.LOG, inserted,
                    new com.goodcontent.yieldtnt.diagnostics.PlaytestLog.Context("server", level.dimension().location().toString(),
                            level.getGameTime(), primed.getUUID().toString(), ""), variant.power());
        }
        if (com.goodcontent.yieldtnt.PlaytestDiagnostics.LOG.traceEnabled("priming")) {
            final BlockPos pos = primed.blockPosition();
            com.goodcontent.yieldtnt.PlaytestDiagnostics.LOG.trace("priming", "tnt.prime_focus",
                    new com.goodcontent.yieldtnt.diagnostics.PlaytestLog.Context("server", level.dimension().location().toString(),
                            level.getGameTime(), primed.getUUID().toString(), pos.getX() + "," + pos.getY() + "," + pos.getZ()),
                    inserted ? "inserted" : "rejected", "focused_native_insertion",
                    () -> com.goodcontent.yieldtnt.diagnostics.PlaytestLog.fields("power", variant.power()));
        }
        return inserted ? primed : null;
    }

    private boolean primeAndRemove(
            final BlockState state,
            final Level level,
            final BlockPos pos,
            final LivingEntity owner) {
        if (level.isClientSide || level.getBlockState(pos) != state) return false;
        var primed = insertPrimed(level, pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, owner, false);
        if (primed == null) return false;
        if (level.getBlockState(pos) != state || !level.removeBlock(pos, false)) {
            primed.discard();
            return false;
        }
        level.gameEvent(owner, GameEvent.PRIME_FUSE, pos);
        level.playSound(null, pos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.0F);
        return true;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        return Blocks.TNT.getFlammability(Blocks.TNT.defaultBlockState(), level, pos, face);
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        return Blocks.TNT.getFireSpreadSpeed(Blocks.TNT.defaultBlockState(), level, pos, face);
    }

    @Override
    public void onCaughtFire(
            final BlockState state,
            final Level level,
            final BlockPos pos,
            final Direction face,
            final LivingEntity owner) {
        primeAndRemove(state, level, pos, owner);
    }

    @Override
    public void onPlace(
            final BlockState state,
            final Level level,
            final BlockPos pos,
            final BlockState oldState,
            final boolean isMoving) {
        if (state.getBlock() != oldState.getBlock() && !level.isClientSide && level.hasNeighborSignal(pos)) {
            primeAndRemove(state, level, pos, null);
        }
    }

    @Override
    public void neighborChanged(
            final BlockState state,
            final Level level,
            final BlockPos pos,
            final net.minecraft.world.level.block.Block neighborBlock,
            final BlockPos neighborPos,
            final boolean isMoving) {
        if (!level.isClientSide && level.hasNeighborSignal(pos)) {
            primeAndRemove(state, level, pos, null);
        }
    }

    @Override
    public void wasExploded(final Level level, final BlockPos pos, final Explosion explosion) {
        final LivingEntity owner = explosion.getIndirectSourceEntity();
        if (insertPrimed(level, pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, owner, true) != null) {
            level.gameEvent(owner, GameEvent.PRIME_FUSE, pos);
            level.playSound(null, pos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
    }

    @Override
    public InteractionResult use(
            final BlockState state,
            final Level level,
            final BlockPos pos,
            final Player player,
            final InteractionHand hand,
            final BlockHitResult hit) {
        final ItemStack held = player.getItemInHand(hand);
        final boolean flintAndSteel = held.is(Items.FLINT_AND_STEEL);
        final boolean fireCharge = held.is(Items.FIRE_CHARGE);
        if (!flintAndSteel && !fireCharge) {
            return InteractionResult.PASS;
        }

        var usedItem = held.getItem();
        if (primeAndRemove(state, level, pos, player)) {
            if (fireCharge) {
                if (!player.getAbilities().instabuild) {
                    held.shrink(1);
                }
            } else {
                held.hurtAndBreak(1, player, brokenPlayer -> brokenPlayer.broadcastBreakEvent(hand));
            }
            player.awardStat(Stats.ITEM_USED.get(usedItem));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onProjectileHit(
            final Level level,
            final BlockState state,
            final BlockHitResult hit,
            final Projectile projectile) {
        if (!level.isClientSide && projectile.isOnFire() && projectile.mayInteract(level, hit.getBlockPos())) {
            final LivingEntity owner = projectile.getOwner() instanceof LivingEntity living ? living : null;
            primeAndRemove(state, level, hit.getBlockPos(), owner);
        }
    }

    @Override
    public boolean dropFromExplosion(final Explosion explosion) {
        return false;
    }
}
