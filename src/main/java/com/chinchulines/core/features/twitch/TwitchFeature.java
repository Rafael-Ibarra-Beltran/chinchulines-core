package com.chinchulines.core.features.twitch;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.command.CoreCommands;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.scheduler.TickScheduler;
import com.chinchulines.core.text.Splicer;
import com.chinchulines.core.text.TextFormatter;
import com.chinchulines.core.text.TextWidth;
import com.chinchulines.core.features.twitch.TwitchConnection.AlertKind;
import com.chinchulines.core.util.Sounds;
import com.chinchulines.core.util.Titles;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.level.storage.LevelResource;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Vincula el chat de un canal de Twitch con el del servidor, en los dos sentidos.
 *
 * <p>Twitch → Minecraft: cada mensaje espera {@code delayTicks} antes de mostrarse y se descarta si
 * un mod o un bot (PapoiBot) lo borra, da timeout a su autor o limpia el chat en ese tiempo. Minecraft → Twitch: el chat de los jugadores
 * se publica con la cuenta que inició sesión con {@code /chinchulines twitch login}.
 *
 * <p>La red va en {@link TwitchConnection}, en su propio hilo. Todo lo de esta clase corre en el
 * hilo del servidor.
 */
public final class TwitchFeature implements Feature {
	public static final String ID = "twitch";
	/**
	 * Fase entre la por defecto (donde cancelan otros mods, como el {@code /mute} de FTB) y la del
	 * chat propio, que siempre cancela el mensaje vanilla y cortaría cualquier listener posterior.
	 */
	private static final ResourceLocation BRIDGE_PHASE = ResourceLocation.fromNamespaceAndPath(ChinchulinesCore.MOD_ID, "bridge");
	private static final int MAX_PENDING = 200;
	private static final int MAX_ALERTS = 20;
	/** Follows en espera como mucho: tras una raid llegan decenas y cada uno ocupa la pantalla unos segundos. */
	private static final int MAX_FOLLOWS = 5;
	private static final int ACTIONBAR_TICKS = 40;
	private static final Pattern VARIABLE = Pattern.compile("\\$\\{(\\w+)}");

	private TwitchConfig config = new TwitchConfig();
	private ConfigManager configs;
	private TwitchConnection connection;
	private boolean configWarned;
	/** Mensajes de Twitch esperando {@code delayTicks}, por id de mensaje. */
	private final Map<String, TwitchConnection.ChatMessage> pending = new LinkedHashMap<>();
	private final Set<UUID> hidden = new HashSet<>();
	private final Set<UUID> alertsOff = new HashSet<>();
	/** Quién ya hizo follow mientras el servidor está encendido: un unfollow y follow no vuelve a avisar. */
	private final Set<String> followers = new HashSet<>();
	private final Lane titleLane = new Lane();
	private final Lane actionbarLane = new Lane();
	private ConfigManager worldData;
	private boolean dataBroken;

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		this.configs = configs;
		TwitchConfig loaded = configs.load(ID, TwitchConfig.class);
		if (loaded.delayTicks < 0) {
			throw new ConfigException("twitch.json: delayTicks no puede ser negativo");
		}
		if (loaded.toTwitchFormat.strip().startsWith("${")) {
			// La cuenta que publica es mod: un jugador no debe poder empezar el mensaje con un comando !….
			throw new ConfigException("twitch.json: toTwitchFormat no puede empezar por una variable");
		}
		if (loaded.alerts != null && TwitchConfig.isOldDefaultFollow(loaded.alerts.follow)) {
			loaded.alerts.follow = TwitchConfig.defaultFollow();
			configs.save(ID, loaded);
			ChinchulinesCore.LOGGER.info("Twitch: la alerta de follow ahora es un title (twitch.json actualizado)");
		}
		loaded.clientId = loaded.clientId.strip();
		loaded.channel = loaded.channel.strip().toLowerCase(Locale.ROOT);
		config = loaded;
		configWarned = false;
	}

	@Override
	public void register() {
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.addPhaseOrdering(Event.DEFAULT_PHASE, BRIDGE_PHASE);
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.addPhaseOrdering(BRIDGE_PHASE, ChinchulinesCore.LATE_PHASE);
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register(BRIDGE_PHASE, this::onChat);

		ServerLifecycleEvents.SERVER_STARTED.register(this::loadData);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> disconnect());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			hidden.clear();
			alertsOff.clear();
			followers.clear();
			titleLane.clear();
			actionbarLane.clear();
			worldData = null;
		});
		// En cada tick: así cualquier reload (de core.json o de twitch.json) conecta o desconecta solo.
		ServerTickEvents.END_SERVER_TICK.register(this::reconcile);
	}

	@Override
	public void registerCommands(LiteralArgumentBuilder<CommandSourceStack> root, CommandBuildContext context) {
		LiteralArgumentBuilder<CommandSourceStack> test = Commands.literal("test");
		for (AlertKind kind : AlertKind.values()) {
			test.then(Commands.literal(kind.name().toLowerCase(Locale.ROOT).replace("_", ""))
					.executes(ctx -> testAlert(ctx.getSource(), kind)));
		}
		root.then(Commands.literal("twitch")
				.executes(ctx -> help(ctx.getSource()))
				.then(Commands.literal("login").executes(ctx -> login(ctx.getSource())))
				.then(Commands.literal("logout").executes(ctx -> logout(ctx.getSource())))
				.then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
				.then(Commands.literal("enviar")
						.executes(ctx -> toTwitchState(ctx.getSource()))
						.then(Commands.literal("on").executes(ctx -> setToTwitch(ctx.getSource(), true)))
						.then(Commands.literal("off").executes(ctx -> setToTwitch(ctx.getSource(), false))))
				.then(test));
	}

	@Override
	public void registerRootCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
		dispatcher.register(Commands.literal("twitch")
				.executes(ctx -> setVisible(ctx.getSource(), null))
				.then(Commands.literal("ayuda").executes(ctx -> help(ctx.getSource())))
				.then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
				.then(Commands.literal("on").executes(ctx -> setVisible(ctx.getSource(), true)))
				.then(Commands.literal("off").executes(ctx -> setVisible(ctx.getSource(), false)))
				.then(Commands.literal("alertas")
						.executes(ctx -> setAlerts(ctx.getSource(), null))
						.then(Commands.literal("on").executes(ctx -> setAlerts(ctx.getSource(), true)))
						.then(Commands.literal("off").executes(ctx -> setAlerts(ctx.getSource(), false)))));
	}

	private void reconcile(MinecraftServer server) {
		boolean enabled = ChinchulinesCore.isEnabled(ID);
		boolean configured = !config.clientId.isEmpty() && !config.channel.isEmpty();
		if (connection != null && !(enabled && configured && connection.matches(config.clientId, config.channel))) {
			disconnect();
		}
		if (!enabled || connection != null) {
			return;
		}
		if (!configured) {
			if (!configWarned) {
				configWarned = true;
				ChinchulinesCore.LOGGER.warn("Twitch: faltan clientId o channel en twitch.json; el puente con Twitch está apagado");
			}
			return;
		}
		TwitchConnection conn = new TwitchConnection(config.clientId, config.channel,
				FabricLoader.getInstance().getConfigDir().resolve(ChinchulinesCore.MOD_ID));
		connection = conn;
		conn.start(new TwitchConnection.Listener() {
			@Override
			public void onMessage(TwitchConnection.ChatMessage message) {
				onServer(server, conn, () -> queue(message));
			}

			@Override
			public void onDelete(String messageId) {
				onServer(server, conn, () -> pending.remove(messageId));
			}

			@Override
			public void onClearUser(String userId) {
				onServer(server, conn, () -> pending.values().removeIf(message -> message.userId().equals(userId)));
			}

			@Override
			public void onClearChat() {
				onServer(server, conn, pending::clear);
			}

			@Override
			public void onAlert(TwitchConnection.AlertEvent alert) {
				onServer(server, conn, () -> receiveAlert(server, alert));
			}
		});
	}

	private void disconnect() {
		if (connection != null) {
			connection.close();
			connection = null;
		}
		pending.clear();
	}

	/** Pasa un aviso del hilo de red al del servidor. Se descarta si esa conexión ya no es la actual. */
	private void onServer(MinecraftServer server, TwitchConnection source, Runnable action) {
		if (server.isRunning()) {
			server.execute(() -> {
				if (connection == source) {
					action.run();
				}
			});
		}
	}

	// --- Twitch → Minecraft ---

	private void queue(TwitchConnection.ChatMessage message) {
		if (config.format.isBlank() || ignored(message) || pending.size() >= MAX_PENDING) {
			return;
		}
		pending.put(message.id(), message);
		TickScheduler.schedule(config.delayTicks, server -> show(server, message.id()));
	}

	private boolean ignored(TwitchConnection.ChatMessage message) {
		for (String user : config.ignoreUsers) {
			if (user.equalsIgnoreCase(message.login())) {
				return true;
			}
		}
		for (String prefix : config.ignorePrefixes) {
			if (!prefix.isEmpty() && message.text().startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}

	private void show(MinecraftServer server, String messageId) {
		TwitchConnection.ChatMessage message = pending.remove(messageId);
		if (message == null || !ChinchulinesCore.isEnabled(ID) || config.format.isBlank()) {
			return; // Borrado en Twitch durante la espera, o puente apagado.
		}
		TextColor color = TextColor.parseColor(message.color()).result()
				.or(() -> TextColor.parseColor(config.defaultNameColor).result())
				.orElse(TextColor.fromLegacyFormat(ChatFormatting.LIGHT_PURPLE));
		String name = message.name().isEmpty() ? message.login() : message.name();
		// Texto plano: sin formato, menciones ni links clicables desde Twitch.
		Component user = Component.literal(Splicer.stripMarkers(name)).withStyle(style -> style.withColor(color));
		Component body = Component.literal(Splicer.stripMarkers(message.text()));
		Component line = TextFormatter.format(config.format, server, Map.of("user", user, "message", body));

		server.sendSystemMessage(line);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.getChatVisibility() == ChatVisiblity.FULL && !hidden.contains(player.getUUID())) {
				player.sendSystemMessage(line);
			}
		}
	}

	// --- Alertas (follow, sub, raid, bits) ---

	private void receiveAlert(MinecraftServer server, TwitchConnection.AlertEvent alert) {
		if (alert.kind() == AlertKind.FOLLOW && !alert.userId().isEmpty() && !followers.add(alert.userId())) {
			return;
		}
		if (alert.kind() == AlertKind.BITS && Long.parseLong(alert.vars().getOrDefault("bits", "0")) < config.alerts.minBits) {
			return;
		}
		queueAlert(server, alert);
	}

	private void queueAlert(MinecraftServer server, TwitchConnection.AlertEvent alert) {
		TwitchConfig.Alert style = style(alert.kind());
		if (!isOff(style)) {
			(usesTitle(style) ? titleLane : actionbarLane).add(server, alert);
		}
	}

	/**
	 * Muestra una alerta a todos los jugadores que no las apagaron, o solo a {@code only} (prueba).
	 * Devuelve cuántos ticks ocupa en pantalla.
	 */
	private int showAlert(MinecraftServer server, TwitchConnection.AlertEvent alert, ServerPlayer only) {
		TwitchConfig.Alert style = style(alert.kind());
		Map<String, Component> vars = new HashMap<>();
		alert.vars().forEach((key, value) -> vars.put(key, Component.literal(Splicer.stripMarkers(value))));
		boolean title = usesTitle(style);

		if (only == null) {
			// También a la consola: así las alertas quedan en el log aunque no haya nadie conectado.
			String summary = Stream.of(style.title, style.subtitle, style.actionbar)
					.filter(text -> !text.isBlank())
					.collect(Collectors.joining(" "));
			server.sendSystemMessage(Component.literal("[Twitch] ").append(TextFormatter.format(summary, server, vars)));
		}
		List<ServerPlayer> players = only != null
				? List.of(only)
				: server.getPlayerList().getPlayers().stream().filter(player -> !alertsOff.contains(player.getUUID())).toList();
		for (ServerPlayer player : players) {
			if (title) {
				Titles.send(player,
						style.title.isBlank() ? null : TextFormatter.format(style.title, player, vars),
						style.subtitle.isBlank() ? null : TextFormatter.format(style.subtitle, player, vars),
						style.fadeInTicks, style.stayTicks, style.fadeOutTicks);
			}
			if (!style.actionbar.isBlank()) {
				player.sendSystemMessage(TextFormatter.format(style.actionbar, player, vars), true);
			}
			Sounds.play(player, style.sounds);
		}
		return title ? style.fadeInTicks + style.stayTicks + style.fadeOutTicks : ACTIONBAR_TICKS;
	}

	private TwitchConfig.Alert style(AlertKind kind) {
		TwitchConfig.Alerts alerts = config.alerts;
		return switch (kind) {
			case FOLLOW -> alerts.follow;
			case SUB -> alerts.sub;
			case RESUB -> alerts.resub;
			case GIFT -> alerts.gift;
			case GIFT_BOMB -> alerts.giftBomb;
			case RAID -> alerts.raid;
			case BITS -> alerts.bits;
		};
	}

	private static boolean isOff(TwitchConfig.Alert style) {
		return !usesTitle(style) && style.actionbar.isBlank();
	}

	private static boolean usesTitle(TwitchConfig.Alert style) {
		return !style.title.isBlank() || !style.subtitle.isBlank();
	}

	/**
	 * Alertas que se muestran de a una para que no se pisen (hay una fila para titles y otra para el
	 * actionbar). Los follows esperan detrás de las demás: una oleada de follows (normal tras una
	 * raid) nunca retrasa una sub ni una raid más que el follow que ya está en pantalla.
	 */
	private final class Lane {
		private final Deque<TwitchConnection.AlertEvent> queue = new ArrayDeque<>();
		private final Deque<TwitchConnection.AlertEvent> follows = new ArrayDeque<>();
		private boolean busy;

		void add(MinecraftServer server, TwitchConnection.AlertEvent alert) {
			boolean follow = alert.kind() == AlertKind.FOLLOW;
			Deque<TwitchConnection.AlertEvent> into = follow ? follows : queue;
			if (into.size() >= (follow ? MAX_FOLLOWS : MAX_ALERTS)) {
				return; // Oleada: las que sobran se descartan.
			}
			into.add(alert);
			if (!busy) {
				next(server);
			}
		}

		private void next(MinecraftServer server) {
			TwitchConnection.AlertEvent alert = queue.isEmpty() ? follows.poll() : queue.poll();
			busy = alert != null && ChinchulinesCore.isEnabled(ID);
			if (!busy) {
				clear();
				return;
			}
			int ticks = ACTIONBAR_TICKS;
			try {
				ticks = showAlert(server, alert, null);
			} catch (RuntimeException e) {
				ChinchulinesCore.LOGGER.error("Twitch: no se pudo mostrar una alerta; revisa twitch.json", e);
			}
			TickScheduler.schedule(Math.max(1, ticks), this::next);
		}

		void clear() {
			queue.clear();
			follows.clear();
			busy = false;
		}
	}

	// --- Minecraft → Twitch ---

	/** Siempre deja pasar el mensaje: solo lo copia a Twitch. */
	private boolean onChat(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound params) {
		if (connection != null && config.toTwitch && ChinchulinesCore.isEnabled(ID)) {
			String line = fill(config.toTwitchFormat, Map.of(
					"player", sender.getDisplayName().getString(),
					"message", message.signedContent())).strip();
			// La cuenta que publica es mod en el canal: nunca enviar algo que otro bot lea como comando.
			if (!line.isEmpty() && !line.startsWith("!") && !line.startsWith("/")) {
				connection.send(line);
			}
		}
		return true;
	}

	/** Reemplaza {@code ${nombre}} en una sola pasada: lo que escribe un jugador nunca se vuelve a reemplazar. */
	private static String fill(String template, Map<String, String> vars) {
		return VARIABLE.matcher(template).replaceAll(match -> Matcher.quoteReplacement(vars.getOrDefault(match.group(1), match.group())));
	}

	// --- Comandos ---

	private int login(CommandSourceStack source) {
		TwitchConnection conn = requireConnection(source);
		if (conn == null) {
			return 0;
		}
		MinecraftServer server = source.getServer();
		conn.login(new TwitchConnection.LoginCallback() {
			@Override
			public void started(String url, String code, int expiresInSeconds) {
				// También al log: desde RCON la respuesta llega cuando el comando ya terminó.
				ChinchulinesCore.LOGGER.info("Twitch: abre {} con la cuenta del bot (código {})", url, code);
				onServer(server, conn, () -> source.sendSystemMessage(Component.literal("Abre ")
						.append(link(url))
						.append(" e inicia sesión con la cuenta del bot. Código: ")
						.append(Component.literal(code).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
						.append(" (caduca en " + Math.max(1, expiresInSeconds / 60) + " min).")));
			}

			@Override
			public void finished(String login) {
				ChinchulinesCore.LOGGER.info("Twitch: sesión iniciada como {}", login);
				onServer(server, conn, () -> source.sendSystemMessage(
						Component.literal("Twitch: sesión iniciada como " + login + ".").withStyle(ChatFormatting.GREEN)));
			}

			@Override
			public void failed(String reason) {
				ChinchulinesCore.LOGGER.warn("Twitch: no se pudo iniciar sesión: {}", reason);
				onServer(server, conn, () -> source.sendSystemMessage(
						Component.literal("Twitch: no se pudo iniciar sesión: " + reason).withStyle(ChatFormatting.RED)));
			}
		});
		source.sendSuccess(() -> Component.literal("Pidiendo un código a Twitch…").withStyle(ChatFormatting.GRAY), false);
		return 1;
	}

	private int logout(CommandSourceStack source) {
		TwitchConnection conn = requireConnection(source);
		if (conn == null) {
			return 0;
		}
		conn.logout();
		source.sendSuccess(() -> Component.literal("Sesión de Twitch cerrada.").withStyle(ChatFormatting.GRAY), true);
		return 1;
	}

	private int status(CommandSourceStack source) {
		TwitchConnection conn = requireConnection(source);
		if (conn == null) {
			return 0;
		}
		String account = conn.account().isEmpty() ? "—" : conn.account();
		String error = conn.lastError();
		source.sendSuccess(() -> Component.literal("Twitch: " + conn.status().label
				+ " | canal: " + conn.channel()
				+ " | cuenta: " + account
				+ " | en espera: " + pending.size()
				+ " | envío a Twitch: " + (config.toTwitch ? "sí" : "no")
				+ (error.isEmpty() ? "" : " | último error: " + error)), false);
		return 1;
	}

	private int toTwitchState(CommandSourceStack source) {
		boolean on = config.toTwitch;
		source.sendSuccess(() -> Component.literal(on
				? "El chat de Minecraft se envía a Twitch. Apágalo con /chinchulines twitch enviar off."
				: "El chat de Minecraft no se envía a Twitch. Actívalo con /chinchulines twitch enviar on."), false);
		return 1;
	}

	/** Cambia {@code toTwitch} en twitch.json, releyendo el archivo para no pisar cambios aún no recargados. */
	private int setToTwitch(CommandSourceStack source, boolean on) {
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendFailure(Component.literal("El puente con Twitch está desactivado en core.json."));
			return 0;
		}
		try {
			TwitchConfig onDisk = configs.load(ID, TwitchConfig.class);
			onDisk.toTwitch = on;
			configs.save(ID, onDisk);
		} catch (ConfigException e) {
			source.sendFailure(Component.literal(e.getMessage()));
			return 0;
		}
		config.toTwitch = on;
		if (!on && connection != null) {
			connection.clearOutbox(); // Lo que aún esperaba en la cola tampoco sale.
		}
		source.sendSuccess(() -> Component.literal(on
				? "El chat de Minecraft ahora se envía a Twitch."
				: "El chat de Minecraft ya no se envía a Twitch.").withStyle(ChatFormatting.GRAY), true);
		return 1;
	}

	/** Desde un jugador la ve solo él; desde la consola, todos (y sale en el log). */
	private int testAlert(CommandSourceStack source, AlertKind kind) {
		if (isOff(style(kind))) {
			source.sendFailure(Component.literal("Esa alerta está apagada en twitch.json."));
			return 0;
		}
		TwitchConnection.AlertEvent sample = new TwitchConnection.AlertEvent(kind, "", Map.of(
				"user", "Espectador", "tier", "1", "months", "12", "recipient", "OtroEspectador",
				"count", "5", "viewers", "42", "bits", "100"));
		ServerPlayer player = source.getPlayer();
		if (player != null) {
			showAlert(source.getServer(), sample, player);
		} else {
			queueAlert(source.getServer(), sample);
		}
		source.sendSuccess(() -> Component.literal(player != null ? "Alerta de prueba (solo para ti)." : "Alerta de prueba para todos.")
				.withStyle(ChatFormatting.GRAY), false);
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendSystemMessage(Component.literal("Ojo: el puente con Twitch está desactivado en core.json."));
		}
		return 1;
	}

	// --- Ayuda ---

	private static final int CHAT_WIDTH = 300; // Ancho útil del chat por defecto (320 px), con margen.
	private static final TextColor TWITCH = TextColor.fromRgb(0x9146FF);
	private static final TextColor TWITCH_LIGHT = TextColor.fromRgb(0xBF94FF);

	/** {@code /twitch ayuda}: los comandos de Twitch, y los de administración solo para ops. */
	private int help(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		boolean admin = source.hasPermission(CoreCommands.PERMISSION_LEVEL);
		boolean enabled = ChinchulinesCore.isEnabled(ID);
		MutableComponent text = Component.empty();

		text.append(header("Twitch · Comandos", player != null));
		if (!enabled) {
			text.append("\n").append(Component.literal(" Twitch está desactivado en este servidor.").withStyle(ChatFormatting.RED));
		}
		if (player != null && enabled) {
			boolean chatOn = !hidden.contains(player.getUUID());
			boolean alertsOn = !alertsOff.contains(player.getUUID());
			text.append("\n").append(Component.literal(" Tu chat: ").withStyle(ChatFormatting.GRAY))
					.append(state(chatOn, "visible", "oculto"))
					.append(Component.literal("  ·  ").withStyle(ChatFormatting.DARK_GRAY))
					.append(Component.literal("Tus alertas: ").withStyle(ChatFormatting.GRAY))
					.append(state(alertsOn, "activadas", "apagadas"));
		}

		text.append("\n\n").append(section("Para todos", null));
		text.append(entry("/twitch", "/twitch ", "Mostrar u ocultar el chat de Twitch",
				"/twitch [on|off]\nSolo cambia lo que ves tú. Se recuerda."));
		text.append(entry("/twitch alertas", "/twitch alertas ", "Activar o apagar las alertas",
				"/twitch alertas [on|off]\nTitles de follows, subs, raids y bits. Se recuerda."));

		if (admin) {
			text.append("\n\n").append(section("Administración", "/chinchulines twitch …"));
			if (enabled) {
				String bot = connection == null ? "sin configurar"
						: connection.status().label + (connection.account().isEmpty() ? "" : " como " + connection.account());
				text.append("\n").append(Component.literal(" Bot: ").withStyle(ChatFormatting.GRAY))
						.append(Component.literal(bot).withStyle(ChatFormatting.WHITE))
						.append(Component.literal("  ·  ").withStyle(ChatFormatting.DARK_GRAY))
						.append(Component.literal("Envío: ").withStyle(ChatFormatting.GRAY))
						.append(state(config.toTwitch, "sí", "no"));
			}
			String base = "/chinchulines twitch ";
			text.append(entry("status", base + "status", "Estado de la conexión",
					base + "status\nConexión, cuenta del bot, canal y último error."));
			text.append(entry("enviar on|off", base + "enviar ", "Mandar el chat de MC a Twitch",
					base + "enviar [on|off]\nSin on/off, dice cómo está. Al apagarlo se descarta lo que aún no salió."));
			text.append(entry("test <tipo>", base + "test ", "Probar una alerta",
					base + "test <follow|sub|resub|gift|giftbomb|raid|bits>\nDesde el juego solo la ves tú; desde la consola, todos."));
			text.append(entry("login", base + "login", "Vincular la cuenta del bot",
					base + "login\nDa un enlace y un código para twitch.tv/activate. Autorízalo con la cuenta del bot."));
			text.append(entry("logout", base + "logout", "Cerrar la sesión del bot",
					base + "logout\nCierra la sesión de Twitch y borra el token."));
		}

		if (player != null) {
			text.append("\n\n").append(Component.literal(" Pasa el ratón para ver más · clic para escribirlo.")
					.withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
		}
		text.append("\n").append(rule(CHAT_WIDTH, player != null));
		source.sendSystemMessage(text);
		return 1;
	}

	/** Línea de cabecera con el título centrado. */
	private static Component header(String title, boolean player) {
		Component label = Component.literal(" " + title + " ").withStyle(style -> style.withColor(TWITCH_LIGHT).withBold(true));
		int side = Math.max(TextWidth.SPACE, (CHAT_WIDTH - TextWidth.of(label)) / 2);
		return Component.empty().append(rule(side, player)).append(label).append(rule(side, player));
	}

	/** Raya horizontal: espacios tachados en el juego, guiones en la consola. */
	private static Component rule(int pixels, boolean player) {
		if (!player) {
			return Component.literal("-".repeat(Math.max(1, pixels / 6))).withStyle(ChatFormatting.DARK_GRAY);
		}
		return Component.literal(" ".repeat(Math.max(1, pixels / TextWidth.SPACE)))
				.withStyle(style -> style.withColor(TWITCH).withStrikethrough(true));
	}

	private static Component section(String title, String hint) {
		MutableComponent line = Component.literal(" " + title).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD);
		if (hint != null) {
			line.append(Component.literal("  " + hint).withStyle(style -> style.withBold(false).withColor(ChatFormatting.DARK_GRAY)));
		}
		return line;
	}

	/** Un comando: clic para escribirlo (nunca para ejecutarlo) y detalles al pasar el ratón. */
	private static Component entry(String label, String suggest, String description, String details) {
		Component hover = Component.literal(details).withStyle(ChatFormatting.GRAY)
				.append(Component.literal("\n\nClic para escribirlo").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
		return Component.literal("\n  ")
				.append(Component.literal(label).withStyle(style -> style.withColor(TWITCH_LIGHT)))
				.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal(description).withStyle(ChatFormatting.GRAY))
				.withStyle(style -> style
						.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, suggest))
						.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)));
	}

	private static Component state(boolean on, String yes, String no) {
		return Component.literal(on ? yes : no).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED);
	}

	private TwitchConnection requireConnection(CommandSourceStack source) {
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendFailure(Component.literal("El puente con Twitch está desactivado en core.json."));
		} else if (connection == null) {
			source.sendFailure(Component.literal("Faltan clientId y channel en twitch.json (después, /chinchulines reload)."));
		}
		return connection;
	}

	private static Component link(String url) {
		return Component.literal(url).withStyle(style -> style
				.withColor(ChatFormatting.AQUA)
				.withUnderlined(true)
				.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Clic para abrir"))));
	}

	private int setVisible(CommandSourceStack source, Boolean visible) throws CommandSyntaxException {
		return setPreference(source, hidden, visible, "Chat de Twitch visible.", "Chat de Twitch oculto. Vuelve a mostrarlo con /twitch.");
	}

	private int setAlerts(CommandSourceStack source, Boolean enabled) throws CommandSyntaxException {
		return setPreference(source, alertsOff, enabled, "Alertas de Twitch activadas.",
				"Alertas de Twitch apagadas. Vuelve a activarlas con /twitch alertas.");
	}

	/** {@code off}: quienes lo apagaron. {@code enable == null}: alternar. Se guarda en el mundo. */
	private int setPreference(CommandSourceStack source, Set<UUID> off, Boolean enable, String enabledMessage, String disabledMessage)
			throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendFailure(Component.literal("Twitch está desactivado en este servidor."));
			return 0;
		}
		UUID uuid = player.getUUID();
		boolean on = enable != null ? enable : off.contains(uuid);
		if (on) {
			off.remove(uuid);
		} else {
			off.add(uuid);
		}
		saveData();
		source.sendSuccess(() -> Component.literal(on ? enabledMessage : disabledMessage).withStyle(ChatFormatting.GRAY), false);
		return 1;
	}

	// --- Datos del mundo ---

	private void loadData(MinecraftServer server) {
		worldData = new ConfigManager(server.getWorldPath(LevelResource.ROOT).resolve(ChinchulinesCore.MOD_ID));
		hidden.clear();
		alertsOff.clear();
		dataBroken = false;
		try {
			TwitchData data = worldData.load(ID, TwitchData.class);
			readUuids(data.hidden, hidden);
			readUuids(data.alertsOff, alertsOff);
		} catch (ConfigException e) {
			dataBroken = true;
			ChinchulinesCore.LOGGER.error("{} — no se guardarán cambios de /twitch hasta arreglarlo", e.getMessage());
		}
	}

	private void saveData() {
		if (worldData == null || dataBroken) {
			return;
		}
		TwitchData data = new TwitchData();
		hidden.forEach(uuid -> data.hidden.add(uuid.toString()));
		alertsOff.forEach(uuid -> data.alertsOff.add(uuid.toString()));
		try {
			worldData.save(ID, data);
		} catch (ConfigException e) {
			ChinchulinesCore.LOGGER.error(e.getMessage());
		}
	}

	private static void readUuids(List<String> ids, Set<UUID> into) {
		if (ids == null) {
			return;
		}
		for (String id : ids) {
			try {
				into.add(UUID.fromString(id));
			} catch (IllegalArgumentException ignored) {
				// UUID inválido escrito a mano: se ignora.
			}
		}
	}
}
