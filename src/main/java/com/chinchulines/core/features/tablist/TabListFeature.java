package com.chinchulines.core.features.tablist;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.text.TextFormatter;
import eu.pb4.placeholders.api.node.TextNode;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Encabezado y pie de la lista de jugadores (tecla Tab). Los nombres de los jugadores no se tocan. */
public final class TabListFeature implements Feature {
	public static final String ID = "tablist";

	private TabListConfig config = new TabListConfig();
	private TextNode header = TextFormatter.parse(config.header);
	private TextNode footer = TextFormatter.parse(config.footer);
	private boolean wasEnabled;
	private int ticks;
	private boolean errorLogged;

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		TabListConfig loaded = configs.load(ID, TabListConfig.class);
		header = TextFormatter.parse(loaded.header);
		footer = TextFormatter.parse(loaded.footer);
		config = loaded;
		errorLogged = false;
	}

	@Override
	public void register() {
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (ChinchulinesCore.isEnabled(ID)) {
				send(handler.getPlayer());
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(this::tick);
	}

	private void tick(MinecraftServer server) {
		boolean enabled = ChinchulinesCore.isEnabled(ID);
		if (!enabled) {
			if (wasEnabled) {
				// Se desactivó con un reload: limpiar lo que quedó en pantalla.
				ClientboundTabListPacket empty = new ClientboundTabListPacket(Component.empty(), Component.empty());
				server.getPlayerList().getPlayers().forEach(player -> player.connection.send(empty));
			}
			wasEnabled = false;
			return;
		}
		wasEnabled = true;
		if (++ticks < Math.max(1, config.updateTicks)) {
			return;
		}
		ticks = 0;
		try {
			server.getPlayerList().getPlayers().forEach(this::send);
		} catch (RuntimeException e) {
			// Una config rara no debe tumbar el servidor.
			if (!errorLogged) {
				errorLogged = true;
				ChinchulinesCore.LOGGER.error("Error actualizando la tab list; revisa tablist.json", e);
			}
		}
	}

	private void send(ServerPlayer player) {
		player.connection.send(new ClientboundTabListPacket(TextFormatter.render(header, player), TextFormatter.render(footer, player)));
	}
}
