package com.chinchulines.core.features.motd;

import java.util.ArrayList;
import java.util.List;

/** {@code config/chinchulinescore/motd.json}. La línea 2 se elige al azar en cada consulta de la lista de servidores. */
public class MotdConfig {
	public String line1 = "<b><gr #F878C0 #B068F8>✦ Chinchulines Adventure ✦</gr></b>";
	public List<String> line2 = new ArrayList<>(List.of(
			"<c #F8C860>Survival</c> <dark_gray>·</dark_gray> <gray>Fabric</gray> <dark_gray>·</dark_gray> <c #B068F8>1.21.1</c>"
	));
	/** Centra cada línea con espacios, calculando el ancho con la fuente vanilla. */
	public boolean center = true;
	/** Ancho en píxeles del área del MOTD en la lista de servidores. Ajustar si queda corrido. */
	public int width = 270;
}
