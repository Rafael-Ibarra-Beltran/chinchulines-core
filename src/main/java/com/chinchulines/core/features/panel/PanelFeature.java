package com.chinchulines.core.features.panel;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.text.TextFormatter;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Panel lateral por jugador ({@code /panel}). No usa el scoreboard real del mundo: a cada
 * jugador se le envía su propio objetivo "virtual", así que cada uno lo activa o desactiva.
 *
 * <p>El cliente falla si recibe dos veces el alta del mismo objetivo, así que {@link #shown}
 * registra exactamente a quién se le envió y qué tiene en pantalla.
 */
public final class PanelFeature implements Feature {
	public static final String ID = "panel";
	private static final String OBJECTIVE = "chinchulinescore.panel";
	private static final int MAX_LINES = 15;
	private static final long TICKS_PER_DAY = 24000L;

	private PanelConfig config = new PanelConfig();
	private final Map<UUID, Shown> shown = new HashMap<>();
	private final Set<UUID> hidden = new HashSet<>();
	private ConfigManager worldData;
	private boolean dataBroken;
	private boolean errorLogged;
	private int ticks;
	/**
	 * Día del mundo. Solo avanza: suma cuando la hora del overworld pasa a otro día (también al
	 * dormir), y no retrocede si algo la reinicia (un {@code /time set}, un mod al arrancar…).
	 */
	private long day;
	private long lastDayIndex = -1;
	private boolean dayResetLogged;

	/** Lo que el cliente tiene en pantalla ahora mismo. */
	private static final class Shown {
		private Component title;
		private final List<Component> lines = new ArrayList<>();
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		PanelConfig loaded = configs.load(ID, PanelConfig.class);
		if (PanelConfig.LINES_BEFORE_SEASON.equals(loaded.lines)) {
			loaded.lines = new PanelConfig().lines;
			configs.save(ID, loaded);
			ChinchulinesCore.LOGGER.info("Panel: se añadió la línea de la estación (panel.json actualizado)");
		} else if (FabricLoader.getInstance().isModLoaded("sereneseasons") && loaded.lines != null
				&& loaded.lines.stream().noneMatch(line -> line != null && (line.contains("${season}") || line.contains("${subseason}")))) {
			ChinchulinesCore.LOGGER.info("Panel: panel.json está personalizado; para ver la estación añade una línea con ${season}");
		}
		config = loaded;
		errorLogged = false;
	}

	@Override
	public void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			loadData(server);
			Seasons.init(server);
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			shown.clear();
			hidden.clear();
			worldData = null;
			day = 0;
			lastDayIndex = -1;
			dayResetLogged = false;
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> shown.remove(handler.getPlayer().getUUID()));
		ServerTickEvents.END_SERVER_TICK.register(this::tick);
	}

	@Override
	public void registerRootCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
		dispatcher.register(Commands.literal("panel")
				.executes(ctx -> setVisible(ctx.getSource(), null))
				.then(Commands.literal("on").executes(ctx -> setVisible(ctx.getSource(), true)))
				.then(Commands.literal("off").executes(ctx -> setVisible(ctx.getSource(), false))));
	}

	private int setVisible(CommandSourceStack source, Boolean visible) throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendFailure(Component.literal("El panel está desactivado en este servidor."));
			return 0;
		}
		UUID uuid = player.getUUID();
		boolean show = visible != null ? visible : hidden.contains(uuid);
		if (show) {
			hidden.remove(uuid);
			update(player, Seasons.subSeason(player.server));
		} else {
			hidden.add(uuid);
			remove(player);
		}
		saveData();
		source.sendSuccess(() -> Component.literal(show ? "Panel activado." : "Panel oculto. Vuelve a mostrarlo con /panel.")
				.withStyle(ChatFormatting.GRAY), false);
		return 1;
	}

	private void tick(MinecraftServer server) {
		// Antes de mirar si el panel está activo: apagarlo no debe congelar el día del mundo.
		countDays(server);
		if (!ChinchulinesCore.isEnabled(ID)) {
			if (!shown.isEmpty()) {
				// Se desactivó con un reload: quitar los paneles que quedaron en pantalla.
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					remove(player);
				}
				shown.clear();
			}
			return;
		}
		if (++ticks < Math.max(1, config.updateTicks)) {
			return;
		}
		ticks = 0;
		try {
			String season = Seasons.subSeason(server);
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (!hidden.contains(player.getUUID())) {
					update(player, season);
				}
			}
		} catch (RuntimeException e) {
			// Una config rara (por ejemplo "title": null) no debe tumbar el servidor.
			if (!errorLogged) {
				errorLogged = true;
				ChinchulinesCore.LOGGER.error("Error actualizando el panel; revisa panel.json", e);
			}
		}
	}

	private void update(ServerPlayer player, String season) {
		Map<String, Component> vars = vars(player, season);
		Component title = TextFormatter.format(config.title, player, vars);
		List<Component> lines = new ArrayList<>();
		for (String line : config.lines.subList(0, Math.min(MAX_LINES, config.lines.size()))) {
			if (!Seasons.available() && Seasons.uses(line)) {
				continue; // Sin Serene Seasons, la línea de la estación no se muestra.
			}
			lines.add(line.isBlank() ? Component.empty() : TextFormatter.format(line, player, vars));
		}

		Shown current = shown.get(player.getUUID());
		Objective objective = objective(title);
		if (current == null) {
			current = new Shown();
			current.title = title;
			shown.put(player.getUUID(), current);
			player.connection.send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_ADD));
		} else if (!current.title.equals(title)) {
			current.title = title;
			player.connection.send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_CHANGE));
		}
		// Se reenvía siempre: si algo puso otro objetivo en la barra lateral, el panel vuelve a ganar.
		player.connection.send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, objective));

		// Si cambia la cantidad de líneas, cambian los puntajes de todas (el orden va de mayor a menor).
		boolean resized = current.lines.size() != lines.size();
		for (int i = lines.size(); i < current.lines.size(); i++) {
			player.connection.send(new ClientboundResetScorePacket(owner(i), OBJECTIVE));
		}
		for (int i = 0; i < lines.size(); i++) {
			if (resized || !lines.get(i).equals(current.lines.get(i))) {
				player.connection.send(new ClientboundSetScorePacket(owner(i), OBJECTIVE, lines.size() - i,
						Optional.of(lines.get(i)), Optional.of(BlankFormat.INSTANCE)));
			}
		}
		current.lines.clear();
		current.lines.addAll(lines);
	}

	private void remove(ServerPlayer player) {
		if (shown.remove(player.getUUID()) != null) {
			player.connection.send(new ClientboundSetObjectivePacket(objective(Component.empty()), ClientboundSetObjectivePacket.METHOD_REMOVE));
			// Si el mundo tiene un scoreboard real en la barra lateral, volver a mostrarlo.
			Objective real = player.server.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
			if (real != null) {
				player.connection.send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, real));
			}
		}
	}

	private static Objective objective(Component title) {
		return new Objective(new Scoreboard(), OBJECTIVE, ObjectiveCriteria.DUMMY, title,
				ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);
	}

	private static String owner(int index) {
		return "chinchulinescore.line" + index;
	}

	private Map<String, Component> vars(ServerPlayer player, String season) {
		long day = this.day > 0 ? this.day : player.server.overworld().getDayTime() / TICKS_PER_DAY + 1;
		int deaths = player.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS));
		int playTicks = player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
		Map<String, Component> vars = new HashMap<>();
		vars.put("day", Component.literal(String.valueOf(day)));
		vars.put("deaths", Component.literal(String.valueOf(deaths)));
		vars.put("playtime", Component.literal(formatPlaytime(playTicks)));
		Seasons.addVars(season, vars);
		return vars;
	}

	static String formatPlaytime(int ticks) {
		long minutes = ticks / 20L / 60L;
		long hours = minutes / 60;
		return hours > 0 ? hours + "h " + (minutes % 60) + "m" : minutes + "m";
	}

	private void loadData(MinecraftServer server) {
		worldData = new ConfigManager(server.getWorldPath(LevelResource.ROOT).resolve(ChinchulinesCore.MOD_ID));
		hidden.clear();
		dataBroken = false;
		day = 0;
		lastDayIndex = -1;
		try {
			PanelData data = worldData.load(ID, PanelData.class);
			day = data.day;
			lastDayIndex = data.lastDayIndex;
			for (String id : data.hidden) {
				try {
					hidden.add(UUID.fromString(id));
				} catch (IllegalArgumentException ignored) {
					// UUID inválido escrito a mano: se ignora.
				}
			}
		} catch (ConfigException e) {
			dataBroken = true;
			ChinchulinesCore.LOGGER.error("{} — no se guardarán cambios de /panel hasta arreglarlo", e.getMessage());
		}
		startDayCounter(server);
	}

	/** La primera vez en un mundo, estima el día: lo mayor entre la hora del mundo y su edad real. */
	private void startDayCounter(MinecraftServer server) {
		long dayIndex = Math.floorDiv(server.overworld().getDayTime(), TICKS_PER_DAY);
		long ageDays = server.overworld().getGameTime() / TICKS_PER_DAY;
		boolean estimated = day <= 0;
		if (estimated) {
			day = Math.max(dayIndex, ageDays) + 1;
		}
		if (estimated || lastDayIndex < 0) {
			lastDayIndex = dayIndex;
			saveData();
		}
		ChinchulinesCore.LOGGER.info("Panel: día {} del mundo{} (según la hora del mundo: día {}; días de edad del mundo: {})",
				day, estimated ? ", estimado al empezar a contarlo" : "", dayIndex + 1, ageDays);
	}

	private void countDays(MinecraftServer server) {
		if (lastDayIndex < 0) {
			return; // Todavía no se cargó el mundo.
		}
		long dayIndex = Math.floorDiv(server.overworld().getDayTime(), TICKS_PER_DAY);
		if (dayIndex == lastDayIndex) {
			return;
		}
		if (dayIndex > lastDayIndex) {
			day += dayIndex - lastDayIndex;
		} else if (!dayResetLogged) {
			dayResetLogged = true;
			ChinchulinesCore.LOGGER.warn("Panel: la hora del mundo retrocedió del día {} al {}; el panel sigue en el día {}",
					lastDayIndex + 1, dayIndex + 1, day);
		}
		lastDayIndex = dayIndex;
		saveData();
	}

	private void saveData() {
		if (worldData == null || dataBroken) {
			return;
		}
		PanelData data = new PanelData();
		hidden.forEach(uuid -> data.hidden.add(uuid.toString()));
		data.day = day;
		data.lastDayIndex = lastDayIndex;
		try {
			worldData.save(ID, data);
		} catch (ConfigException e) {
			ChinchulinesCore.LOGGER.error(e.getMessage());
		}
	}
}
