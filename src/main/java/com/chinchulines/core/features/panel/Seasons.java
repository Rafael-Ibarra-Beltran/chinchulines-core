package com.chinchulines.core.features.panel;

import com.chinchulines.core.ChinchulinesCore;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;

/**
 * Estación del mundo según Serene Seasons, si está instalado. Va por reflexión para que el Core no
 * dependa de ese mod: sin él, o con una API distinta, las líneas que usan la estación no se muestran.
 *
 * <p>Siempre se lee el overworld: la estación es global, y en otras dimensiones no avanza.
 */
final class Seasons {
	private static final String MOD_ID = "sereneseasons";
	private static final Component NONE = Component.literal("—");

	/** Icono y color de cada estación; el nombre lo traduce el cliente (Serene Seasons trae los textos). */
	private record Look(String icon, int color, String spanish) {
	}

	private static final Map<String, Look> LOOKS = Map.of(
			"SPRING", new Look("✿", 0x8BD46A, "Primavera"),
			"SUMMER", new Look("☼", 0xF8C860, "Verano"),
			"AUTUMN", new Look("❦", 0xE8884A, "Otoño"),
			"WINTER", new Look("❄", 0x9AD8F8, "Invierno"));
	private static final Map<String, String> PHASES = Map.of("EARLY", "Comienzo de", "MID", "Mediados de", "LATE", "Finales de");

	private static Method getSeasonState;
	private static Method getSubSeason;
	private static boolean errorLogged;

	private Seasons() {
	}

	/** Busca la API de Serene Seasons y deja una línea en el log con lo que encontró. */
	static void init(MinecraftServer server) {
		getSeasonState = null;
		getSubSeason = null;
		errorLogged = false;
		if (!FabricLoader.getInstance().isModLoaded(MOD_ID)) {
			ChinchulinesCore.LOGGER.info("Panel: Serene Seasons no está instalado; la línea de la estación no se muestra");
			return;
		}
		try {
			getSeasonState = Class.forName("sereneseasons.api.season.SeasonHelper").getMethod("getSeasonState", Level.class);
			getSubSeason = Class.forName("sereneseasons.api.season.ISeasonState").getMethod("getSubSeason");
		} catch (ReflectiveOperationException | LinkageError e) {
			getSeasonState = null;
			ChinchulinesCore.LOGGER.warn("Panel: Serene Seasons está instalado pero su API no es compatible ({}); la línea de la estación no se muestra", e.toString());
			return;
		}
		String now = subSeason(server);
		ChinchulinesCore.LOGGER.info("Panel: Serene Seasons detectado (estación: {})", now == null ? "desconocida" : now);
	}

	/** Si se encontró la API de Serene Seasons. */
	static boolean available() {
		return getSeasonState != null;
	}

	/** Si una línea usa alguna variable de la estación. */
	static boolean uses(String line) {
		return line.contains("${season}") || line.contains("${subseason}") || line.contains("${seasonIcon}");
	}

	/** Sub-estación actual («MID_WINTER»…), o null si no se puede saber. */
	static String subSeason(MinecraftServer server) {
		if (getSeasonState == null) {
			return null;
		}
		try {
			Object state = getSeasonState.invoke(null, server.overworld());
			return state == null ? null : ((Enum<?>) getSubSeason.invoke(state)).name();
		} catch (ReflectiveOperationException | RuntimeException e) {
			if (!errorLogged) {
				errorLogged = true;
				ChinchulinesCore.LOGGER.warn("Panel: no se pudo leer la estación de Serene Seasons: {}", e.toString());
			}
			return null;
		}
	}

	/** Variables {@code season}, {@code subseason} y {@code seasonIcon} para una sub-estación (o null). */
	static void addVars(String subSeason, Map<String, Component> vars) {
		int split = subSeason == null ? -1 : subSeason.indexOf('_');
		Look look = split < 0 ? null : LOOKS.get(subSeason.substring(split + 1));
		if (look == null) {
			vars.put("season", NONE);
			vars.put("subseason", NONE);
			vars.put("seasonIcon", NONE);
			return;
		}
		String season = subSeason.substring(split + 1);
		String phase = PHASES.getOrDefault(subSeason.substring(0, split), "");
		vars.put("season", Component.translatableWithFallback("desc.sereneseasons." + season.toLowerCase(Locale.ROOT), look.spanish()));
		vars.put("subseason", Component.translatableWithFallback("desc.sereneseasons." + subSeason.toLowerCase(Locale.ROOT),
				(phase + " " + look.spanish().toLowerCase(Locale.ROOT)).strip()));
		vars.put("seasonIcon", Component.literal(look.icon()).withStyle(style -> style.withColor(TextColor.fromRgb(look.color()))));
	}
}
