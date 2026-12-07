package com.chinchulines.core.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Lee y escribe archivos JSON en {@code config/chinchulinescore/}.
 *
 * <p>Las clases de config deben tener constructor sin argumentos y valores por defecto en
 * los campos: así Gson rellena las claves que falten en el archivo. No usar records.
 */
public final class ConfigManager {
	// disableHtmlEscaping: sin esto Gson escribiría '<' como < y rompería los tags de formato.
	private static final Gson GSON = new GsonBuilder()
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	private final Path directory;

	public ConfigManager(Path directory) {
		this.directory = directory;
	}

	/**
	 * Carga {@code <name>.json}. Si no existe, lo crea con los valores por defecto. Si existe y es
	 * válido, lo reescribe para añadir las claves nuevas. Si está roto, lanza la excepción y
	 * <b>no</b> toca el archivo.
	 */
	public <T> T load(String name, Class<T> type) throws ConfigException {
		Path file = path(name);

		if (Files.notExists(file)) {
			T defaults = newInstance(type);
			save(name, defaults);
			return defaults;
		}

		T loaded;
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			loaded = GSON.fromJson(reader, type);
		} catch (IOException | JsonParseException e) {
			throw new ConfigException("No se pudo leer " + file.getFileName() + ": " + rootMessage(e), e);
		}
		if (loaded == null) {
			throw new ConfigException(file.getFileName() + " está vacío");
		}

		save(name, loaded);
		return loaded;
	}

	public void save(String name, Object value) throws ConfigException {
		Path file = path(name);
		try {
			Files.createDirectories(directory);
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(value) + System.lineSeparator(), StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new ConfigException("No se pudo guardar " + file.getFileName() + ": " + e.getMessage(), e);
		}
	}

	private Path path(String name) {
		return directory.resolve(name + ".json");
	}

	private static <T> T newInstance(Class<T> type) throws ConfigException {
		try {
			return type.getDeclaredConstructor().newInstance();
		} catch (InstantiationException | IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
			throw new ConfigException("La clase de config " + type.getName() + " necesita un constructor sin argumentos", e);
		}
	}

	private static String rootMessage(Throwable e) {
		Throwable cause = e;
		while (cause.getCause() != null) {
			cause = cause.getCause();
		}
		return cause.getMessage();
	}
}
