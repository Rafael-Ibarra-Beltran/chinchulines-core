package com.chinchulines.core.features.twitch;

import java.util.ArrayList;
import java.util.List;

/** {@code world/chinchulinescore/twitch.json}: preferencias de cada jugador, por UUID. */
public class TwitchData {
	/** Ocultaron el chat de Twitch ({@code /twitch off}). */
	public List<String> hidden = new ArrayList<>();
	/** Apagaron las alertas ({@code /twitch alertas off}). */
	public List<String> alertsOff = new ArrayList<>();
}
