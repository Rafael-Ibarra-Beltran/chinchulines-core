package com.chinchulines.core.features.panel;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code config/chinchulinescore/panel.json}. Formato de Placeholder API con contexto del jugador.
 * Variables: {@code ${day}} (día del mundo), {@code ${deaths}}, {@code ${playtime}} y, con Serene
 * Seasons, {@code ${season}}, {@code ${subseason}} y {@code ${seasonIcon}}. Máximo 15 líneas.
 */
public class PanelConfig {
	public int updateTicks = 20;
	public String title = "<b><gr #F878C0 #B068F8>✦ Chinchulines ✦</gr></b>";
	public List<String> lines = new ArrayList<>(List.of(
			"",
			"<c #F8C860>☀</c> <gray>Día</gray> <white>${day}</white>",
			"<c #F878C0>☠</c> <gray>Muertes</gray> <white>${deaths}</white>",
			"<c #B068F8>⌛</c> <gray>Jugado</gray> <white>${playtime}</white>",
			"${seasonIcon} <gray>Estación</gray> <white>${season}</white>"
	));

	/** Las líneas por defecto hasta la 0.4.0, sin la estación. Si el archivo aún las tiene, se actualizan solas. */
	static final List<String> LINES_BEFORE_SEASON = List.of(
			"",
			"<c #F8C860>☀</c> <gray>Día</gray> <white>${day}</white>",
			"<c #F878C0>☠</c> <gray>Muertes</gray> <white>${deaths}</white>",
			"<c #B068F8>⌛</c> <gray>Jugado</gray> <white>${playtime}</white>");
}
