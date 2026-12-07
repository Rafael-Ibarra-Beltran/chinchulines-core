package com.chinchulines.core;

import com.chinchulines.core.command.CoreCommands;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.feature.FeatureManager;
import com.chinchulines.core.features.chat.ChatFeature;
import com.chinchulines.core.features.motd.MotdFeature;
import com.chinchulines.core.features.panel.PanelFeature;
import com.chinchulines.core.features.shutdown.ShutdownFeature;
import com.chinchulines.core.features.tablist.TabListFeature;
import com.chinchulines.core.features.twitch.TwitchFeature;
import com.chinchulines.core.features.welcome.WelcomeFeature;
import com.chinchulines.core.scheduler.TickScheduler;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public final class ChinchulinesCore implements ModInitializer {
	public static final String MOD_ID = "chinchulinescore";
	public static final Logger LOGGER = LoggerFactory.getLogger("Chinchulines Core");
	/** Fase de eventos posterior a la por defecto: los listeners ahí solo corren si ningún otro mod canceló antes. */
	public static final ResourceLocation LATE_PHASE = ResourceLocation.fromNamespaceAndPath(MOD_ID, "late");

	private static FeatureManager features;

	@Override
	public void onInitialize() {
		ConfigManager configs = new ConfigManager(FabricLoader.getInstance().getConfigDir().resolve(MOD_ID));

		// Para agregar una feature nueva: crear su clase y sumarla a esta lista.
		features = new FeatureManager(configs, List.of(
				new WelcomeFeature(),
				new ChatFeature(),
				new ShutdownFeature(),
				new TabListFeature(),
				new MotdFeature(),
				new PanelFeature(),
				new TwitchFeature()
		));

		TickScheduler.init();
		features.init();
		CoreCommands.init(features);

		LOGGER.info("Chinchulines Core listo ({} features).", features.all().size());
	}

	public static FeatureManager features() {
		return features;
	}

	public static boolean isEnabled(String featureId) {
		return features != null && features.isEnabled(featureId);
	}
}
