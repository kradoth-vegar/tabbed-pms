package com.tabbedpms;

import com.google.gson.Gson;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;

/**
 * The emoji for each word RuneLite's Emojis plugin turns into one (":)" to its icon), learned by watching
 * that plugin change chat messages, and kept so saved messages can show them later too. Messages are always
 * saved as typed; the emojis are only drawn while the Emojis plugin is on, like in the game's chat.
 * Registered on the event bus to hear chat messages after the other plugins have changed them.
 */
@Slf4j
class Emojis
{
	private static final String EMOJI_PLUGIN = "net.runelite.client.plugins.emojis.EmojiPlugin";
	private static final String CONFIG_KEY = "emojiIcons";
	private static final Pattern EMOJI_TAG = Pattern.compile("<img=(\\d+)>");

	private final Client client;
	private final PmRenderer renderer;
	private final ConfigManager configManager;
	private final Gson gson;
	private final PluginManager pluginManager;
	@Nullable
	private final IconStore iconStore;
	/** Asks for the side panel to be refreshed. */
	private final Runnable changed;

	/** Emoji word -> name of its kept icon. */
	private final Map<String, String> icons = new ConcurrentHashMap<>();
	/** Emoji words waiting for their picture: word -> {chat icon index, ticks waited}. Client thread. */
	private final Map<String, int[]> pending = new HashMap<>();
	private volatile boolean on;
	private int version;

	Emojis(Client client, PmRenderer renderer, ConfigManager configManager, Gson gson, PluginManager pluginManager,
		@Nullable IconStore iconStore, Runnable changed)
	{
		this.client = client;
		this.renderer = renderer;
		this.configManager = configManager;
		this.gson = gson;
		this.pluginManager = pluginManager;
		this.iconStore = iconStore;
		this.changed = changed;
	}

	static boolean isEmojiPlugin(Plugin plugin)
	{
		return plugin.getClass().getName().equals(EMOJI_PLUGIN);
	}

	/** Reads the emojis learned in earlier sessions. */
	void load()
	{
		String json = configManager.getConfiguration(TabbedPmsConfig.GROUP, CONFIG_KEY);
		if (json == null || json.isEmpty() || iconStore == null)
		{
			return;
		}
		try
		{
			Map<String, String> saved = gson.fromJson(json, new com.google.gson.reflect.TypeToken<Map<String, String>>()
			{
			}.getType());
			if (saved != null)
			{
				for (Map.Entry<String, String> e : saved.entrySet())
				{
					// Leave out any saved before its picture had loaded
					if (!isBlank(iconStore.image(e.getValue())))
					{
						icons.put(e.getKey(), e.getValue());
					}
				}
			}
		}
		catch (com.google.gson.JsonSyntaxException e)
		{
			log.debug("Ignoring unreadable emoji list", e);
		}
	}

	/** Follows whether the Emojis plugin is on: emojis are drawn only then. */
	void updateState()
	{
		boolean enabled = false;
		for (Plugin p : pluginManager.getPlugins())
		{
			if (isEmojiPlugin(p))
			{
				enabled = pluginManager.isPluginEnabled(p);
				break;
			}
		}
		on = enabled;
		renderer.setEmojis(enabled ? this::index : null, version);
		changed.run();
	}

	/** Client thread: the chat icon index for an emoji word, or -1. */
	private int index(String word)
	{
		String name = icons.get(word);
		return name != null && iconStore != null ? iconStore.index(name) : -1;
	}

	/** After the Emojis plugin has changed a chat message (any chat, to learn quickly), note which words became which emoji. */
	@Subscribe(priority = -100)
	public void onChatMessage(ChatMessage event)
	{
		if (!on || iconStore == null || event.getMessageNode() == null || event.getMessage() == null)
		{
			return;
		}
		String shown = event.getMessageNode().getValue();
		if (shown == null || !shown.contains("<img="))
		{
			return;
		}
		String[] typed = event.getMessage().split(" ", -1);
		String[] now = shown.split(" ", -1);
		if (typed.length != now.length)
		{
			return;
		}
		for (int i = 0; i < typed.length; i++)
		{
			Matcher m = EMOJI_TAG.matcher(now[i]);
			if (typed[i].equals(now[i]) || !m.matches() || typed[i].contains("<img="))
			{
				continue;
			}
			String word = TabbedPmsPlugin.cleanMessage(typed[i]);
			if (!word.isEmpty() && !icons.containsKey(word))
			{
				// The Emojis plugin may still be downloading the picture: pick it up once it's there
				pending.put(word, new int[]{Integer.parseInt(m.group(1)), 0});
			}
		}
		learnPending();
	}

	/** Client thread, each game tick: keep the emojis whose pictures have loaded. */
	void learnPending()
	{
		if (pending.isEmpty() || iconStore == null)
		{
			return;
		}
		boolean learned = false;
		for (Iterator<Map.Entry<String, int[]>> it = pending.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<String, int[]> e = it.next();
			BufferedImage img = renderer.iconImage(e.getValue()[0], false);
			if (!isBlank(img))
			{
				String name = iconStore.keepImage(img);
				if (name != null)
				{
					icons.put(e.getKey(), name);
					learned = true;
				}
				it.remove();
			}
			else if (++e.getValue()[1] > 100)
			{
				// Give up after about a minute
				it.remove();
			}
		}
		if (learned)
		{
			version++;
			renderer.setEmojis(this::index, version);
			configManager.setConfiguration(TabbedPmsConfig.GROUP, CONFIG_KEY, gson.toJson(new TreeMap<>(icons)));
			changed.run();
		}
	}

	/** Panel (EDT): the text with emoji words as {@code <icon=..>} tags, or null if there are none to show. */
	@Nullable
	String withEmojis(String text)
	{
		if (!on || icons.isEmpty())
		{
			return null;
		}
		StringBuilder out = new StringBuilder();
		boolean any = false;
		String[] words = text.split(" ", -1);
		for (int i = 0; i < words.length; i++)
		{
			String name = icons.get(words[i]);
			if (name != null)
			{
				out.append("<icon=").append(name).append('>');
				any = true;
			}
			else
			{
				out.append(words[i].replace("<", "<lt>").replace(">", "<gt>"));
			}
			if (i < words.length - 1)
			{
				out.append(' ');
			}
		}
		return any ? out.toString() : null;
	}

	/** No picture, or one with nothing visible in it (e.g. an emoji that hasn't loaded yet). */
	private static boolean isBlank(@Nullable BufferedImage img)
	{
		if (img == null)
		{
			return true;
		}
		for (int y = 0; y < img.getHeight(); y++)
		{
			for (int x = 0; x < img.getWidth(); x++)
			{
				if ((img.getRGB(x, y) >>> 24) != 0)
				{
					return false;
				}
			}
		}
		return true;
	}
}
