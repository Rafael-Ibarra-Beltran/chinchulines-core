package com.chinchulines.core.feature;

import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;

/**
 * Una funcionalidad independiente del core.
 *
 * <p>Ciclo de vida: {@link #loadConfig} se llama al arrancar y en cada {@code /chinchulines reload};
 * {@link #register} se llama una sola vez, esté o no activada, así que los listeners deben
 * comprobar {@code ChinchulinesCore.isEnabled(id())} antes de actuar. De esta forma se puede
 * activar o desactivar con un reload, sin reiniciar el servidor.
 */
public interface Feature {
	/** Identificador corto; es la clave en {@code core.json} y el nombre de su archivo de config. */
	String id();

	/** Registra eventos de Fabric. Se llama una sola vez. */
	void register();

	/**
	 * Carga o recarga la config de la feature. Si lanza {@link ConfigException}, la feature
	 * debe conservar la config que tenía en memoria.
	 */
	default void loadConfig(ConfigManager configs) throws ConfigException {
	}

	/** Agrega subcomandos bajo {@code /chinchulines} (que ya exige op nivel 2). */
	default void registerCommands(LiteralArgumentBuilder<CommandSourceStack> root, CommandBuildContext context) {
	}

	/** Registra comandos propios fuera de {@code /chinchulines} (sin op por defecto). */
	default void registerRootCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
	}
}
