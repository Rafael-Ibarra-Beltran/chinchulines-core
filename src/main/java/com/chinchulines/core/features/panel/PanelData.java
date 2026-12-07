package com.chinchulines.core.features.panel;

import java.util.ArrayList;
import java.util.List;

/** {@code world/chinchulinescore/panel.json}: quién ocultó el panel y el contador de días del mundo. */
public class PanelData {
	public List<String> hidden = new ArrayList<>();
	/** Día que muestra {@code ${day}}. 0 = todavía no se cuenta (la primera vez se estima). */
	public long day = 0;
	/** Último día visto en la hora del overworld ({@code dayTime / 24000}); -1 = ninguno. */
	public long lastDayIndex = -1;
}
