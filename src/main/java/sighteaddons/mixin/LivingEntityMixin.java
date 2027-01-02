package sighteaddons.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sighteaddons.SighteAddons;

/** The Mimic is the only baby zombie of a dungeon. Its death is the one the server tells the client about. */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {

	@Inject(method = "handleEntityEvent", at = @At("HEAD"))
	private void sighteaddons$seeMimicDie(byte id, CallbackInfo ci) {
		if (id == 3 && (Object) this instanceof Zombie zombie && zombie.isBaby() && zombie.level().isClientSide()) {
			SighteAddons.onBabyZombieDeath(zombie.getX(), zombie.getZ());
		}
	}
}
