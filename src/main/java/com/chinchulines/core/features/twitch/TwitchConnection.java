package com.chinchulines.core.features.twitch;

import com.chinchulines.core.ChinchulinesCore;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static com.chinchulines.core.features.twitch.TwitchAuth.TIMEOUT;
import static com.chinchulines.core.features.twitch.TwitchAuth.num;
import static com.chinchulines.core.features.twitch.TwitchAuth.obj;
import static com.chinchulines.core.features.twitch.TwitchAuth.str;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.HOURS;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * Conexión con un canal de Twitch: lee el chat por EventSub (WebSocket) y publica por Helix, con
 * la cuenta de {@code twitch-token.json}.
 *
 * <p>Todo el estado vive en un único hilo propio ({@link #net}), así que no hace falta sincronizar
 * nada. Los avisos salen por {@link Listener} desde ese hilo: quien los recibe debe pasarlos al hilo
 * del servidor. Solo {@link #status}, {@link #account} y {@link #lastError} se leen desde fuera.
 */
final class TwitchConnection {
	private static final String EVENTSUB_URL = "wss://eventsub.wss.twitch.tv/ws?keepalive_timeout_seconds=30";
	private static final String HELIX = "https://api.twitch.tv/helix/";
	private static final String FOLLOWERS_SCOPE = "moderator:read:followers";
	/** Lo que se pide a Twitch. Las que piden un permiso extra son opcionales: si fallan, el chat sigue. */
	private static final List<Subscription> SUBSCRIPTIONS = List.of(
			new Subscription("channel.chat.message", "1", "user_id", null),
			new Subscription("channel.chat.message_delete", "1", "user_id", null),
			new Subscription("channel.chat.clear_user_messages", "1", "user_id", null),
			new Subscription("channel.chat.clear", "1", "user_id", null),
			new Subscription("channel.chat.notification", "1", "user_id", null),
			new Subscription("channel.follow", "2", "moderator_user_id", FOLLOWERS_SCOPE));
	/** El token se valida cada hora (Twitch lo exige): se refresca si caducaría antes de la siguiente validación. */
	private static final long REFRESH_MARGIN_S = 65 * 60;
	private static final long SEND_INTERVAL_MS = 1100;
	private static final int MAX_OUTBOX = 30;
	private static final int MAX_MESSAGE_LENGTH = 500;
	private static final int FIRST_BACKOFF_S = 5;
	private static final int MAX_BACKOFF_S = 300;
	private static final int SEEN_IDS = 100;

	enum Status {
		CONNECTING("conectando"),
		CONNECTED("conectado"),
		RECONNECTING("reconectando"),
		NEEDS_LOGIN("falta iniciar sesión"),
		FAILED("error de configuración");

		final String label;

		Status(String label) {
			this.label = label;
		}
	}

	record ChatMessage(String id, String userId, String login, String name, String color, String text) {
	}

	enum AlertKind {
		FOLLOW, SUB, RESUB, GIFT, GIFT_BOMB, RAID, BITS
	}

	/** Un evento del canal para mostrar en pantalla. {@code vars}: valores de las variables {@code ${…}} de su plantilla. */
	record AlertEvent(AlertKind kind, String userId, Map<String, String> vars) {
	}

	/** {@code scope}: permiso extra que necesita (null = ninguno); si falta, la suscripción se salta. */
	private record Subscription(String type, String version, String userField, String scope) {
	}

	/** Avisos del chat de Twitch. Se llaman desde el hilo de red. */
	interface Listener {
		void onMessage(ChatMessage message);

		void onDelete(String messageId);

		void onClearUser(String userId);

		void onClearChat();

		void onAlert(AlertEvent alert);
	}

	/** Progreso de {@link #login}. Se llama desde el hilo de red. */
	interface LoginCallback {
		void started(String url, String code, int expiresInSeconds);

		void finished(String login);

		void failed(String reason);
	}

	@FunctionalInterface
	private interface Task {
		void run() throws IOException, InterruptedException;
	}

	private final String clientId;
	private final String channel;
	private final HttpClient http;
	private final ScheduledThreadPoolExecutor net;
	private final TwitchAuth auth;
	private Listener listener;

	private volatile boolean closed;
	private volatile Status status = Status.CONNECTING;
	private volatile String account = "";
	private volatile String lastError = "";

	// Solo en el hilo de red.
	private String botId = "";
	private String broadcasterId = "";
	private Set<String> scopes = Set.of();
	private Socket current;
	private Socket next;
	private long lastMessageAt;
	private int keepaliveSeconds = 30;
	private int backoffSeconds = FIRST_BACKOFF_S;
	private ScheduledFuture<?> reconnectTask;
	private ScheduledFuture<?> loginTask;
	private final Set<String> seen = new LinkedHashSet<>();
	private final Deque<String> outbox = new ArrayDeque<>();
	private boolean draining;
	private long nextSendAt;

	TwitchConnection(String clientId, String channel, Path configDir) {
		this.clientId = clientId;
		this.channel = channel;
		this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
		this.net = new ScheduledThreadPoolExecutor(1, runnable -> {
			Thread thread = new Thread(runnable, "Chinchulines Twitch");
			thread.setDaemon(true);
			return thread;
		});
		net.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
		net.setRemoveOnCancelPolicy(true);
		this.auth = new TwitchAuth(http, clientId, configDir);
	}

	void start(Listener listener) {
		this.listener = listener;
		post(this::connect);
		net.scheduleWithFixedDelay(guarded(this::watchdog), 5, 5, SECONDS);
		net.scheduleWithFixedDelay(guarded(this::checkToken), 1, 1, HOURS);
	}

	/** Corta todo al momento, sin esperar a nada: se puede llamar desde el hilo del servidor. */
	void close() {
		closed = true;
		net.shutdownNow();
		http.shutdownNow();
	}

	boolean matches(String clientId, String channel) {
		return this.clientId.equals(clientId) && this.channel.equals(channel);
	}

	String channel() {
		return channel;
	}

	Status status() {
		return status;
	}

	String account() {
		return account;
	}

	String lastError() {
		return lastError;
	}

	/** Publica un mensaje en el chat de Twitch (en cola, como mucho uno cada {@value #SEND_INTERVAL_MS} ms). */
	void send(String text) {
		post(() -> {
			if (status != Status.CONNECTED) {
				return;
			}
			if (outbox.size() >= MAX_OUTBOX) {
				outbox.pollFirst();
				ChinchulinesCore.LOGGER.warn("Twitch: demasiados mensajes en cola; se descartó el más viejo");
			}
			outbox.addLast(text);
			if (!draining) {
				draining = true;
				net.schedule(guarded(this::drain), Math.max(0, nextSendAt - System.currentTimeMillis()), MILLISECONDS);
			}
		});
	}

	/** Descarta lo que aún no se publicó (al apagar el envío a Twitch). */
	void clearOutbox() {
		post(outbox::clear);
	}

	/** Inicia sesión con Device Code Flow. Al terminar bien, guarda el token y reconecta. */
	void login(LoginCallback callback) {
		post(() -> {
			cancel(loginTask);
			TwitchAuth.DeviceCode code;
			try {
				code = auth.startLogin();
			} catch (TwitchAuth.AuthException e) {
				callback.failed("Twitch rechazó la petición (" + e.getMessage() + "). ¿El clientId es de una app de tipo Public?");
				return;
			} catch (IOException e) {
				callback.failed("no se pudo contactar con Twitch (" + e.getMessage() + ")");
				return;
			}
			callback.started(code.url(), code.userCode(), code.expiresIn());
			long deadline = System.nanoTime() + SECONDS.toNanos(code.expiresIn());
			loginTask = net.scheduleWithFixedDelay(guarded(() -> pollLogin(code, deadline, callback)),
					code.interval(), code.interval(), SECONDS);
		});
	}

	void logout() {
		post(() -> {
			cancel(loginTask);
			auth.logout();
			account = "";
			needLogin("se cerró la sesión");
		});
	}

	private void pollLogin(TwitchAuth.DeviceCode code, long deadline, LoginCallback callback) throws InterruptedException {
		try {
			if (System.nanoTime() > deadline) {
				cancel(loginTask);
				callback.failed("el código caducó; vuelve a ejecutar el comando");
				return;
			}
			if (!auth.pollLogin(code)) {
				return;
			}
		} catch (TwitchAuth.AuthException e) {
			cancel(loginTask);
			callback.failed(e.getMessage());
			return;
		} catch (IOException e) {
			return; // Se reintenta en la siguiente vuelta.
		}
		cancel(loginTask);
		cancel(reconnectTask);
		backoffSeconds = FIRST_BACKOFF_S;
		status = Status.CONNECTING;
		connect();
		callback.finished(account);
	}

	private void connect() throws InterruptedException {
		reconnectTask = null;
		closeSockets();
		try {
			if (!authenticate()) {
				return;
			}
			String id = userId(channel);
			if (id == null) {
				fail("el canal «" + channel + "» no existe en Twitch; revisa twitch.json");
				return;
			}
			broadcasterId = id;
			openSocket(EVENTSUB_URL, false);
		} catch (IOException e) {
			retry("sin conexión con Twitch (" + e.getMessage() + ")");
		}
	}

	/** Valida el token y lo refresca si hace falta. {@code false} si hay que volver a iniciar sesión (ya avisado). */
	private boolean authenticate() throws IOException, InterruptedException {
		if (!auth.hasTokens()) {
			needLogin("no hay sesión iniciada");
			return false;
		}
		TwitchAuth.Validation validation = auth.validate();
		if (validation == null || validation.expiresIn() < REFRESH_MARGIN_S) {
			if (!auth.refresh()) {
				needLogin("la sesión caducó o se revocó");
				return false;
			}
			validation = auth.validate();
		}
		if (validation == null) {
			needLogin("Twitch rechazó el token");
			return false;
		}
		if (!validation.clientId().equals(clientId)) {
			needLogin("la sesión es de otra app (cambió el clientId)");
			return false;
		}
		botId = validation.userId();
		account = validation.login();
		scopes = validation.scopes();
		return true;
	}

	private void checkToken() throws IOException, InterruptedException {
		if (status == Status.CONNECTED) {
			authenticate();
		}
	}

	private String userId(String login) throws IOException, InterruptedException {
		JsonArray data = TwitchAuth.parse(helix("GET", "users?login=" + URLEncoder.encode(login, UTF_8), null)).getAsJsonArray("data");
		return data == null || data.size() == 0 ? null : str(data.get(0).getAsJsonObject(), "id");
	}

	private void openSocket(String url, boolean reconnect) {
		Socket socket = new Socket();
		if (reconnect) {
			if (next != null) {
				next.abort();
			}
			next = socket;
		} else {
			closeSockets();
			current = socket;
		}
		lastMessageAt = System.nanoTime();
		http.newWebSocketBuilder()
				.connectTimeout(TIMEOUT)
				.buildAsync(URI.create(url), socket)
				.whenComplete((webSocket, error) -> {
					if (error != null) {
						post(() -> handleClosed(socket, error.toString()));
					}
				});
	}

	private void closeSockets() {
		if (current != null) {
			current.abort();
			current = null;
		}
		if (next != null) {
			next.abort();
			next = null;
		}
	}

	private void handleText(Socket socket, String text) throws IOException, InterruptedException {
		if (socket != current && socket != next) {
			return;
		}
		lastMessageAt = System.nanoTime();
		JsonObject root = JsonParser.parseString(text).getAsJsonObject();
		JsonObject metadata = obj(root, "metadata");
		JsonObject payload = obj(root, "payload");
		switch (str(metadata, "message_type")) {
			case "session_welcome" -> welcome(socket, obj(payload, "session"));
			case "notification" -> notification(str(metadata, "message_id"), str(metadata, "subscription_type"), obj(payload, "event"));
			case "session_reconnect" -> openSocket(str(obj(payload, "session"), "reconnect_url"), true);
			case "revocation" -> needLogin("Twitch canceló la suscripción (" + str(obj(payload, "subscription"), "status") + ")");
			default -> {
				// session_keepalive: basta con haber actualizado lastMessageAt.
			}
		}
	}

	private void welcome(Socket socket, JsonObject session) throws IOException, InterruptedException {
		keepaliveSeconds = (int) Math.max(10, num(session, "keepalive_timeout_seconds"));
		if (socket == next) {
			// Reconexión pedida por Twitch: las suscripciones pasan solas a la conexión nueva.
			Socket old = current;
			current = socket;
			next = null;
			if (old != null) {
				old.abort();
			}
			return;
		}
		// Twitch cierra la conexión si no hay ninguna suscripción a los 10 s del welcome.
		for (Subscription subscription : SUBSCRIPTIONS) {
			String type = subscription.type();
			if (subscription.scope() != null && !scopes.contains(subscription.scope())) {
				ChinchulinesCore.LOGGER.warn("Twitch: falta el permiso {} para {}; vuelve a hacer /chinchulines twitch login",
						subscription.scope(), type);
				continue;
			}
			JsonObject condition = new JsonObject();
			condition.addProperty("broadcaster_user_id", broadcasterId);
			condition.addProperty(subscription.userField(), botId);
			JsonObject transport = new JsonObject();
			transport.addProperty("method", "websocket");
			transport.addProperty("session_id", str(session, "id"));
			JsonObject body = new JsonObject();
			body.addProperty("type", type);
			body.addProperty("version", subscription.version());
			body.add("condition", condition);
			body.add("transport", transport);

			HttpResponse<String> response = helix("POST", "eventsub/subscriptions", body);
			if (response.statusCode() == 401) {
				needLogin("Twitch rechazó el token");
				return;
			}
			if (response.statusCode() != 202 && response.statusCode() != 409) {
				if (subscription.scope() != null) {
					ChinchulinesCore.LOGGER.warn("Twitch: no se pudo suscribir a {} ({}); el resto sigue funcionando", type, TwitchAuth.error(response));
					continue;
				}
				retry("no se pudo suscribir a " + type + " (" + TwitchAuth.error(response) + ")");
				return;
			}
		}
		status = Status.CONNECTED;
		lastError = "";
		backoffSeconds = FIRST_BACKOFF_S;
		ChinchulinesCore.LOGGER.info("Twitch: conectado al chat de {} como {}", channel, account);
	}

	private void notification(String id, String type, JsonObject event) {
		// Twitch puede repetir un aviso: se recuerdan los últimos ids.
		if (!seen.add(id)) {
			return;
		}
		if (seen.size() > SEEN_IDS) {
			Iterator<String> oldest = seen.iterator();
			oldest.next();
			oldest.remove();
		}
		switch (type) {
			case "channel.chat.message" -> {
				String chatter = str(event, "chatter_user_id");
				String source = str(event, "source_broadcaster_user_id");
				// Lo que publica la propia cuenta (el chat de Minecraft y los avisos del bot) no vuelve al juego,
				// y en un chat compartido solo cuenta lo que se escribe en este canal.
				if (chatter.equals(botId) || (!source.isEmpty() && !source.equals(broadcasterId))) {
					return;
				}
				listener.onMessage(new ChatMessage(str(event, "message_id"), chatter, str(event, "chatter_user_login"),
						str(event, "chatter_user_name"), str(event, "color"), str(obj(event, "message"), "text")));
				long bits = num(obj(event, "cheer"), "bits");
				if (bits > 0) {
					alert(AlertKind.BITS, chatter, "user", chatterName(event), "bits", String.valueOf(bits));
				}
			}
			case "channel.chat.notification" -> chatNotification(event);
			case "channel.follow" -> alert(AlertKind.FOLLOW, str(event, "user_id"), "user", name(event, "user"));
			case "channel.chat.message_delete" -> listener.onDelete(str(event, "message_id"));
			case "channel.chat.clear_user_messages" -> listener.onClearUser(str(event, "target_user_id"));
			case "channel.chat.clear" -> listener.onClearChat();
			default -> {
			}
		}
	}

	/** Subs, resubs, subs regaladas y raids: llegan como avisos del chat (no necesitan el token del canal). */
	private void chatNotification(JsonObject event) {
		String source = str(event, "source_broadcaster_user_id");
		if (!source.isEmpty() && !source.equals(broadcasterId)) {
			return; // Chat compartido: el evento es de otro canal.
		}
		String userId = str(event, "chatter_user_id");
		String user = chatterName(event);
		switch (str(event, "notice_type")) {
			case "sub" -> alert(AlertKind.SUB, userId, "user", user, "tier", tier(obj(event, "sub")));
			case "resub" -> {
				JsonObject resub = obj(event, "resub");
				alert(AlertKind.RESUB, userId, "user", user, "tier", tier(resub), "months", String.valueOf(num(resub, "cumulative_months")));
			}
			case "sub_gift" -> {
				JsonObject gift = obj(event, "sub_gift");
				// Las de un regalo en bloque ya las cubre el aviso community_sub_gift.
				if (str(gift, "community_gift_id").isEmpty()) {
					alert(AlertKind.GIFT, userId, "user", user, "recipient", name(gift, "recipient_user"));
				}
			}
			case "community_sub_gift" ->
					alert(AlertKind.GIFT_BOMB, userId, "user", user, "count", String.valueOf(num(obj(event, "community_sub_gift"), "total")));
			case "raid" -> {
				JsonObject raid = obj(event, "raid");
				alert(AlertKind.RAID, str(raid, "user_id"), "user", name(raid, "user"), "viewers", String.valueOf(num(raid, "viewer_count")));
			}
			default -> {
				// shared_chat_*, announcement, etc.: sin alerta.
			}
		}
	}

	/** {@code pairs}: nombre y valor de cada variable, alternados. */
	private void alert(AlertKind kind, String userId, String... pairs) {
		Map<String, String> vars = new HashMap<>();
		for (int i = 0; i + 1 < pairs.length; i += 2) {
			vars.put(pairs[i], pairs[i + 1]);
		}
		listener.onAlert(new AlertEvent(kind, userId, Map.copyOf(vars)));
	}

	private static String chatterName(JsonObject event) {
		return TwitchAuth.bool(event, "chatter_is_anonymous") ? "Anónimo" : name(event, "chatter_user");
	}

	/** {@code <prefix>_name} (nombre visible) o, si falta, {@code <prefix>_login}. */
	private static String name(JsonObject object, String prefix) {
		String name = str(object, prefix + "_name");
		return name.isEmpty() ? str(object, prefix + "_login") : name;
	}

	private static String tier(JsonObject sub) {
		if (TwitchAuth.bool(sub, "is_prime")) {
			return "Prime";
		}
		return switch (str(sub, "sub_tier")) {
			case "2000" -> "2";
			case "3000" -> "3";
			default -> "1";
		};
	}

	private void handleClosed(Socket socket, String reason) {
		if (socket == next) {
			next = null;
			return;
		}
		if (socket != current) {
			return;
		}
		current = null;
		retry("se perdió la conexión (" + reason + ")");
	}

	private void watchdog() {
		if (current != null && System.nanoTime() - lastMessageAt > SECONDS.toNanos(keepaliveSeconds + 10L)) {
			retry("Twitch dejó de responder");
		}
	}

	private void drain() throws IOException, InterruptedException {
		long wait = SEND_INTERVAL_MS;
		try {
			String text = outbox.pollFirst();
			if (text != null && status == Status.CONNECTED) {
				wait = Math.max(wait, sendNow(text));
			}
		} finally {
			nextSendAt = System.currentTimeMillis() + wait;
			draining = !outbox.isEmpty();
			if (draining) {
				net.schedule(guarded(this::drain), wait, MILLISECONDS);
			}
		}
	}

	/** Publica un mensaje. Devuelve cuántos ms esperar antes del siguiente. */
	private long sendNow(String text) throws IOException, InterruptedException {
		JsonObject body = new JsonObject();
		body.addProperty("broadcaster_id", broadcasterId);
		body.addProperty("sender_id", botId);
		body.addProperty("message", truncate(text));
		HttpResponse<String> response = helix("POST", "chat/messages", body);
		if (response.statusCode() == 429) {
			ChinchulinesCore.LOGGER.warn("Twitch: límite de envío alcanzado; se descartó un mensaje");
			long resetAt = response.headers().firstValueAsLong("Ratelimit-Reset").orElse(0) * 1000;
			return resetAt - System.currentTimeMillis();
		}
		if (response.statusCode() == 401) {
			needLogin("Twitch rechazó el token");
			return 0;
		}
		JsonArray data = TwitchAuth.parse(response).getAsJsonArray("data");
		if (data != null && data.size() > 0) {
			JsonObject result = data.get(0).getAsJsonObject();
			if (!result.has("is_sent") || !result.get("is_sent").getAsBoolean()) {
				ChinchulinesCore.LOGGER.info("Twitch no publicó un mensaje: {}", str(obj(result, "drop_reason"), "message"));
			}
		}
		return 0;
	}

	/** Llama a la API Helix; si el token caducó, lo refresca y reintenta una vez. */
	private HttpResponse<String> helix(String method, String path, JsonObject body) throws IOException, InterruptedException {
		for (int attempt = 0; ; attempt++) {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(HELIX + path))
					.timeout(TIMEOUT)
					.header("Authorization", "Bearer " + auth.accessToken())
					.header("Client-Id", clientId);
			if (body == null) {
				request.method(method, HttpRequest.BodyPublishers.noBody());
			} else {
				request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body.toString()));
			}
			HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 401 || attempt > 0 || !auth.refresh()) {
				return response;
			}
		}
	}

	private void needLogin(String reason) {
		closeSockets();
		cancel(reconnectTask);
		reconnectTask = null;
		if (status != Status.NEEDS_LOGIN) {
			ChinchulinesCore.LOGGER.warn("Twitch: {}. Inicia sesión con /chinchulines twitch login", reason);
		}
		status = Status.NEEDS_LOGIN;
		lastError = reason;
	}

	private void fail(String reason) {
		closeSockets();
		ChinchulinesCore.LOGGER.error("Twitch: {}", reason);
		status = Status.FAILED;
		lastError = reason;
	}

	private void retry(String reason) {
		closeSockets();
		lastError = reason;
		if (reconnectTask != null) {
			return;
		}
		ChinchulinesCore.LOGGER.warn("Twitch: {}; reintento en {} s", reason, backoffSeconds);
		status = Status.RECONNECTING;
		reconnectTask = net.schedule(guarded(this::connect), backoffSeconds, SECONDS);
		backoffSeconds = Math.min(backoffSeconds * 2, MAX_BACKOFF_S);
	}

	/** Ejecuta en el hilo de red. Si la conexión ya se cerró, no hace nada. */
	private void post(Task task) {
		try {
			net.execute(guarded(task));
		} catch (RejectedExecutionException ignored) {
			// Cerrada.
		}
	}

	private Runnable guarded(Task task) {
		return () -> {
			if (closed) {
				return;
			}
			try {
				task.run();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (IOException e) {
				if (!closed) {
					lastError = e.toString();
					ChinchulinesCore.LOGGER.warn("Twitch: {}", e.toString());
				}
			} catch (RuntimeException e) {
				if (!closed) {
					ChinchulinesCore.LOGGER.error("Twitch: error inesperado", e);
				}
			}
		};
	}

	private static void cancel(ScheduledFuture<?> task) {
		if (task != null) {
			task.cancel(false);
		}
	}

	private static String truncate(String text) {
		return text.codePointCount(0, text.length()) <= MAX_MESSAGE_LENGTH
				? text
				: text.substring(0, text.offsetByCodePoints(0, MAX_MESSAGE_LENGTH));
	}

	/** Una conexión WebSocket. Junta los mensajes que llegan por partes y los pasa al hilo de red. */
	private final class Socket implements WebSocket.Listener {
		private final StringBuilder buffer = new StringBuilder();
		private volatile WebSocket webSocket;
		private volatile boolean aborted;

		@Override
		public void onOpen(WebSocket webSocket) {
			this.webSocket = webSocket;
			if (aborted) {
				webSocket.abort();
				return;
			}
			webSocket.request(1);
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			buffer.append(data);
			if (last) {
				String text = buffer.toString();
				buffer.setLength(0);
				post(() -> handleText(this, text));
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			post(() -> handleClosed(this, "código " + statusCode + (reason.isEmpty() ? "" : ", " + reason)));
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			post(() -> handleClosed(this, error.toString()));
		}

		void abort() {
			aborted = true;
			WebSocket socket = webSocket;
			if (socket != null) {
				socket.abort();
			}
		}
	}
}
