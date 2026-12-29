package sighteaddons.mixin;

import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sighteaddons.ServerTicks;

/**
 * Counts Hypixel's ticks: it sends one {@link ClientboundPingPacket} with a non-zero id on each. The same
 * signal Odin counts, so times agree with that mod's.
 */
@Mixin(Connection.class)
public class ConnectionMixin {

	@Inject(
			method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
			at = @At("HEAD")
	)
	private void sighteaddons$countServerTick(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
		if (packet instanceof ClientboundPingPacket ping && ping.getId() != 0) {
			ServerTicks.INSTANCE.bump();
		}
	}
}
