package com.chinchulines.core.features.motd;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.text.TextFormatter;
import com.chinchulines.core.text.TextWidth;
import eu.pb4.placeholders.api.node.TextNode;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Descripción del servidor en la lista de servidores. Se aplica desde {@code MinecraftServerMixin}. */
public final class MotdFeature implements Feature {
	public static final String ID = "motd";

	private static volatile MotdFeature instance;

	private volatile TextNode line1 = TextNode.empty();
	private volatile List<TextNode> line2 = List.of();
	private volatile boolean center;
	private volatile int width;

	public MotdFeature() {
		instance = this;
		apply(new MotdConfig());
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		apply(configs.load(ID, MotdConfig.class));
	}

	@Override
	public void register() {
	}

	private void apply(MotdConfig config) {
		center = config.center;
		width = config.width;
		// Al centrar, los espacios iniciales los pone el mod: se ignoran los de la config.
		line1 = TextFormatter.parse(center ? config.line1.stripLeading() : config.line1);
		line2 = config.line2.stream().map(s -> TextFormatter.parse(center ? s.stripLeading() : s)).toList();
	}

	/** Devuelve null si la feature está desactivada (se usa el MOTD de server.properties). */
	public static Component description(MinecraftServer server) {
		MotdFeature feature = instance;
		if (feature == null || !ChinchulinesCore.isEnabled(ID)) {
			return null;
		}
		Component first = feature.line(feature.line1, server);
		List<TextNode> options = feature.line2;
		if (options.isEmpty()) {
			return first;
		}
		TextNode second = options.get(ThreadLocalRandom.current().nextInt(options.size()));
		return Component.empty().append(first).append("\n").append(feature.line(second, server));
	}

	private Component line(TextNode node, MinecraftServer server) {
		Component text = TextFormatter.render(node, server);
		if (!center) {
			return text;
		}
		int spaces = Math.round((width - TextWidth.of(text)) / 2f / TextWidth.SPACE);
		return spaces <= 0 ? text : Component.literal(" ".repeat(spaces)).append(text);
	}
}
