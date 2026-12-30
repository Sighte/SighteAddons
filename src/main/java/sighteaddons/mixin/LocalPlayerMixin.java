package sighteaddons.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sighteaddons.SighteAddons;

/** The other way for a mod to write into the chat. Nothing the server sends comes through here. */
@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {

	@Inject(method = "sendSystemMessage", at = @At("HEAD"))
	private void sighteaddons$readOtherMods(Component message, CallbackInfo ci) {
		String text = ChatFormatting.stripFormatting(message.getString());
		if (text != null) SighteAddons.onLocalChat(text);
	}
}
