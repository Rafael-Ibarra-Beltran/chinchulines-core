package com.chinchulines.core.features.twitch;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Token de la cuenta que lee y escribe el chat: inicio de sesión con Device Code Flow (app de
 * tipo «Public», sin secreto), validación y refresh. Guarda el token en {@code twitch-token.json}.
 *
 * <p>Solo se usa desde el hilo de red de {@link TwitchConnection}.
 */
final class TwitchAuth {
	static final Duration TIMEOUT = Duration.ofSeconds(10);
	private static final String TOKEN_FILE = "twitch-token";
	/** {@code moderator:read:followers}: alertas de follow (la cuenta del bot es mod del canal). */
	private static final String SCOPES = "user:read:chat user:write:chat moderator:read:followers";

	record DeviceCode(String deviceCode, String userCode, String url, int expiresIn, int interval) {
	}

	record Validation(String clientId, String userId, String login, long expiresIn, Set<String> scopes) {
	}

	/** Twitch rechazó la petición de forma definitiva (código denegado, client ID inválido…). */
	static final class AuthException extends Exception {
		AuthException(String message) {
			super(message);
		}
	}

	private final HttpClient http;
	private final String clientId;
	private final ConfigManager files;
	private final Path tokenPath;
	private TwitchTokens tokens;

	TwitchAuth(HttpClient http, String clientId, Path configDir) {
		this.http = http;
		this.clientId = clientId;
		this.files = new ConfigManager(configDir);
		this.tokenPath = configDir.resolve(TOKEN_FILE + ".json");
	}

	boolean hasTokens() {
		String access = tokens().accessToken;
		return access != null && !access.isBlank();
	}

	String accessToken() {
		return tokens().accessToken;
	}

	/** {@code GET /oauth2/validate}. Devuelve {@code null} si el token ya no sirve. */
	Validation validate() throws IOException, InterruptedException {
		HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("https://id.twitch.tv/oauth2/validate"))
				.timeout(TIMEOUT)
				.header("Authorization", "OAuth " + accessToken())
				.GET()
				.build(), HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() == 401) {
			return null;
		}
		JsonObject body = parse(response);
		Set<String> scopes = new HashSet<>();
		if (body.get("scopes") instanceof JsonArray array) {
			array.forEach(scope -> scopes.add(scope.getAsString()));
		}
		return new Validation(str(body, "client_id"), str(body, "user_id"), str(body, "login"), num(body, "expires_in"), scopes);
	}

	/** Cambia el refresh token por un token nuevo. {@code false} si Twitch lo rechaza: hay que volver a iniciar sesión. */
	boolean refresh() throws IOException, InterruptedException {
		String refreshToken = tokens().refreshToken;
		if (refreshToken == null || refreshToken.isBlank()) {
			return false;
		}
		HttpResponse<String> response = post("https://id.twitch.tv/oauth2/token", Map.of(
				"client_id", clientId,
				"grant_type", "refresh_token",
				"refresh_token", refreshToken));
		if (response.statusCode() == 400 || response.statusCode() == 401) {
			return false;
		}
		store(parse(response));
		return true;
	}

	/** Pide un código para que el usuario autorice la app en twitch.tv/activate. */
	DeviceCode startLogin() throws IOException, InterruptedException, AuthException {
		HttpResponse<String> response = post("https://id.twitch.tv/oauth2/device", Map.of("client_id", clientId, "scopes", SCOPES));
		if (response.statusCode() != 200) {
			throw new AuthException(error(response));
		}
		JsonObject body = parse(response);
		return new DeviceCode(str(body, "device_code"), str(body, "user_code"), str(body, "verification_uri"),
				(int) num(body, "expires_in"), (int) Math.max(1, num(body, "interval")));
	}

	/** {@code true} si el usuario ya autorizó (el token queda guardado); {@code false} si todavía no. */
	boolean pollLogin(DeviceCode code) throws IOException, InterruptedException, AuthException {
		HttpResponse<String> response = post("https://id.twitch.tv/oauth2/token", Map.of(
				"client_id", clientId,
				"scopes", SCOPES,
				"device_code", code.deviceCode(),
				"grant_type", "urn:ietf:params:oauth:grant-type:device_code"));
		if (response.statusCode() == 200) {
			store(parse(response));
			return true;
		}
		String error = error(response);
		if (error.equals("authorization_pending") || error.equals("slow_down")) {
			return false;
		}
		throw new AuthException(error);
	}

	void logout() throws IOException {
		tokens = new TwitchTokens();
		Files.deleteIfExists(tokenPath);
	}

	/** Se lee sin {@link ConfigManager#load}, que reescribe el archivo y le quitaría los permisos restringidos. */
	private TwitchTokens tokens() {
		if (tokens == null) {
			tokens = new TwitchTokens();
			if (Files.exists(tokenPath)) {
				try {
					TwitchTokens loaded = new Gson().fromJson(Files.readString(tokenPath, UTF_8), TwitchTokens.class);
					if (loaded != null) {
						tokens = loaded;
					}
				} catch (IOException | JsonParseException e) {
					ChinchulinesCore.LOGGER.error("Twitch: no se pudo leer {}: {}", tokenPath.getFileName(), e.getMessage());
				}
			}
		}
		return tokens;
	}

	/** Guarda el token nuevo. El refresh token es de un solo uso: hay que guardar siempre el último. */
	private void store(JsonObject body) {
		TwitchTokens fresh = new TwitchTokens();
		fresh.accessToken = str(body, "access_token");
		fresh.refreshToken = str(body, "refresh_token");
		tokens = fresh;
		try {
			files.save(TOKEN_FILE, fresh);
			Files.setPosixFilePermissions(tokenPath, PosixFilePermissions.fromString("rw-------"));
		} catch (ConfigException e) {
			ChinchulinesCore.LOGGER.error("Twitch: {}", e.getMessage());
		} catch (UnsupportedOperationException | IOException ignored) {
			// Sistema de archivos sin permisos POSIX: el token queda con los permisos por defecto.
		}
	}

	private HttpResponse<String> post(String url, Map<String, String> form) throws IOException, InterruptedException {
		String body = form.entrySet().stream()
				.map(entry -> URLEncoder.encode(entry.getKey(), UTF_8) + "=" + URLEncoder.encode(entry.getValue(), UTF_8))
				.collect(Collectors.joining("&"));
		return http.send(HttpRequest.newBuilder(URI.create(url))
				.timeout(TIMEOUT)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(body))
				.build(), HttpResponse.BodyHandlers.ofString());
	}

	/** Cuerpo JSON de una respuesta correcta (2xx); cualquier otra cosa es un {@link IOException}. */
	static JsonObject parse(HttpResponse<String> response) throws IOException {
		if (response.statusCode() / 100 != 2) {
			throw new IOException("HTTP " + response.statusCode() + ": " + error(response));
		}
		try {
			return JsonParser.parseString(response.body()).getAsJsonObject();
		} catch (JsonParseException | IllegalStateException e) {
			throw new IOException("respuesta inválida de Twitch", e);
		}
	}

	/** El campo {@code message} de un error de Twitch, o el código HTTP. */
	static String error(HttpResponse<String> response) {
		try {
			String message = str(JsonParser.parseString(response.body()).getAsJsonObject(), "message");
			if (!message.isEmpty()) {
				return message;
			}
		} catch (JsonParseException | IllegalStateException ignored) {
			// No era JSON.
		}
		return "HTTP " + response.statusCode();
	}

	static String str(JsonObject object, String key) {
		JsonElement element = object.get(key);
		return element == null || element.isJsonNull() ? "" : element.getAsString();
	}

	static long num(JsonObject object, String key) {
		JsonElement element = object.get(key);
		return element == null || element.isJsonNull() ? 0 : element.getAsLong();
	}

	static boolean bool(JsonObject object, String key) {
		JsonElement element = object.get(key);
		return element != null && element.isJsonPrimitive() && element.getAsBoolean();
	}

	static JsonObject obj(JsonObject object, String key) {
		JsonElement element = object.get(key);
		return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
	}
}
