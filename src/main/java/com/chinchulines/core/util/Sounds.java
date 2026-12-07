package com.chinchulines.core.util;

import com.chinchulines.core.scheduler.TickScheduler;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

import java.util.List;
import java.util.UUID;

/** Sonidos que solo oye un jugador concreto. */
public final class Sounds {
	private Sounds() {
	}

	public static void play(ServerPlayer player, List<SoundCue> cues) {
		for (SoundCue cue : cues) {
			play(player, cue);
		}
	}

	/** Respeta {@code cue.delayTicks}. */
	public static void play(ServerPlayer player, SoundCue cue) {
		if (cue == null || cue.id == null || cue.id.isBlank()) {
			return;
		}
		if (cue.delayTicks <= 0) {
			play(player, cue.id, cue.volume, cue.pitch);
			return;
		}
		UUID uuid = player.getUUID();
		TickScheduler.schedule(cue.delayTicks, server -> {
			ServerPlayer current = server.getPlayerList().getPlayer(uuid);
			if (current != null) {
				play(current, cue.id, cue.volume, cue.pitch);
			}
		});
	}

	public static void play(ServerPlayer player, String id, float volume, float pitch) {
		RegistryLookup.sound(id).ifPresent(sound -> player.connection.send(new ClientboundSoundPacket(sound, SoundSource.MASTER,
				player.getX(), player.getY(), player.getZ(), volume, pitch, player.getRandom().nextLong())));
	}
}
