package com.chinchulines.core.features.chat;

import com.chinchulines.core.text.Splicer;
import eu.pb4.placeholders.api.parsers.MarkdownLiteParserV1.MarkdownFormat;
import eu.pb4.placeholders.api.parsers.NodeParser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.TextColor;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Convierte el texto que escribe un jugador en un {@link Component}. Solo se interpretan
 * markdown, links, menciones y emoticones; nunca etiquetas {@code <…>} ni placeholders {@code %…%}.
 */
public final class ChatMessageRenderer {
	private static final Pattern TOKEN = Pattern.compile(
			"(https?://\\S*[^\\s.,!?;:)\\]])|@([A-Za-z0-9_]{1,32})|:([a-z0-9_]{1,32}):");

	private static final NodeParser MARKDOWN = NodeParser.builder()
			.markdown(MarkdownFormat.BOLD, MarkdownFormat.ITALIC, MarkdownFormat.STRIKETHROUGH, MarkdownFormat.SPOILER)
			.build();

	/** Resuelve menciones y emoticones; devolver null deja el texto tal cual. */
	public interface TokenResolver {
		Component mention(String name);

		Component emoticon(String name);
	}

	private ChatMessageRenderer() {
	}

	public static Component render(String raw, ChatConfig config, TokenResolver resolver) {
		String text = Splicer.stripMarkers(raw);
		Map<Character, Component> tokens = new HashMap<>();
		StringBuilder out = new StringBuilder();
		Matcher matcher = TOKEN.matcher(text);
		int last = 0;

		while (matcher.find()) {
			Component token = null;
			if (tokens.size() < Splicer.MAX_MARKERS) {
				if (matcher.group(1) != null) {
					token = config.links ? link(matcher.group(1), config.linkColor) : null;
				} else if (matcher.group(2) != null) {
					token = resolver.mention(matcher.group(2));
				} else {
					token = resolver.emoticon(matcher.group(3));
				}
			}
			out.append(text, last, matcher.start());
			if (token == null) {
				out.append(matcher.group());
			} else {
				char marker = Splicer.marker(tokens.size());
				tokens.put(marker, token);
				out.append(marker);
			}
			last = matcher.end();
		}
		out.append(text, last, text.length());

		Component base = config.markdown
				? MARKDOWN.parseNode(out.toString()).toText()
				: Component.literal(out.toString());
		return Splicer.splice(base, tokens);
	}

	private static Component link(String url, String color) {
		TextColor textColor = TextColor.parseColor(color).result().orElse(TextColor.fromLegacyFormat(ChatFormatting.BLUE));
		return Component.literal(url).withStyle(style -> style
				.withColor(textColor)
				.withUnderlined(true)
				.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Clic para abrir"))));
	}
}
