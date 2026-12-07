package com.chinchulines.core.features.chat;

import com.chinchulines.core.util.SoundCue;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code config/chinchulinescore/chat.json}. Las plantillas usan el formato de Placeholder API
 * más variables locales {@code ${…}}. Una plantilla vacía oculta ese tipo de mensaje.
 */
public class ChatConfig {
	/** Variables: {@code ${player}} (apodo), {@code ${message}}. */
	public String format = "<gold>${player}</gold> <dark_gray>»</dark_gray> <white>${message}</white>";

	/** Se antepone al mensaje solo para el jugador mencionado. */
	public String mentionedPrefix = "<yellow>▶</yellow> ";
	/** Cómo se ve la mención dentro del mensaje. Variable: {@code ${name}}. */
	public String mentionFormat = "<yellow>@${name}</yellow>";
	/** Aviso sobre la barra de items del mencionado. Variable: {@code ${player}} (quien menciona). */
	public String mentionActionbar = "<gold>✦</gold> <yellow>${player}</yellow> <gray>te mencionó</gray>";
	public SoundCue mentionSound = new SoundCue("minecraft:block.note_block.pling", 1.0f, 1.5f, 0);
	/** {@code @everyone} solo para jugadores con este nivel de op o más. */
	public int everyonePermissionLevel = 2;

	public boolean markdown = true;
	public boolean links = true;
	public String linkColor = "#7878FF";

	/** Variable: {@code ${player}} (apodo). Vacío = ocultar. */
	public String joinFormat = "<green>+</green> <white>${player}</white>";
	public String leaveFormat = "<red>-</red> <white>${player}</white>";
	/** Variable: {@code ${message}} (mensaje vanilla, traducido para cada jugador). */
	public String deathFormat = "<red>☠</red> <gray>${message}</gray>";

	/**
	 * {@code :nombre:} en el chat. {@code :item:} y {@code :pos:} son fijos.
	 * Los valores admiten formato y placeholders (del jugador que escribe).
	 */
	public Map<String, String> emoticons = defaultEmoticons();

	private static Map<String, String> defaultEmoticons() {
		Map<String, String> map = new LinkedHashMap<>();
		map.put("corazon", "<red>❤</red>");
		map.put("estrella", "<yellow>★</yellow>");
		map.put("check", "<green>✔</green>");
		map.put("shrug", "¯\\_(ツ)_/¯");
		return map;
	}
}
