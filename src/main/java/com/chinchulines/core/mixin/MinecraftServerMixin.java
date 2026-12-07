package com.chinchulines.core.mixin;

import com.chinchulines.core.features.motd.MotdFeature;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	/** Reemplaza la descripción (MOTD) de la respuesta a la lista de servidores. */
	@Inject(method = "getStatus", at = @At("RETURN"), cancellable = true)
	private void chinchulinescore$customMotd(CallbackInfoReturnable<ServerStatus> cir) {
		ServerStatus status = cir.getReturnValue();
		if (status == null) {
			return;
		}
		Component description = MotdFeature.description((MinecraftServer) (Object) this);
		if (description != null) {
			cir.setReturnValue(new ServerStatus(description, status.players(), status.version(), status.favicon(), status.enforcesSecureChat()));
		}
	}
}
