package com.goodcontent.yieldtnt.mixin;

import com.goodcontent.yieldtnt.ScalableTntMod;
import com.goodcontent.yieldtnt.policy.TntComposition;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(PrimedTnt.class)
abstract class PrimedTntExplosionMixin {
    @ModifyArg(
            method = "explode()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            index = 4,
            require = 1)
    private float scalableTnt$useAuthoredPower(final float vanillaPower) {
        final PrimedTnt entity = (PrimedTnt) (Object) this;
        if (!entity.getPersistentData().contains(ScalableTntMod.POWER_DATA_KEY, Tag.TAG_FLOAT)) {
            return vanillaPower;
        }
        final float rawPower = entity.getPersistentData().getFloat(ScalableTntMod.POWER_DATA_KEY);
        final float resolvedPower = TntComposition.boundedPower(rawPower);
        if (com.goodcontent.yieldtnt.PlaytestDiagnostics.LOG.enabled("explosion")) {
            com.goodcontent.yieldtnt.diagnostics.TntTelemetry.explosionHandoff(com.goodcontent.yieldtnt.PlaytestDiagnostics.LOG,
                    new com.goodcontent.yieldtnt.diagnostics.PlaytestLog.Context("server", entity.level().dimension().location().toString(),
                            entity.level().getGameTime(), entity.getUUID().toString(), ""), rawPower, resolvedPower);
        }
        return resolvedPower;
    }
}
