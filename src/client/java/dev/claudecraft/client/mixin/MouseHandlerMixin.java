package dev.claudecraft.client.mixin;

import dev.claudecraft.client.StatusHud;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets you scroll the offhand mini screen by holding its key (Left Alt by default) and using the
 * mouse wheel. Fabric API has no scroll event, so this hooks Minecraft's scroll handling. The wheel
 * is only taken while that key is held, so it still changes hotbar slots the rest of the time.
 */
@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
	private void claudecraft$scrollOffhandScreen(long window, double xOffset, double yOffset, CallbackInfo ci) {
		if (StatusHud.handleScroll(yOffset)) {
			ci.cancel();
		}
	}
}
