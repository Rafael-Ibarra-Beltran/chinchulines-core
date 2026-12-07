package com.chinchulines.core.text;

import eu.pb4.placeholders.api.ParserContext;
import eu.pb4.placeholders.api.PlaceholderContext;
import eu.pb4.placeholders.api.node.TextNode;
import eu.pb4.placeholders.api.parsers.NodeParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;

/**
 * Convierte texto de config en {@link Component} usando Placeholder API:
 * etiquetas de formato ({@code <gold>}, {@code <b>}, {@code <gr #FFD700 #FF8C00>…</gr>}) y
 * placeholders globales ({@code %player:displayname%}, {@code %server:online%}, …).
 *
 * <p>Las variables locales ({@code ${player}}, {@code ${message}}…) se insertan <b>después</b>
 * de parsear, con {@link Splicer}: su contenido nunca se interpreta como formato. Por eso es
 * seguro pasar ahí texto escrito por jugadores.
 */
public final class TextFormatter {
	private static final NodeParser PARSER = NodeParser.builder()
			.quickText()
			.globalPlaceholders()
			.build();

	private TextFormatter() {
	}

	/** Pre-parsea una plantilla sin variables locales, para renderizarla muchas veces. */
	public static TextNode parse(String template) {
		return PARSER.parseNode(template);
	}

	public static Component render(TextNode node, ServerPlayer player) {
		return node.toText(PlaceholderContext.of(player));
	}

	public static Component render(TextNode node, MinecraftServer server) {
		return node.toText(PlaceholderContext.of(server));
	}

	public static Component format(String template, ServerPlayer player) {
		return format(template, player, Map.of());
	}

	public static Component format(String template, MinecraftServer server) {
		return format(template, server, Map.of());
	}

	public static Component format(String template, ServerPlayer player, Map<String, Component> vars) {
		return format(template, PlaceholderContext.of(player).asParserContext(), vars);
	}

	public static Component format(String template, MinecraftServer server, Map<String, Component> vars) {
		return format(template, PlaceholderContext.of(server).asParserContext(), vars);
	}

	public static Component format(String template, ParserContext context, Map<String, Component> vars) {
		if (vars.isEmpty()) {
			return PARSER.parseNode(template).toText(context);
		}
		Map<Character, Component> parts = new HashMap<>();
		int index = 0;
		for (Map.Entry<String, Component> var : vars.entrySet()) {
			char marker = Splicer.marker(index++);
			template = template.replace("${" + var.getKey() + "}", String.valueOf(marker));
			parts.put(marker, var.getValue());
		}
		return Splicer.splice(PARSER.parseNode(template).toText(context), parts);
	}
}
