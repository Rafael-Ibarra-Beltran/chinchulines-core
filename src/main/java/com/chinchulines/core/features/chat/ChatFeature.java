package com.chinchulines.core.features.chat;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.text.TextFormatter;
import com.chinchulines.core.util.Sounds;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Chat con formato propio, menciones, emoticones y mensajes de entrada, salida y muerte.
 *
 * <p>Los mensajes se reenvían como mensajes del sistema (sin firma). Los listeners van en una
 * fase posterior a la por defecto: solo se ejecutan si ningún otro mod (por ejemplo el
 * {@code /mute} de FTB Essentials) canceló antes el mensaje.
 */
public final class ChatFeature implements Feature {
	public static final String ID = "chat";

	private ChatConfig config = new ChatConfig();
	private boolean rebroadcasting;

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		config = configs.load(ID, ChatConfig.class);
	}

	@Override
	public void register() {
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.addPhaseOrdering(Event.DEFAULT_PHASE, ChinchulinesCore.LATE_PHASE);
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register(ChinchulinesCore.LATE_PHASE, this::onChat);
		ServerMessageEvents.ALLOW_GAME_MESSAGE.addPhaseOrdering(Event.DEFAULT_PHASE, ChinchulinesCore.LATE_PHASE);
		ServerMessageEvents.ALLOW_GAME_MESSAGE.register(ChinchulinesCore.LATE_PHASE, this::onGameMessage);
	}

	private boolean onChat(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound params) {
		if (!ChinchulinesCore.isEnabled(ID)) {
			return true;
		}
		MinecraftServer server = sender.server;
		ChatConfig cfg = config;

		Set<ServerPlayer> mentioned = new LinkedHashSet<>();
		boolean[] everyone = {false};
		Component body = ChatMessageRenderer.render(message.signedContent(), cfg, new ChatMessageRenderer.TokenResolver() {
			@Override
			public Component mention(String name) {
				if (name.equalsIgnoreCase("everyone") && sender.hasPermissions(cfg.everyonePermissionLevel)) {
					everyone[0] = true;
					return mentionComponent(cfg, sender, Component.literal("everyone"));
				}
				ServerPlayer target = findPlayer(server, name);
				if (target == null) {
					return null;
				}
				mentioned.add(target);
				return mentionComponent(cfg, sender, target.getDisplayName());
			}

			@Override
			public Component emoticon(String name) {
				return ChatFeature.emoticon(cfg, sender, name);
			}
		});

		if (cfg.format.isBlank()) {
			return false;
		}
		Component line = TextFormatter.format(cfg.format, sender, Map.of("player", sender.getDisplayName(), "message", body));
		server.sendSystemMessage(line);

		Component prefixed = Component.empty().append(TextFormatter.format(cfg.mentionedPrefix, sender)).append(line);
		Component actionbar = TextFormatter.format(cfg.mentionActionbar, sender, Map.of("player", sender.getDisplayName()));
		for (ServerPlayer recipient : server.getPlayerList().getPlayers()) {
			boolean pinged = recipient != sender && (everyone[0] || mentioned.contains(recipient));
			if (recipient.getChatVisibility() == ChatVisiblity.FULL) {
				recipient.sendSystemMessage(pinged ? prefixed : line);
			}
			if (pinged) {
				recipient.sendSystemMessage(actionbar, true);
				Sounds.play(recipient, cfg.mentionSound);
			}
		}
		return false;
	}

	private boolean onGameMessage(MinecraftServer server, Component message, boolean overlay) {
		if (overlay || rebroadcasting || !ChinchulinesCore.isEnabled(ID)
				|| !(message.getContents() instanceof TranslatableContents translatable)) {
			return true;
		}

		String key = translatable.getKey();
		String template;
		Map<String, Component> vars;
		switch (key) {
			case "multiplayer.player.joined", "multiplayer.player.joined.renamed" -> {
				template = config.joinFormat;
				vars = Map.of("player", argument(translatable, 0));
			}
			case "multiplayer.player.left" -> {
				if (!server.isRunning()) {
					return false; // Apagado: no llenar el chat de "- Nick" mientras se desconecta a todos.
				}
				template = config.leaveFormat;
				vars = Map.of("player", argument(translatable, 0));
			}
			default -> {
				if (!key.startsWith("death.")) {
					return true;
				}
				template = config.deathFormat;
				vars = Map.of("message", message.copy());
			}
		}

		if (!template.isBlank()) {
			rebroadcasting = true;
			try {
				server.getPlayerList().broadcastSystemMessage(TextFormatter.format(template, server, vars), false);
			} finally {
				rebroadcasting = false;
			}
		}
		return false;
	}

	private static Component argument(TranslatableContents translatable, int index) {
		Object[] args = translatable.getArgs();
		if (index >= args.length) {
			return Component.empty();
		}
		return args[index] instanceof Component component ? component : Component.literal(String.valueOf(args[index]));
	}

	private static ServerPlayer findPlayer(MinecraftServer server, String name) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.getGameProfile().getName().equalsIgnoreCase(name)
					|| player.getDisplayName().getString().equalsIgnoreCase(name)) {
				return player;
			}
		}
		return null;
	}

	private static Component mentionComponent(ChatConfig cfg, ServerPlayer sender, Component name) {
		return TextFormatter.format(cfg.mentionFormat, sender, Map.of("name", name));
	}

	private static Component emoticon(ChatConfig cfg, ServerPlayer sender, String name) {
		return switch (name) {
			case "item" -> item(sender.getMainHandItem());
			case "pos" -> position(sender);
			default -> {
				String value = cfg.emoticons.get(name);
				yield value == null ? null : TextFormatter.format(value, sender);
			}
		};
	}

	private static Component item(ItemStack stack) {
		if (stack.isEmpty()) {
			return Component.literal("[nada en la mano]").withStyle(ChatFormatting.GRAY);
		}
		MutableComponent text = Component.literal("[").append(stack.getHoverName());
		if (stack.getCount() > 1) {
			text.append(" x" + stack.getCount());
		}
		return text.append("]").withStyle(style -> style
				.withColor(stack.getRarity().color())
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(stack))));
	}

	private static Component position(ServerPlayer player) {
		BlockPos pos = player.blockPosition();
		String dimension = player.level().dimension().location().toString();
		return Component.literal("[" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]").withStyle(style -> style
				.withColor(ChatFormatting.AQUA)
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(dimension))));
	}
}
