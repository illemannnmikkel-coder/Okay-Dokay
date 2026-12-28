package dev.freecam.mixin;

import dev.freecam.Freecam;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public class EntityTurnMixin {
    // While freecam is on, the mouse turns the camera instead of the player
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void freecam$turnCamera(double yaw, double pitch, CallbackInfo ci) {
        if (Freecam.redirectTurn((Entity) (Object) this, yaw, pitch)) ci.cancel();
    }
}
