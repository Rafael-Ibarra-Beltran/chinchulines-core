package com.chinchulines.core.features.tablist;

/** {@code config/chinchulinescore/tablist.json}. Formato de Placeholder API, con contexto del jugador que mira. */
public class TabListConfig {
	public int updateTicks = 40;
	public String header = "<b><gr #F878C0 #B068F8>✦ Chinchulines Adventure ✦</gr></b>\n"
			+ "<gray>Hola,</gray> <c #F8C860>%player:displayname%</c>\n"
			+ "<dark_gray><st>                                            </st></dark_gray>";
	public String footer = "<dark_gray><st>                                            </st></dark_gray>\n"
			+ "<gray>Jugadores</gray> <c #F8C860>%server:online%/%server:max_players%</c>"
			+ "   <gray>TPS</gray> %server:tps_colored%"
			+ "   <gray>Ping</gray> %player:ping_colored%\n"
			+ "<c #F878C0>♥</c> <gray>Disfruten de la aventura</gray> <c #F878C0>♥</c>";
}
