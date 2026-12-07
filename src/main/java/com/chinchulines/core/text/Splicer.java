package com.chinchulines.core.text;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.util.Map;

/**
 * Inserta componentes ya construidos en un texto ya renderizado, reemplazando caracteres
 * marcadores del área de uso privado de Unicode (un carácter por pieza).
 *
 * <p>Así el texto de los jugadores nunca pasa por el parser de formato: se arma aparte y se
 * pega al final. Un solo carácter por marcador sobrevive a etiquetas como el degradado, que
 * parten el texto letra por letra.
 */
public final class Splicer {
	public static final char FIRST_MARKER = '';
	public static final int MAX_MARKERS = 512;

	private Splicer() {
	}

	public static char marker(int index) {
		if (index < 0 || index >= MAX_MARKERS) {
			throw new IllegalArgumentException("Demasiados marcadores: " + index);
		}
		return (char) (FIRST_MARKER + index);
	}

	/** Elimina cualquier carácter del área de uso privado (U+E000–U+F8FF) de un texto escrito por un jugador. */
	public static String stripMarkers(String input) {
		StringBuilder out = new StringBuilder(input.length());
		for (int i = 0; i < input.length(); i++) {
			char c = input.charAt(i);
			if (c < '' || c > '') {
				out.append(c);
			}
		}
		return out.toString();
	}

	public static Component splice(Component root, Map<Character, Component> parts) {
		if (parts.isEmpty()) {
			return root;
		}
		return rebuild(root, parts);
	}

	private static MutableComponent rebuild(Component component, Map<Character, Component> parts) {
		MutableComponent out;
		if (component.getContents() instanceof PlainTextContents plain && containsMarker(plain.text(), parts)) {
			out = Component.empty().setStyle(component.getStyle());
			String text = plain.text();
			StringBuilder buffer = new StringBuilder();
			for (int i = 0; i < text.length(); i++) {
				Component part = parts.get(text.charAt(i));
				if (part == null) {
					buffer.append(text.charAt(i));
					continue;
				}
				if (!buffer.isEmpty()) {
					out.append(Component.literal(buffer.toString()));
					buffer.setLength(0);
				}
				out.append(part);
			}
			if (!buffer.isEmpty()) {
				out.append(Component.literal(buffer.toString()));
			}
		} else {
			out = MutableComponent.create(component.getContents()).setStyle(component.getStyle());
		}
		for (Component sibling : component.getSiblings()) {
			out.append(rebuild(sibling, parts));
		}
		return out;
	}

	private static boolean containsMarker(String text, Map<Character, Component> parts) {
		for (int i = 0; i < text.length(); i++) {
			if (parts.containsKey(text.charAt(i))) {
				return true;
			}
		}
		return false;
	}
}
