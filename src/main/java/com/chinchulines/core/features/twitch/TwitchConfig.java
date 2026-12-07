package com.chinchulines.core.features.twitch;

import com.chinchulines.core.util.SoundCue;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code config/chinchulinescore/twitch.json}. {@code format} usa el formato de Placeholder API;
 * {@code toTwitchFormat} es texto plano, porque Twitch no tiene formato.
 */
public class TwitchConfig {
	/** Client ID de una app de Twitch de tipo «Public» (https://dev.twitch.tv/console/apps). No es secreto. */
	public String clientId = "fhehn96bv7u39zokmmhxfj4fll9z29";
	/** Login del canal de Twitch que se vincula. */
	public String channel = "lazarydev";

	/** Espera antes de mostrar un mensaje de Twitch (20 ticks = 1 s). Si lo borran en ese tiempo, no se muestra. */
	public int delayTicks = 60;
	/** Variables: {@code ${user}} (nombre en Twitch, con su color) y {@code ${message}}. Vacío = no mostrar el chat de Twitch. */
	public String format = "<#9146FF>[Twitch]</#9146FF> ${user} <dark_gray>»</dark_gray> <white>${message}</white>";
	/** Color del nombre cuando el usuario no eligió uno en Twitch. */
	public String defaultNameColor = "#B9A3E3";
	/** Los mensajes de Twitch que empiezan así no se muestran (comandos de bots). */
	public List<String> ignorePrefixes = new ArrayList<>(List.of("!"));
	/** Logins de Twitch cuyos mensajes no se muestran (por ejemplo, otros bots). */
	public List<String> ignoreUsers = new ArrayList<>();

	/** Reenviar a Twitch lo que escriben los jugadores. También con /chinchulines twitch enviar on|off. */
	public boolean toTwitch = true;
	/** Texto plano. Variables: {@code ${player}} (apodo) y {@code ${message}}. No puede empezar por una variable. */
	public String toTwitchFormat = "[MC] ${player}: ${message}";

	/** Alertas en pantalla de follows, subs, raids y bits (todos los jugadores; cada uno las apaga con /twitch alertas). */
	public Alerts alerts = new Alerts();

	/** Variables comunes: {@code ${user}} (quien hace el follow, la sub, la raid o manda bits). */
	public static class Alerts {
		/** Bits mínimos para que un cheer lance una alerta. */
		public int minBits = 1;
		public Alert follow = defaultFollow();
		/** Variable extra: {@code ${tier}} (1, 2, 3 o Prime). */
		public Alert sub = Alert.title("<b><gr #F878C0 #B068F8>¡Nuevo sub!</gr></b>",
				"<white>${user}</white> <gray>se suscribió (nivel ${tier})</gray>",
				new SoundCue("minecraft:ui.toast.challenge_complete", 0.8f, 1.0f, 0));
		/** Solo llega si el espectador comparte su resub en el chat. Variables extra: {@code ${months}}, {@code ${tier}}. */
		public Alert resub = Alert.title("<b><gr #F878C0 #B068F8>¡Resub!</gr></b>",
				"<white>${user}</white> <gray>lleva</gray> <#F8C860>${months}</#F8C860> <gray>meses suscrito</gray>",
				new SoundCue("minecraft:ui.toast.challenge_complete", 0.8f, 1.0f, 0));
		/** Una sub regalada a una persona. Variable extra: {@code ${recipient}}. */
		public Alert gift = Alert.title("<b><#F8C860>¡Sub de regalo!</#F8C860></b>",
				"<white>${user}</white> <gray>le regaló una sub a</gray> <white>${recipient}</white>",
				new SoundCue("minecraft:entity.player.levelup", 0.8f, 1.0f, 0));
		/** Varias subs regaladas de golpe. Variable extra: {@code ${count}}. */
		public Alert giftBomb = Alert.title("<b><#F8C860>¡${count} subs de regalo!</#F8C860></b>",
				"<gray>de</gray> <white>${user}</white>",
				new SoundCue("minecraft:entity.player.levelup", 0.8f, 1.0f, 0));
		/** Variable extra: {@code ${viewers}}. */
		public Alert raid = Alert.title("<b><red>¡RAID!</red></b>",
				"<white>${user}</white> <gray>llega con</gray> <#F8C860>${viewers}</#F8C860> <gray>espectadores</gray>",
				new SoundCue("minecraft:event.raid.horn", 0.6f, 1.0f, 0));
		/** Variable extra: {@code ${bits}}. */
		public Alert bits = Alert.title("<b><aqua>${bits} bits</aqua></b>",
				"<gray>de</gray> <white>${user}</white>",
				new SoundCue("minecraft:block.amethyst_block.chime", 1.0f, 1.0f, 0));
	}

	/** El follow de la 0.3.0 (solo actionbar). Si el archivo aún lo tiene sin cambios, se reemplaza por el title. */
	private static final String FOLLOW_ACTIONBAR_0_3_0 = "<#F878C0>♥</#F878C0> <white>${user}</white> <gray>ahora sigue el canal</gray>";

	static Alert defaultFollow() {
		Alert alert = Alert.title("<b><#F878C0>¡Nuevo follow!</#F878C0></b>",
				"<white>${user}</white> <gray>ahora sigue el canal</gray>",
				new SoundCue("minecraft:block.note_block.bell", 0.6f, 1.6f, 0));
		alert.stayTicks = 40; // Más corto que el resto: tras una raid llegan muchos seguidos.
		return alert;
	}

	static boolean isOldDefaultFollow(Alert alert) {
		return alert != null && alert.title.isBlank() && alert.subtitle.isBlank() && FOLLOW_ACTIONBAR_0_3_0.equals(alert.actionbar);
	}

	/** Si {@code title}, {@code subtitle} y {@code actionbar} están vacíos, la alerta está apagada. */
	public static class Alert {
		public String title = "";
		public String subtitle = "";
		/** Texto pequeño sobre la barra de items. */
		public String actionbar = "";
		public int fadeInTicks = 10;
		public int stayTicks = 60;
		public int fadeOutTicks = 20;
		public List<SoundCue> sounds = new ArrayList<>();

		static Alert title(String title, String subtitle, SoundCue sound) {
			Alert alert = new Alert();
			alert.title = title;
			alert.subtitle = subtitle;
			alert.sounds.add(sound);
			return alert;
		}
	}
}
