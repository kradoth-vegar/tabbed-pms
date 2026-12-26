package com.tabbedpms;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.IndexedSprite;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.ImageUtil;

/**
 * Keeps the icons in chat command answers (e.g. the item icons RuneProfile adds) so saved messages can show
 * them in later sessions too. Each icon is saved once as a PNG named after its pixels, the message keeps an
 * {@code <icon=name>} tag, and the icon is added to the game's chat icons when it's needed.
 * All methods run on the client thread, except the file writes.
 */
@Slf4j
class IconStore
{
	private static final Pattern IMG_TAG = Pattern.compile("<img=(\\d+)>");

	private final Client client;
	private final PmRenderer renderer;
	@Nullable
	private final Filepath dir;
	private final Executor executor;

	private final Map<String, BufferedImage> images = new java.util.concurrent.ConcurrentHashMap<>();
	private final Map<String, IndexedSprite> sprites = new HashMap<>();
	private final Map<String, Integer> indexes = new HashMap<>();
	/** Bumped when an icon gets a (new) chat icon index, so drawn lines are rebuilt. */
	private volatile int version;

	IconStore(Client client, PmRenderer renderer, @Nullable Filepath dir, Executor executor)
	{
		this.client = client;
		this.renderer = renderer;
		this.dir = dir;
		this.executor = executor;
	}

	int getVersion()
	{
		return version;
	}

	/** Swaps each {@code <img=N>} in the text for an {@code <icon=name>} tag and saves the icon. */
	String keep(String rich)
	{
		Matcher m = IMG_TAG.matcher(rich);
		StringBuffer out = new StringBuffer();
		while (m.find())
		{
			// Read the icon fresh from the game, never a remembered picture, so the right one is saved
			BufferedImage img = renderer.iconImage(Integer.parseInt(m.group(1)), false);
			String name = img != null ? save(img) : null;
			m.appendReplacement(out, Matcher.quoteReplacement(name != null ? "<icon=" + name + ">" : m.group()));
		}
		m.appendTail(out);
		return out.toString();
	}

	/** The chat icon index to draw a kept icon with, or -1 if it can't be shown. */
	int index(String name)
	{
		IndexedSprite[] icons = client.getModIcons();
		if (icons == null)
		{
			return -1;
		}
		// Once added, the icon keeps its place (the array the client hands out may not hold the same objects,
		// so only check that the place is still there)
		Integer index = indexes.get(name);
		if (index != null && index < icons.length && icons[index] != null)
		{
			return index;
		}
		BufferedImage img = load(name);
		if (img == null)
		{
			return -1;
		}
		IndexedSprite sprite = ImageUtil.getImageIndexedSprite(img, client);
		IndexedSprite[] more = java.util.Arrays.copyOf(icons, icons.length + 1);
		more[icons.length] = sprite;
		client.setModIcons(more);
		sprites.put(name, sprite);
		indexes.put(name, icons.length);
		version++;
		return icons.length;
	}

	/** Keeps a picture as an icon. @return its name, for an {@code <icon=name>} tag or {@link #index} */
	@Nullable
	String keepImage(BufferedImage img)
	{
		return save(img);
	}

	@Nullable
	private String save(BufferedImage img)
	{
		String name = hash(img);
		if (name == null)
		{
			return null;
		}
		if (images.putIfAbsent(name, img) == null && dir != null)
		{
			Filepath file = dir.joinSegment(name + ".png");
			executor.execute(() ->
			{
				try
				{
					if (!file.exists())
					{
						dir.createDirectories();
						ByteArrayOutputStream bytes = new ByteArrayOutputStream();
						ImageIO.write(img, "png", bytes);
						file.write(bytes.toByteArray());
					}
				}
				catch (IOException e)
				{
					log.debug("Unable to save chat icon {}", name, e);
				}
			});
		}
		return name;
	}

	/** The picture of a kept icon, from any thread (e.g. for the side panel), or null. */
	@Nullable
	BufferedImage image(String name)
	{
		return load(name);
	}

	@Nullable
	private BufferedImage load(String name)
	{
		BufferedImage img = images.get(name);
		if (img != null || dir == null || !name.matches("[0-9a-f]{16}"))
		{
			return img;
		}
		Filepath file = dir.joinSegment(name + ".png");
		if (!file.exists())
		{
			return null;
		}
		try (InputStream in = file.openInputStream())
		{
			img = ImageIO.read(in);
		}
		catch (IOException e)
		{
			log.debug("Unable to load chat icon {}", name, e);
			return null;
		}
		if (img != null)
		{
			images.put(name, img);
		}
		return img;
	}

	@Nullable
	private static String hash(BufferedImage img)
	{
		try
		{
			MessageDigest digest = MessageDigest.getInstance("SHA-1");
			digest.update((img.getWidth() + "x" + img.getHeight()).getBytes(StandardCharsets.US_ASCII));
			for (int y = 0; y < img.getHeight(); y++)
			{
				for (int x = 0; x < img.getWidth(); x++)
				{
					int argb = img.getRGB(x, y);
					digest.update(new byte[]{(byte) (argb >> 24), (byte) (argb >> 16), (byte) (argb >> 8), (byte) argb});
				}
			}
			StringBuilder hex = new StringBuilder();
			for (byte b : digest.digest())
			{
				hex.append(String.format("%02x", b));
			}
			return hex.substring(0, 16);
		}
		catch (NoSuchAlgorithmException e)
		{
			return null;
		}
	}
}
