package sighteaddons.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sighteaddons.SighteAddons;

/** Alone in a dungeon, Skyblocker and Stella announce 300 score with a title and nothing in chat. */
@Mixin(Hud.class)
public class HudMixin {

	@Inject(method = "setTitle", at = @At("HEAD"))
	private void sighteaddons$readTitle(Component title, CallbackInfo ci) {
		if (title == null) return;
		String text = ChatFormatting.stripFormatting(title.getString());
		if (text != null) SighteAddons.onTitle(text);
	}
}
