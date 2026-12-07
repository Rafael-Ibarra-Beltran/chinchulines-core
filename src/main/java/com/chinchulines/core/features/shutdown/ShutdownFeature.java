package com.chinchulines.core.features.shutdown;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.scheduler.TickScheduler;
import com.chinchulines.core.text.TextFormatter;
import com.chinchulines.core.util.Sounds;
import com.chinchulines.core.util.Titles;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /chinchulines shutdown <segundos> [motivo]}: cuenta regresiva con avisos y apagado.
 * También personaliza la pantalla de desconexión de cualquier apagado.
 */
public final class ShutdownFeature implements Feature {
	public static final String ID = "shutdown";

	private ShutdownConfig config = new ShutdownConfig();
	private Countdown current;
	private String stopReason;

	private static final class Countdown {
		private final int total;
		private final String reason;
		private boolean cancelled;

		private Countdown(int total, String reason) {
			this.total = total;
			this.reason = reason;
		}
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		config = configs.load(ID, ShutdownConfig.class);
	}

	@Override
	public void register() {
		ServerLifecycleEvents.SERVER_STOPPING.register(this::disconnectEveryone);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			current = null;
			stopReason = null;
		});
	}

	@Override
	public void registerCommands(LiteralArgumentBuilder<CommandSourceStack> root, CommandBuildContext context) {
		root.then(Commands.literal("shutdown")
				.then(Commands.literal("cancel").executes(ctx -> cancel(ctx.getSource())))
				.then(Commands.argument("segundos", IntegerArgumentType.integer(1, 86400))
						.executes(ctx -> start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "segundos"), null))
						.then(Commands.argument("motivo", StringArgumentType.greedyString())
								.executes(ctx -> start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "segundos"),
										StringArgumentType.getString(ctx, "motivo"))))));
	}

	private int start(CommandSourceStack source, int seconds, String reason) {
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendFailure(Component.literal("La feature 'shutdown' está desactivada en core.json."));
			return 0;
		}
		MinecraftServer server = source.getServer();
		boolean replaced = current != null;
		if (replaced) {
			current.cancelled = true;
		}

		if (server.getPlayerList().getPlayerCount() == 0) {
			source.sendSuccess(() -> Component.literal("No hay nadie conectado: apagando ahora."), true);
			stop(server, reason);
			return 1;
		}

		Countdown countdown = new Countdown(seconds, reason);
		current = countdown;
		source.sendSuccess(() -> Component.literal((replaced ? "Cuenta regresiva reemplazada: " : "Apagado programado: ")
				+ formatTime(seconds) + "."), true);

		announce(server, countdown, seconds, true);
		TickScheduler.repeat(20, 20, seconds, (srv, iteration) -> {
			if (countdown.cancelled) {
				return false;
			}
			int left = countdown.total - iteration - 1;
			if (left <= 0 || srv.getPlayerList().getPlayerCount() == 0) {
				current = null;
				stop(srv, countdown.reason);
				return false;
			}
			announce(srv, countdown, left, false);
			return true;
		});
		return 1;
	}

	private int cancel(CommandSourceStack source) {
		if (current == null) {
			source.sendFailure(Component.literal("No hay ningún apagado en curso."));
			return 0;
		}
		current.cancelled = true;
		current = null;
		MinecraftServer server = source.getServer();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			player.connection.send(new ClientboundClearTitlesPacket(true));
			player.sendSystemMessage(TextFormatter.format(config.cancelMessage, player));
		}
		source.sendSuccess(() -> Component.literal("Apagado cancelado."), true);
		return 1;
	}

	private void announce(MinecraftServer server, Countdown countdown, int left, boolean starting) {
		ShutdownConfig cfg = config;
		boolean inCountdown = left <= cfg.countdownFrom;
		boolean chat = cfg.chatAt.contains(left) || (starting && !inCountdown);
		boolean title = cfg.titleAt.contains(left) && !inCountdown;

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			Map<String, Component> vars = vars(player, countdown.reason, left);
			if (chat) {
				player.sendSystemMessage(TextFormatter.format(cfg.chatMessage, player, vars));
				Sounds.play(player, cfg.chatSound);
			}
			if (title) {
				Titles.send(player, TextFormatter.format(cfg.title, player, vars), TextFormatter.format(cfg.subtitle, player, vars), 10, 50, 10);
				Sounds.play(player, cfg.titleSound);
			}
			if (inCountdown) {
				Titles.send(player, TextFormatter.format(cfg.countdownTitle, player, vars),
						TextFormatter.format(cfg.countdownSubtitle, player, vars), 0, 25, 5);
				float progress = cfg.countdownFrom <= 1 ? 1f : (float) (cfg.countdownFrom - left) / (cfg.countdownFrom - 1);
				Sounds.play(player, cfg.tickSound, cfg.tickVolume, cfg.tickPitchFrom + (cfg.tickPitchTo - cfg.tickPitchFrom) * progress);
			}
		}
	}

	private Map<String, Component> vars(ServerPlayer player, String reason, int left) {
		Map<String, Component> vars = new HashMap<>();
		vars.put("time", Component.literal(formatTime(left)));
		vars.put("seconds", Component.literal(String.valueOf(left)));
		vars.put("reason", reason == null || reason.isBlank()
				? Component.empty()
				: TextFormatter.format(config.reasonFormat, player, Map.of("reason", Component.literal(reason))));
		return vars;
	}

	private void stop(MinecraftServer server, String reason) {
		stopReason = reason;
		server.halt(false);
	}

	/** Se llama al empezar cualquier apagado, antes de que vanilla desconecte a los jugadores. */
	private void disconnectEveryone(MinecraftServer server) {
		if (!server.isDedicatedServer() || !ChinchulinesCore.isEnabled(ID)) {
			return;
		}
		// Copia: desconectar quita al jugador de la lista en el acto.
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			Component reason = stopReason == null || stopReason.isBlank()
					? Component.empty()
					: TextFormatter.format(config.disconnectReasonFormat, player, Map.of("reason", Component.literal(stopReason)));
			player.connection.disconnect(TextFormatter.format(config.disconnectMessage, player, Map.of("reason", reason)));
		}
	}

	static String formatTime(int seconds) {
		if (seconds < 60) {
			return seconds + (seconds == 1 ? " segundo" : " segundos");
		}
		int minutes = seconds / 60;
		int rest = seconds % 60;
		String text = minutes + (minutes == 1 ? " minuto" : " minutos");
		return rest == 0 ? text : text + " y " + rest + (rest == 1 ? " segundo" : " segundos");
	}
}
