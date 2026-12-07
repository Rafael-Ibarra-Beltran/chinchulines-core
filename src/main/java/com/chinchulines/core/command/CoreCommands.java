package com.chinchulines.core.command;

import com.chinchulines.core.feature.Feature;
import com.chinchulines.core.feature.FeatureManager;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.List;

/** {@code /chinchulines ...} — todo exige op nivel 2. Usar solo nodos literales (los clientes no tienen el mod). */
public final class CoreCommands {
	public static final int PERMISSION_LEVEL = 2;

	private CoreCommands() {
	}

	public static void init(FeatureManager features) {
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> {
			LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("chinchulines")
					.requires(source -> source.hasPermission(PERMISSION_LEVEL));

			root.then(Commands.literal("reload").executes(ctx -> {
				List<String> errors = features.reload();
				CommandSourceStack source = ctx.getSource();
				if (errors.isEmpty()) {
					source.sendSuccess(() -> Component.literal("Config de Chinchulines Core recargada.").withStyle(ChatFormatting.GREEN), true);
					return 1;
				}
				for (String error : errors) {
					source.sendFailure(Component.literal(error));
				}
				return 0;
			}));

			for (Feature feature : features.all()) {
				feature.registerCommands(root, context);
			}

			dispatcher.register(root);

			for (Feature feature : features.all()) {
				feature.registerRootCommands(dispatcher, context);
			}
		});
	}
}
