package com.chinchulines.core.features.shutdown;

import com.chinchulines.core.util.SoundCue;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code config/chinchulinescore/shutdown.json}. Variables: {@code ${time}} (tiempo restante en
 * texto), {@code ${seconds}} (número), {@code ${reason}} (motivo ya formateado, o vacío).
 */
public class ShutdownConfig {
	/** Segundos restantes en los que se avisa por chat. Siempre se avisa también al empezar. */
	public List<Integer> chatAt = new ArrayList<>(List.of(600, 300, 60));
	/** Segundos restantes en los que se muestra un title. */
	public List<Integer> titleAt = new ArrayList<>(List.of(30));
	/** Desde este número, un title por segundo hasta 1. */
	public int countdownFrom = 10;

	public String reasonFormat = " <gray>Motivo: ${reason}</gray>";
	public String chatMessage = "<gold>⚠</gold> <yellow>El servidor se apagará en</yellow> <white>${time}</white><yellow>.</yellow>${reason}";
	public String title = "<gold>Apagado en ${time}</gold>";
	public String subtitle = "<gray>Guarda lo que estés haciendo</gray>";
	public String countdownTitle = "<red><b>${seconds}</b></red>";
	public String countdownSubtitle = "<gray>Apagando el servidor…</gray>";
	public String cancelMessage = "<green>✔</green> <gray>Apagado cancelado.</gray>";

	public SoundCue chatSound = new SoundCue("minecraft:block.note_block.bell", 1.0f, 1.0f, 0);
	public SoundCue titleSound = new SoundCue("minecraft:block.note_block.bell", 1.0f, 0.7f, 0);
	/** Sonido de cada segundo de la cuenta final; el tono sube de {@code tickPitchFrom} a {@code tickPitchTo}. */
	public String tickSound = "minecraft:block.note_block.pling";
	public float tickVolume = 1.0f;
	public float tickPitchFrom = 0.6f;
	public float tickPitchTo = 2.0f;

	/**
	 * Pantalla de desconexión en cualquier apagado (comando, {@code /stop} o señal del sistema).
	 * Solo en servidor dedicado. Variable: {@code ${reason}}.
	 */
	public String disconnectMessage = "<b><gr #FFD700 #FF8C00>✦ Chinchulines se apagó ✦</gr></b>\n\n<gray>Vuelve pronto</gray>${reason}";
	public String disconnectReasonFormat = "\n\n<dark_gray>Motivo: ${reason}</dark_gray>";
}
