package com.chinchulines.core.util;

import com.chinchulines.core.ChinchulinesCore;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Busca sonidos y partículas a partir de ids escritos en la config. Un id inválido solo genera un aviso en el log. */
public final class RegistryLookup {
	private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

	private RegistryLookup() {
	}

	/**
	 * Devuelve el sonido con ese id. Si no está registrado (por ejemplo, un sonido que solo existe
	 * en un resource pack), se envía igual por id y el cliente lo reproduce si lo conoce.
	 */
	public static Optional<Holder<SoundEvent>> sound(String id) {
		ResourceLocation location = parse(id, "sonido");
		if (location == null) {
			return Optional.empty();
		}
		Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.getHolder(location)
				.<Holder<SoundEvent>>map(reference -> reference)
				.orElseGet(() -> Holder.direct(SoundEvent.createVariableRangeEvent(location)));
		return Optional.of(holder);
	}

	/** Solo partículas simples (sin parámetros extra como color o bloque). */
	public static Optional<SimpleParticleType> particle(String id) {
		ResourceLocation location = parse(id, "partícula");
		if (location == null) {
			return Optional.empty();
		}
		Optional<ParticleType<?>> type = BuiltInRegistries.PARTICLE_TYPE.getOptional(location);
		if (type.isEmpty()) {
			warnOnce(id, "Partícula desconocida: " + id);
			return Optional.empty();
		}
		if (!(type.get() instanceof SimpleParticleType simple)) {
			warnOnce(id, "La partícula " + id + " necesita parámetros extra y no se puede usar aquí");
			return Optional.empty();
		}
		return Optional.of(simple);
	}

	private static ResourceLocation parse(String id, String kind) {
		ResourceLocation location = id == null ? null : ResourceLocation.tryParse(id);
		if (location == null) {
			warnOnce(String.valueOf(id), "Id de " + kind + " inválido: " + id);
		}
		return location;
	}

	private static void warnOnce(String key, String message) {
		if (WARNED.add(key)) {
			ChinchulinesCore.LOGGER.warn(message);
		}
	}
}
