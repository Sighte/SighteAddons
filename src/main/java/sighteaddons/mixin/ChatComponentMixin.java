package sighteaddons.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sighteaddons.SighteAddons;

/**
 * Lines other mods write straight into the chat. They never pass Fabric's message events, which only see
 * what the server sent.
 */
@Mixin(ChatComponent.class)
public class ChatComponentMixin {

	@Inject(method = "addClientSystemMessage", at = @At("HEAD"))
	private void sighteaddons$readOtherMods(Component message, CallbackInfo ci) {
		String text = ChatFormatting.stripFormatting(message.getString());
		if (text != null) SighteAddons.onLocalChat(text);
	}
}
