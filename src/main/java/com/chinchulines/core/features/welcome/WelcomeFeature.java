package com.chinchulines.core.features.welcome;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.scheduler.TickScheduler;
import com.chinchulines.core.text.TextFormatter;
import com.chinchulines.core.util.RegistryLookup;
import com.chinchulines.core.util.Sounds;
import com.chinchulines.core.util.Titles;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

import java.util.List;
import java.util.UUID;

/**
 * Title, sonido, partículas y anuncio al entrar al servidor. Distingue el primer ingreso
 * (el jugador nunca salió del servidor según la estadística vanilla "leave_game") del reingreso.
 */
public final class WelcomeFeature implements Feature {
	public static final String ID = "welcome";

	private WelcomeConfig config = new WelcomeConfig();

	@Override
	public String id() {
		return ID;
	}

	@Override
	public void loadConfig(ConfigManager configs) throws ConfigException {
		config = configs.load(ID, WelcomeConfig.class);
	}

	@Override
	public void register() {
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (!ChinchulinesCore.isEnabled(ID)) {
				return;
			}
			ServerPlayer player = handler.getPlayer();
			// Se lee ahora: al salir del servidor el contador sube, así que 0 = primera vez.
			boolean firstJoin = player.getStats().getValue(Stats.CUSTOM.get(Stats.LEAVE_GAME)) == 0;
			UUID uuid = player.getUUID();

			TickScheduler.schedule(config.delayTicks, s -> {
				ServerPlayer current = s.getPlayerList().getPlayer(uuid);
				if (current != null) {
					play(current, firstJoin, false);
				}
			});
		});
	}

	@Override
	public void registerCommands(LiteralArgumentBuilder<CommandSourceStack> root, CommandBuildContext context) {
		root.then(Commands.literal("welcome").then(Commands.literal("preview")
				.then(Commands.literal("first").executes(ctx -> preview(ctx.getSource(), true)))
				.then(Commands.literal("return").executes(ctx -> preview(ctx.getSource(), false)))));
	}

	private int preview(CommandSourceStack source, boolean firstJoin) throws CommandSyntaxException {
		play(source.getPlayerOrException(), firstJoin, true);
		if (!ChinchulinesCore.isEnabled(ID)) {
			source.sendSystemMessage(Component.literal("Ojo: la bienvenida está desactivada en core.json."));
		}
		return 1;
	}

	/** En modo preview el anuncio de chat solo lo recibe el propio jugador. */
	private void play(ServerPlayer player, boolean firstJoin, boolean preview) {
		WelcomeConfig.Variant variant = firstJoin ? config.firstJoin : config.returning;
		sendTitle(player, variant);
		Sounds.play(player, variant.sounds);
		spawnSpiral(player, variant.particles);
		if (!variant.broadcast.isBlank()) {
			Component message = TextFormatter.format(variant.broadcast, player);
			if (preview) {
				player.sendSystemMessage(message);
			} else {
				player.server.getPlayerList().broadcastSystemMessage(message, false);
			}
		}
	}

	private static void sendTitle(ServerPlayer player, WelcomeConfig.Variant variant) {
		if (variant.title.isBlank() && variant.subtitle.isBlank()) {
			return;
		}
		Titles.send(player,
				variant.title.isBlank() ? null : TextFormatter.format(variant.title, player),
				variant.subtitle.isBlank() ? null : TextFormatter.format(variant.subtitle, player),
				variant.fadeInTicks, variant.stayTicks, variant.fadeOutTicks);
	}

	/** Las partículas se envían a todos los jugadores cercanos, no solo al que entra. */
	private static void spawnSpiral(ServerPlayer player, WelcomeConfig.Spiral spiral) {
		if (!spiral.enabled || spiral.durationTicks <= 0) {
			return;
		}
		List<SimpleParticleType> types = spiral.types.stream()
				.map(RegistryLookup::particle)
				.flatMap(java.util.Optional::stream)
				.toList();
		if (types.isEmpty()) {
			return;
		}

		UUID uuid = player.getUUID();
		int duration = spiral.durationTicks;
		int arms = Math.max(1, spiral.arms);
		int points = Math.max(1, spiral.pointsPerTick);

		TickScheduler.repeat(0, 1, duration, (server, tick) -> {
			ServerPlayer current = server.getPlayerList().getPlayer(uuid);
			if (current == null) {
				return false;
			}
			ServerLevel level = current.serverLevel();
			double x = current.getX();
			double y = current.getY();
			double z = current.getZ();

			for (int p = 0; p < points; p++) {
				double progress = (tick + (double) p / points) / duration;
				double baseAngle = progress * spiral.turns * Math.PI * 2;
				for (int arm = 0; arm < arms; arm++) {
					double angle = baseAngle + arm * Math.PI * 2 / arms;
					level.sendParticles(types.get(arm % types.size()),
							x + Math.cos(angle) * spiral.radius,
							y + progress * spiral.height,
							z + Math.sin(angle) * spiral.radius,
							1, 0, 0, 0, 0);
				}
			}

			if (tick == duration - 1 && spiral.burstCount > 0) {
				level.sendParticles(types.get(0), x, y + spiral.height, z, spiral.burstCount, 0.35, 0.35, 0.35, 0.12);
			}
			return true;
		});
	}
}
