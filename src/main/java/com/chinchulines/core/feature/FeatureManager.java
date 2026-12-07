package com.chinchulines.core.feature;

import com.chinchulines.core.ChinchulinesCore;
import com.chinchulines.core.config.ConfigException;
import com.chinchulines.core.config.ConfigManager;
import com.chinchulines.core.config.CoreConfig;

import java.util.ArrayList;
import java.util.List;

public final class FeatureManager {
	private static final String CORE_FILE = "core";

	private final ConfigManager configs;
	private final List<Feature> features;
	private CoreConfig coreConfig = new CoreConfig();

	public FeatureManager(ConfigManager configs, List<Feature> features) {
		this.configs = configs;
		this.features = List.copyOf(features);
	}

	public void init() {
		reload().forEach(ChinchulinesCore.LOGGER::error);
		for (Feature feature : features) {
			feature.register();
		}
	}

	/** Recarga {@code core.json} y la config de cada feature. Devuelve los errores encontrados. */
	public List<String> reload() {
		List<String> errors = new ArrayList<>();

		try {
			CoreConfig loaded = configs.load(CORE_FILE, CoreConfig.class);
			boolean changed = false;
			for (Feature feature : features) {
				if (!loaded.features.containsKey(feature.id())) {
					loaded.features.put(feature.id(), true);
					changed = true;
				}
			}
			if (changed) {
				configs.save(CORE_FILE, loaded);
			}
			coreConfig = loaded;
		} catch (ConfigException e) {
			errors.add(e.getMessage() + " (se mantiene la config anterior)");
		}

		for (Feature feature : features) {
			try {
				feature.loadConfig(configs);
			} catch (ConfigException e) {
				errors.add("[" + feature.id() + "] " + e.getMessage() + " (se mantiene la config anterior)");
			}
		}
		return errors;
	}

	public boolean isEnabled(String featureId) {
		return Boolean.TRUE.equals(coreConfig.features.get(featureId));
	}

	public List<Feature> all() {
		return features;
	}
}
