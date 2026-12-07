package com.chinchulines.core.features.welcome;

import com.chinchulines.core.util.SoundCue;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code config/chinchulinescore/welcome.json}. Tiempos en ticks (20 ticks = 1 segundo).
 * Los textos usan el formato de Placeholder API; un texto vacío desactiva esa parte.
 */
public class WelcomeConfig {
	/** Espera tras conectarse, para que el jugador ya haya salido de la pantalla de carga. */
	public int delayTicks = 40;
	public Variant firstJoin = Variant.firstJoinDefaults();
	public Variant returning = Variant.returningDefaults();

	public static class Variant {
		public String title = "";
		public String subtitle = "";
		public int fadeInTicks = 10;
		public int stayTicks = 60;
		public int fadeOutTicks = 20;
		/** Mensaje de chat para todos los jugadores online. */
		public String broadcast = "";
		public List<SoundCue> sounds = new ArrayList<>();
		public Spiral particles = new Spiral();

		static Variant firstJoinDefaults() {
			Variant v = new Variant();
			// Title corto (sale a 4×); el nombre va en el subtitle, que es más chico.
			v.title = "<gr #F878C0 #B068F8>¡Bienvenido!</gr>";
			v.subtitle = "<c #F8C860>%player:displayname%</c><gray>, tu aventura comienza</gray> <c #F878C0>✦</c>";
			v.stayTicks = 70;
			v.broadcast = "<c #F878C0>✦</c> <gr #F878C0 #B068F8>%player:displayname%</gr> <gray>llegó por primera vez a Chinchulines</gray> <c #B068F8>✦</c>";
			v.sounds.add(new SoundCue("minecraft:ui.toast.challenge_complete", 1.0f, 1.0f, 0));
			v.particles.types = new ArrayList<>(List.of("minecraft:totem_of_undying"));
			v.particles.durationTicks = 40;
			v.particles.burstCount = 40;
			return v;
		}

		static Variant returningDefaults() {
			Variant v = new Variant();
			v.title = "<gr #F878C0 #B068F8>¡Hola de nuevo!</gr>";
			v.subtitle = "<gray>Qué gusto verte,</gray> <c #F8C860>%player:displayname%</c> <c #F878C0>♥</c>";
			// Arpegio mayor: 1.0, 1.26 y 1.5 son la tónica, la tercera y la quinta.
			v.sounds.add(new SoundCue("minecraft:block.note_block.chime", 0.8f, 1.0f, 0));
			v.sounds.add(new SoundCue("minecraft:block.note_block.chime", 0.8f, 1.26f, 3));
			v.sounds.add(new SoundCue("minecraft:block.note_block.chime", 0.8f, 1.5f, 6));
			v.particles.types = new ArrayList<>(List.of("minecraft:end_rod", "minecraft:happy_villager"));
			v.particles.durationTicks = 30;
			v.particles.burstCount = 15;
			return v;
		}
	}

	/** Espiral ascendente alrededor del jugador, visible para todos los que estén cerca. */
	public static class Spiral {
		public boolean enabled = true;
		/** Cada brazo de la espiral usa el siguiente tipo de la lista. Solo partículas simples. */
		public List<String> types = new ArrayList<>();
		public int durationTicks = 40;
		public int arms = 2;
		public double turns = 2.0;
		public double radius = 0.9;
		public double height = 2.2;
		public int pointsPerTick = 3;
		/** Partículas del estallido final sobre la cabeza (0 para desactivarlo). */
		public int burstCount = 25;
	}
}
