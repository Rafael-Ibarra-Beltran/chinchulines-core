package com.chinchulines.core.text;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.text.Normalizer;
import java.util.Optional;

/**
 * Ancho aproximado en píxeles de un texto con la fuente por defecto de Minecraft (avance de cada
 * glifo, incluido el píxel de separación). Sirve para centrar con espacios; los símbolos fuera de
 * ASCII se estiman, y un resource pack con otra fuente puede correrlo un poco.
 */
public final class TextWidth {
	public static final int SPACE = 4;
	private static final int UNKNOWN = 9;

	private TextWidth() {
	}

	public static int of(Component component) {
		int[] total = {0};
		component.visit((style, text) -> {
			int bold = style.isBold() ? 1 : 0;
			text.codePoints().forEach(cp -> total[0] += advance(cp) + bold);
			return Optional.empty();
		}, Style.EMPTY);
		return total[0];
	}

	static int advance(int cp) {
		if (cp < 128) {
			return ascii((char) cp);
		}
		switch (cp) {
			case '¡', '·':
				return 2;
			case '¿':
				return 6;
			default:
		}
		// Letras con tilde: mismo ancho que la letra base (í → i).
		String base = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFD);
		char first = base.charAt(0);
		return first < 128 && Character.isLetter(first) ? ascii(first) : UNKNOWN;
	}

	private static int ascii(char c) {
		return switch (c) {
			case '!', '\'', ',', '.', ':', ';', 'i', '|' -> 2;
			case 'l', '`' -> 3;
			case ' ', 'I', 't', '[', ']', '"' -> 4;
			case '(', ')', '*', '<', '>', 'f', 'k', '{', '}' -> 5;
			case '@', '~' -> 7;
			default -> 6;
		};
	}
}
