package com.tabbedpms;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.image.BufferedImage;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Value;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.SpriteID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.JagexColors;

/**
 * Shared drawing code for the chatbox tabs and the separate PM window.
 * All methods run on the client thread.
 */
@Singleton
class PmRenderer
{
	static final int DEFAULT_TAB_HEIGHT = 22;
	private static final int TAB_MIN_WIDTH = 40;
	private static final int TAB_MAX_WIDTH = 120;
	private static final int DEFAULT_TAB_GAP = 2;
	/** Space between tabs; matches the gap between the game's own chat buttons. */
	private int tabGap = DEFAULT_TAB_GAP;
	private static final int CLOSE_SIZE = 9;
	private static final int TEXT_PAD = 6;
	private static final int FLASH_PERIOD_MS = 500;

	private static final Color CLOSE_COLOR = new Color(200, 180, 150);
	private static final Color CLOSE_HOVER = new Color(255, 60, 60);
	private static final Color HINT_COLOR = new Color(200, 200, 200);
	private static final Color FALLBACK_TAB = new Color(62, 53, 41);
	private static final Color FALLBACK_BORDER = new Color(20, 16, 12);

	private static final int[] FILTER_GRAPHICS = {
		InterfaceID.Chatbox.CHAT_ALL_GRAPHIC,
		InterfaceID.Chatbox.CHAT_GAME_GRAPHIC,
		InterfaceID.Chatbox.CHAT_PUBLIC_GRAPHIC,
		InterfaceID.Chatbox.CHAT_PRIVATE_GRAPHIC,
		InterfaceID.Chatbox.CHAT_FRIENDSCHAT_GRAPHIC,
		InterfaceID.Chatbox.CHAT_CLAN_GRAPHIC,
		InterfaceID.Chatbox.CHAT_TRADE_GRAPHIC,
	};

	private final Client client;
	private final TabbedPmsConfig config;
	private final SpriteManager spriteManager;
	private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm");

	@Inject
	PmRenderer(Client client, TabbedPmsConfig config, SpriteManager spriteManager)
	{
		this.client = client;
		this.config = config;
		this.spriteManager = spriteManager;
	}

	int tabHeight()
	{
		Widget allButton = client.getWidget(InterfaceID.Chatbox.CHAT_ALL);
		return allButton != null && allButton.getHeight() > 0 ? allButton.getHeight() : DEFAULT_TAB_HEIGHT;
	}

	private int nativeButtonGap()
	{
		Widget all = client.getWidget(InterfaceID.Chatbox.CHAT_ALL);
		Widget game = client.getWidget(InterfaceID.Chatbox.CHAT_GAME);
		if (all == null || game == null || all.isHidden() || game.isHidden())
		{
			return DEFAULT_TAB_GAP;
		}
		int gap = game.getRelativeX() - (all.getRelativeX() + all.getWidth());
		return gap >= 0 && gap <= 10 ? gap : DEFAULT_TAB_GAP;
	}

	// ------------------------------------------------------------------ chat icons

	private volatile int ownIcon = -1;
	private java.util.function.ToIntFunction<String> iconLookup = name -> -1;
	private final Map<Integer, BufferedImage> iconImages = new HashMap<>();

	void setOwnIcon(int icon)
	{
		ownIcon = icon;
	}

	void setIconLookup(java.util.function.ToIntFunction<String> lookup)
	{
		iconLookup = lookup;
	}

	@Nullable
	private volatile IconStore iconStore;

	/**
	 * The icon to show for a word that RuneLite's Emojis plugin turns into an emoji (e.g. ":)"), or null
	 * while that plugin is off, so the text shows as typed.
	 */
	@Nullable
	private volatile java.util.function.ToIntFunction<String> emojis;
	private volatile int emojiVersion;

	void setEmojis(@Nullable java.util.function.ToIntFunction<String> lookup, int version)
	{
		emojis = lookup;
		emojiVersion = version;
	}

	void setIconStore(@Nullable IconStore store)
	{
		iconStore = store;
	}

	/** When this login session started; messages before it are drawn in the "Earlier sessions" colour. */
	private volatile long sessionStart;

	void setSessionStart(long start)
	{
		sessionStart = start;
	}

	/** The game's chat icon (ironman, leagues, ...) as an image, or null. */
	@Nullable
	/** The chat icons as last seen, to notice when another plugin replaces them. */
	private int iconCount = -1;

	synchronized BufferedImage iconImage(int index)
	{
		return iconImage(index, true);
	}

	/** @param cached false to read the icon fresh from the game, e.g. to save it */
	synchronized BufferedImage iconImage(int index, boolean cached)
	{
		if (index < 0)
		{
			return null;
		}
		net.runelite.api.IndexedSprite[] icons = client.getModIcons();
		int count = icons != null ? icons.length : -1;
		if (count != iconCount)
		{
			// Icons were added or swapped: drop the old pictures so no icon is drawn as another one
			iconImages.clear();
			iconCount = count;
		}
		BufferedImage known = cached ? iconImages.get(index) : null;
		if (known != null)
		{
			return known;
		}
		if (icons == null || index >= icons.length || icons[index] == null)
		{
			return null;
		}
		net.runelite.api.IndexedSprite s = icons[index];
		int w = s.getWidth();
		int h = s.getHeight();
		int ow = Math.max(s.getOriginalWidth(), s.getOffsetX() + w);
		int oh = Math.max(s.getOriginalHeight(), s.getOffsetY() + h);
		if (w <= 0 || h <= 0 || ow <= 0 || oh <= 0)
		{
			return null;
		}
		BufferedImage img = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB);
		byte[] pixels = s.getPixels();
		int[] palette = s.getPalette();
		for (int y = 0; y < h; y++)
		{
			for (int x = 0; x < w; x++)
			{
				int p = pixels[y * w + x] & 0xFF;
				if (p != 0 && p < palette.length)
				{
					img.setRGB(x + s.getOffsetX(), y + s.getOffsetY(), 0xFF000000 | palette[p]);
				}
			}
		}
		iconImages.put(index, img);
		return img;
	}

	private int iconWidth(int index)
	{
		BufferedImage img = iconImage(index);
		return img != null ? img.getWidth() : 0;
	}

	private void drawIcon(Graphics2D g, int index, int x, int baseline)
	{
		BufferedImage img = iconImage(index);
		if (img != null)
		{
			g.drawImage(img, x, baseline - img.getHeight() + 1, null);
		}
	}

	String ownName()
	{
		Player local = client.getLocalPlayer();
		return local != null && local.getName() != null ? local.getName() : "You";
	}

	// ------------------------------------------------------------------ tabs

	/**
	 * Draws a row of tabs. Coordinates are in the graphics' space; {@code offset} is added to the
	 * returned hit boxes so they end up in canvas coordinates.
	 *
	 * @param withAll whether to draw an "All" tab first (the separate window has one)
	 */
	private static final int ARROW_WIDTH = 16;
	private static final int LOCK_WIDTH = 20;

	/** Whether the tabs currently ignore clicks (set by the plugin). */
	@lombok.Setter
	private volatile boolean tabsLocked;

	List<TabHit> drawTabs(Graphics2D g, List<Conversation> tabs, @Nullable Conversation active, boolean withAll,
		int x, int y, int maxWidth, int height, Point mouse, Point offset, TabPager pager)
	{
		return drawTabs(g, tabs, active, withAll, x, y, maxWidth, height, mouse, offset, pager, true);
	}

	/** @param showSelected false to draw no tab as selected, e.g. while the split window is minimized */
	List<TabHit> drawTabs(Graphics2D g, List<Conversation> tabs, @Nullable Conversation active, boolean withAll,
		int x, int y, int maxWidth, int height, Point mouse, Point offset, TabPager pager, boolean showSelected)
	{
		g.setFont(FontManager.getRunescapeSmallFont());
		FontMetrics fm = g.getFontMetrics();
		tabGap = nativeButtonGap();

		int n = tabs.size();
		int[] widths = new int[n];
		int total = 0;
		for (int i = 0; i < n; i++)
		{
			widths[i] = tabWidth(fm, tabs.get(i));
			total += widths[i] + tabGap;
		}
		int allWidth = withAll ? tabWidth(fm, null) + tabGap : 0;

		// Page through the tabs when there are more than allowed, or they don't fit
		int maxVisible = Math.max(1, config.maxVisibleTabs());
		// No lock to show with no player tabs to lock
		boolean lockButton = config.tabLock() == TabLock.BUTTON && n > 0;
		int lockSpace = lockButton ? LOCK_WIDTH + tabGap : 0;
		boolean paging = n > maxVisible || allWidth + total + lockSpace > maxWidth;
		int available = maxWidth - allWidth - lockSpace - (paging ? 2 * (ARROW_WIDTH + tabGap) : 0);

		int first = paging ? Math.max(0, Math.min(pager.first, n - 1)) : 0;
		int activeIndex = active != null ? tabs.indexOf(active) : -1;
		// Bring a newly opened tab into view, but let the arrows scroll away from it afterwards
		boolean activeChanged = active != pager.lastActive;
		pager.lastActive = active;
		if (paging && activeIndex >= 0 && activeChanged)
		{
			if (activeIndex < first)
			{
				first = activeIndex;
			}
			while (activeIndex >= first + countFitting(widths, first, available, maxVisible) && first < activeIndex)
			{
				first++;
			}
		}
		if (paging)
		{
			// Don't leave empty room at the end when scrolled far right
			while (first > 0 && countFitting(widths, first - 1, available, maxVisible) == n - (first - 1))
			{
				first--;
			}
		}
		pager.first = first;
		int count = paging ? countFitting(widths, first, available, maxVisible) : n;

		BufferedImage sprite = buttonSprite();
		List<TabHit> hits = new ArrayList<>(count + 3);
		int tx = x;

		if (withAll)
		{
			hits.add(drawTab(g, fm, sprite, null, showSelected && active == null, tx, y, tabWidth(fm, null), height, mouse, offset));
			tx += allWidth;
		}

		boolean hiddenUnreadLeft = false;
		boolean hiddenUnreadRight = false;
		for (int i = 0; i < n; i++)
		{
			if (tabs.get(i).getUnread() > 0)
			{
				hiddenUnreadLeft |= i < first;
				hiddenUnreadRight |= i >= first + count;
			}
		}

		if (paging)
		{
			Rectangle left = new Rectangle(tx, y, ARROW_WIDTH, height);
			drawArrow(g, sprite, left, -1, first > 0, hiddenUnreadLeft, left.contains(mouse) && !tabsLocked);
			hits.add(new TabHit(null, translate(left, offset), null, -1));
			tx += ARROW_WIDTH + tabGap;
		}

		for (int i = first; i < first + count; i++)
		{
			Conversation c = tabs.get(i);
			hits.add(drawTab(g, fm, sprite, c, showSelected && c == active, tx, y, widths[i], height, mouse, offset));
			tx += widths[i] + tabGap;
		}

		if (paging)
		{
			// Right next to the last tab shown
			Rectangle right = new Rectangle(tx, y, ARROW_WIDTH, height);
			drawArrow(g, sprite, right, 1, first + count < n, hiddenUnreadRight, right.contains(mouse) && !tabsLocked);
			hits.add(new TabHit(null, translate(right, offset), null, 1));
			tx += ARROW_WIDTH + tabGap;
		}

		if (lockButton)
		{
			// Always the last stone, right of the tabs and the arrow
			Rectangle lock = new Rectangle(tx, y, LOCK_WIDTH, height);
			drawLock(g, sprite, lock, tabsLocked, lock.contains(mouse));
			hits.add(new TabHit(null, translate(lock, offset), null, TabHit.LOCK));
		}
		return hits;
	}

	/** A stone with a padlock, closed while the tabs are locked. */
	private void drawLock(Graphics2D g, @Nullable BufferedImage sprite, Rectangle r, boolean locked, boolean hover)
	{
		drawStone(g, sprite, r);
		if (hover)
		{
			drawHighlight(g, sprite, r, 25);
		}
		Color color = locked ? config.tabTextColor() : new Color(160, 150, 135);
		int cx = r.x + r.width / 2;
		int bodyW = 9;
		int bodyH = 7;
		int bodyX = cx - bodyW / 2;
		int bodyY = r.y + r.height / 2 - 1;
		// Shackle: closed sits on the body, open is lifted and shifted to the side
		int shackleX = locked ? bodyX + 1 : bodyX + 3;
		int shackleY = locked ? bodyY - 5 : bodyY - 7;
		for (int pass = 0; pass < 2; pass++)
		{
			int d = pass == 0 ? 1 : 0;
			g.setColor(pass == 0 ? Color.BLACK : color);
			g.setStroke(new java.awt.BasicStroke(2f));
			g.drawArc(shackleX + d, shackleY + d, bodyW - 3, 10, 0, 180);
			if (locked)
			{
				g.drawLine(shackleX + d, shackleY + 5 + d, shackleX + d, bodyY + d);
			}
			g.drawLine(shackleX + bodyW - 3 + d, shackleY + 5 + d, shackleX + bodyW - 3 + d, bodyY + d);
			g.setStroke(new java.awt.BasicStroke(1f));
			g.fillRect(bodyX + d, bodyY + d, bodyW, bodyH);
		}
	}

	private int tabWidth(FontMetrics fm, @Nullable Conversation c)
	{
		int w = fm.stringWidth(label(c)) + TEXT_PAD * 2 + (c != null ? CLOSE_SIZE + 4 : 0) + tabIconSpace(c);
		return Math.max(TAB_MIN_WIDTH, Math.min(TAB_MAX_WIDTH, w));
	}

	private int tabIconSpace(@Nullable Conversation c)
	{
		BufferedImage icon = c != null ? iconImage(c.getIcon()) : null;
		return icon != null ? icon.getWidth() + 1 : 0;
	}

	private int countFitting(int[] widths, int first, int available, int maxVisible)
	{
		int used = 0;
		int count = 0;
		for (int i = first; i < widths.length && count < maxVisible; i++)
		{
			if (count > 0 && used + widths[i] > available)
			{
				break;
			}
			used += widths[i] + tabGap;
			count++;
		}
		return Math.max(1, count);
	}

	private TabHit drawTab(Graphics2D g, FontMetrics fm, @Nullable BufferedImage sprite, @Nullable Conversation c,
		boolean isActive, int x, int y, int width, int height, Point mouse, Point offset)
	{
		Rectangle tab = new Rectangle(x, y, width, height);
		Rectangle close = c == null ? null
			: new Rectangle(tab.x + tab.width - CLOSE_SIZE - 5, tab.y + (height - CLOSE_SIZE) / 2, CLOSE_SIZE, CLOSE_SIZE);
		boolean hover = tab.contains(mouse) && !tabsLocked;

		boolean flashing = c != null && c.getUnread() > 0 && config.flashUnread();
		// Selected and hovered tabs look like the game's own chat buttons do
		BufferedImage stone = sprite;
		if (!flashing && isActive && selectedSprite != null)
		{
			stone = hover && selectedHoverSprite != null ? selectedHoverSprite : selectedSprite;
		}
		else if (!flashing && hover && hoverSprite != null)
		{
			stone = hoverSprite;
		}
		drawStone(g, stone, tab);
		if (flashing)
		{
			drawFlash(g, sprite, tab);
		}
		else if (isActive && selectedSprite == null)
		{
			drawHighlight(g, sprite, tab, 45);
		}
		else if (hover && stone == sprite)
		{
			drawHighlight(g, sprite, tab, 20);
		}

		Color textColor = config.tabTextColor();
		// A friend who has been offline for a while (longer than a world hop takes) gets a greyed-out name,
		// faded in and out over a second
		float grey = c != null ? c.grey(System.currentTimeMillis()) : 0f;
		if (grey > 0f)
		{
			textColor = blend(textColor, OFFLINE_TAB_TEXT, grey);
		}
		int iconSpace = tabIconSpace(c);
		int maxLabel = tab.width - TEXT_PAD * 2 - (close != null ? CLOSE_SIZE + 2 : 0) - iconSpace;
		String text = truncate(label(c), fm, maxLabel);
		int textX = close != null ? tab.x + TEXT_PAD : tab.x + (tab.width - fm.stringWidth(text) - iconSpace) / 2;
		if (iconSpace > 0)
		{
			BufferedImage icon = iconImage(c.getIcon());
			g.drawImage(icon, textX, tab.y + (height - icon.getHeight()) / 2, null);
			textX += iconSpace;
		}
		int textY = tab.y + (height + fm.getAscent() - fm.getDescent()) / 2;
		drawShadowed(g, text, textX, textY, isActive ? brighter(textColor) : textColor);

		if (close != null)
		{
			drawCross(g, close, close.contains(mouse) ? CLOSE_HOVER : CLOSE_COLOR);
		}
		if (c != null && c.isPinned())
		{
			// A small marker in the top-left corner for a pinned tab
			g.setColor(Color.BLACK);
			g.fillPolygon(new int[]{tab.x + 3, tab.x + 9, tab.x + 3}, new int[]{tab.y + 3, tab.y + 3, tab.y + 9}, 3);
			g.setColor(textColor);
			g.fillPolygon(new int[]{tab.x + 2, tab.x + 8, tab.x + 2}, new int[]{tab.y + 2, tab.y + 2, tab.y + 8}, 3);
		}
		return new TabHit(c, translate(tab, offset), close == null ? null : translate(close, offset), 0);
	}

	private static final Color OFFLINE_TAB_TEXT = new Color(110, 110, 110);

	private static Color blend(Color from, Color to, float t)
	{
		return new Color(
			Math.round(from.getRed() + (to.getRed() - from.getRed()) * t),
			Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t),
			Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t));
	}

	/** The "Tab opacity" setting, from 0 to 1. */
	private float stoneOpacity()
	{
		return Math.max(0, Math.min(100, config.tabOpacity())) / 100f;
	}

	private void drawStone(Graphics2D g, @Nullable BufferedImage sprite, Rectangle r)
	{
		float opacity = stoneOpacity();
		if (opacity <= 0f)
		{
			return;
		}
		java.awt.Composite old = g.getComposite();
		if (opacity < 1f)
		{
			g.setComposite(java.awt.AlphaComposite.SrcOver.derive(opacity));
		}
		if (sprite != null)
		{
			drawNineSlice(g, sprite, r);
		}
		else
		{
			g.setColor(FALLBACK_TAB);
			g.fillRect(r.x, r.y, r.width, r.height);
			g.setColor(FALLBACK_BORDER);
			g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
		}
		g.setComposite(old);
	}

	/** A small stone button with a triangle; it pulses if an unread tab is hidden on that side. */
	private void drawArrow(Graphics2D g, @Nullable BufferedImage sprite, Rectangle r, int direction, boolean enabled,
		boolean unreadHidden, boolean hover)
	{
		drawStone(g, sprite, r);
		if (unreadHidden && config.flashUnread())
		{
			drawFlash(g, sprite, r);
		}
		else if (hover && enabled)
		{
			drawHighlight(g, sprite, r, 25);
		}

		int cx = r.x + r.width / 2;
		int cy = r.y + r.height / 2;
		int[] xs = direction < 0 ? new int[]{cx + 2, cx + 2, cx - 3} : new int[]{cx - 2, cx - 2, cx + 3};
		int[] ys = new int[]{cy - 5, cy + 5, cy};
		g.setColor(Color.BLACK);
		g.fillPolygon(new int[]{xs[0] + 1, xs[1] + 1, xs[2] + 1}, new int[]{ys[0] + 1, ys[1] + 1, ys[2] + 1}, 3);
		g.setColor(enabled ? config.tabTextColor() : new Color(110, 100, 90));
		g.fillPolygon(xs, ys, 3);
	}

	// ------------------------------------------------------------------ flashing

	/** Tinted sprite copies per source sprite and colour. */
	private final java.util.Map<BufferedImage, java.util.Map<Integer, BufferedImage>> tinted = new java.util.IdentityHashMap<>();

	/**
	 * Lightens the whole stone, edges included, by drawing a white-tinted copy of the sprite on top.
	 */
	private void drawHighlight(Graphics2D g, @Nullable BufferedImage sprite, Rectangle r, int alpha)
	{
		java.awt.Composite old = g.getComposite();
		// See-through stones get a see-through highlight too
		float a = alpha / 255f * stoneOpacity();
		if (a <= 0f)
		{
			return;
		}
		g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, a));
		if (sprite != null)
		{
			drawNineSlice(g, tint(sprite, Color.WHITE), r);
		}
		else
		{
			g.setColor(Color.WHITE);
			g.fillRect(r.x, r.y, r.width, r.height);
		}
		g.setComposite(old);
	}

	/**
	 * Pulses the tab with the flash colour by drawing a colourised copy of the stone sprite on top,
	 * so the stone's texture and edges still show through.
	 */
	private void drawFlash(Graphics2D g, @Nullable BufferedImage sprite, Rectangle tab)
	{
		Color flash = config.flashColor();
		// Smooth pulse from 0 to 1 and back, once per FLASH_PERIOD_MS * 2
		double phase = (System.currentTimeMillis() % (FLASH_PERIOD_MS * 2)) / (double) (FLASH_PERIOD_MS * 2);
		float pulse = (float) (0.5 - 0.5 * Math.cos(phase * 2 * Math.PI));
		float alpha = pulse * flash.getAlpha() / 255f;
		if (alpha <= 0.01f)
		{
			return;
		}

		java.awt.Composite old = g.getComposite();
		g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, alpha));
		if (sprite != null)
		{
			drawNineSlice(g, tint(sprite, flash), tab);
		}
		else
		{
			g.setColor(new Color(flash.getRed(), flash.getGreen(), flash.getBlue()));
			g.fillRect(tab.x + 2, tab.y + 2, tab.width - 4, tab.height - 4);
		}
		g.setComposite(old);
	}

	/**
	 * A copy of the sprite where every pixel takes the flash colour, keeping the stone's light and dark
	 * so the texture stays visible. Cached until the sprite or colour changes.
	 */
	private BufferedImage tint(BufferedImage src, Color color)
	{
		Color opaque = new Color(color.getRed(), color.getGreen(), color.getBlue());
		if (tinted.size() > 8)
		{
			tinted.clear();
		}
		java.util.Map<Integer, BufferedImage> forSprite = tinted.computeIfAbsent(src, k -> new java.util.HashMap<>());
		BufferedImage cached = forSprite.get(opaque.getRGB());
		if (cached != null)
		{
			return cached;
		}

		int w = src.getWidth();
		int h = src.getHeight();
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++)
		{
			for (int x = 0; x < w; x++)
			{
				int argb = src.getRGB(x, y);
				int a = argb >>> 24;
				if (a == 0)
				{
					continue;
				}
				int r = (argb >> 16) & 0xFF;
				int gr = (argb >> 8) & 0xFF;
				int b = argb & 0xFF;
				// Stone is mid-dark grey/brown; scale its brightness so the texture keeps its contrast
				double lum = (0.299 * r + 0.587 * gr + 0.114 * b) / 255.0;
				double k = Math.min(1.25, 0.25 + lum * 2.2);
				int nr = (int) Math.min(255, opaque.getRed() * k);
				int ng = (int) Math.min(255, opaque.getGreen() * k);
				int nb = (int) Math.min(255, opaque.getBlue() * k);
				out.setRGB(x, y, (a << 24) | (nr << 16) | (ng << 8) | nb);
			}
		}

		forSprite.put(opaque.getRGB(), out);
		return out;
	}

	private static Rectangle translate(Rectangle r, Point offset)
	{
		return new Rectangle(r.x + offset.x, r.y + offset.y, r.width, r.height);
	}

	private static Color brighter(Color c)
	{
		return new Color(Math.min(255, c.getRed() + 60), Math.min(255, c.getGreen() + 60), Math.min(255, c.getBlue() + 60));
	}

	private static String label(@Nullable Conversation c)
	{
		if (c == null)
		{
			return "All";
		}
		int unread = c.getUnread();
		return unread > 0 ? c.getDisplayName() + " (" + unread + ")" : c.getDisplayName();
	}

	private static String truncate(String s, FontMetrics fm, int max)
	{
		if (fm.stringWidth(s) <= max)
		{
			return s;
		}
		for (int len = s.length() - 1; len > 0; len--)
		{
			String t = s.substring(0, len) + "..";
			if (fm.stringWidth(t) <= max)
			{
				return t;
			}
		}
		return "..";
	}

	private static void drawCross(Graphics2D g, Rectangle r, Color color)
	{
		g.setColor(Color.BLACK);
		g.drawLine(r.x + 1, r.y + 1, r.x + r.width, r.y + r.height);
		g.drawLine(r.x + 1, r.y + r.height, r.x + r.width, r.y + 1);
		g.setColor(color);
		g.drawLine(r.x, r.y, r.x + r.width - 1, r.y + r.height - 1);
		g.drawLine(r.x, r.y + r.height - 1, r.x + r.width - 1, r.y);
	}

	/**
	 * The sprite most native chat filter buttons share is their normal (not selected) state.
	 */
	@Nullable
	private BufferedImage buttonSprite()
	{
		Map<Integer, Integer> counts = new HashMap<>();
		for (int id : FILTER_GRAPHICS)
		{
			Widget w = client.getWidget(id);
			if (w != null && w.getSpriteId() > 0)
			{
				counts.merge(w.getSpriteId(), 1, Integer::sum);
			}
		}
		int best = -1;
		int bestCount = 0;
		for (Map.Entry<Integer, Integer> e : counts.entrySet())
		{
			if (e.getValue() > bestCount)
			{
				best = e.getKey();
				bestCount = e.getValue();
			}
		}
		// The game's own selected and hovered looks, when the buttons use the chat tab sprites
		boolean nativeButtons = best == SpriteID.ChatTabButton.BUTTON;
		selectedSprite = nativeButtons ? spriteManager.getSprite(SpriteID.ChatTabButton.SELECTED, 0) : null;
		selectedHoverSprite = nativeButtons ? spriteManager.getSprite(SpriteID.ChatTabButton.SELECTED_HOVERED, 0) : null;
		hoverSprite = nativeButtons ? spriteManager.getSprite(SpriteID.ChatTabButton.HOVERED, 0) : null;
		return best > 0 ? spriteManager.getSprite(best, 0) : null;
	}

	@Nullable
	private BufferedImage selectedSprite;
	@Nullable
	private BufferedImage selectedHoverSprite;
	@Nullable
	private BufferedImage hoverSprite;

	private static void drawNineSlice(Graphics2D g, BufferedImage img, Rectangle r)
	{
		int sw = img.getWidth();
		int sh = img.getHeight();
		int edge = Math.min(6, Math.min(sw, r.width) / 3);
		int vEdge = Math.min(6, Math.min(sh, r.height) / 3);

		int[] sx = {0, edge, sw - edge, sw};
		int[] sy = {0, vEdge, sh - vEdge, sh};
		int[] dx = {r.x, r.x + edge, r.x + r.width - edge, r.x + r.width};
		int[] dy = {r.y, r.y + vEdge, r.y + r.height - vEdge, r.y + r.height};

		for (int row = 0; row < 3; row++)
		{
			for (int col = 0; col < 3; col++)
			{
				g.drawImage(img,
					dx[col], dy[row], dx[col + 1], dy[row + 1],
					sx[col], sy[row], sx[col + 1], sy[row + 1],
					null);
			}
		}
	}

	// ------------------------------------------------------------------ messages

	/**
	 * Draws messages bottom-up inside {@code area}.
	 *
	 * @return the maximum scroll offset, in lines
	 */
	/**
	 * Where and how lines are drawn inside an area.
	 */
	@Value
	static class Layout
	{
		/** Space between the left edge of the area and the text. */
		int leftPad;
		/** Distance from the bottom of the area up to the baseline of the newest line. */
		int bottomBaseline;
		int lineHeight;
		/** Draw text with a drop shadow, like the transparent chatbox does. */
		boolean shadow;
		/** Draw a small scrollbar of our own. */
		boolean drawBar;
	}

	Layout windowLayout(Graphics2D g)
	{
		return new Layout(4, 5, lineHeight(g), true, true);
	}

	int drawMessages(Graphics2D g, Rectangle area, List<List<Run>> lines, int scroll, String emptyHint, boolean scrollbar)
	{
		return drawMessages(g, area, lines, scroll, emptyHint, new Layout(4, 5, lineHeight(g), true, scrollbar));
	}

	int lineHeight(Graphics2D g)
	{
		return g.getFontMetrics(FontManager.getRunescapeFont()).getAscent() + 2;
	}

	/**
	 * @param leftPad space between the left edge of {@code area} and the text
	 * @param shadow  whether to draw text with a drop shadow, like the transparent chatbox does
	 */
	int drawMessages(Graphics2D g, Rectangle area, List<List<Run>> lines, int scroll, String emptyHint, Layout layout)
	{
		int leftPad = layout.getLeftPad();
		boolean shadow = layout.isShadow();
		boolean drawBar = layout.isDrawBar();
		Shape oldClip = g.getClip();
		g.clipRect(area.x, area.y, area.width, area.height);

		g.setFont(FontManager.getRunescapeFont());
		FontMetrics fm = g.getFontMetrics();
		int lineHeight = Math.max(8, layout.getLineHeight());
		int bottomBaseline = area.y + area.height - layout.getBottomBaseline();

		if (lines.isEmpty())
		{
			drawText(g, emptyHint, area.x + leftPad, bottomBaseline, shadow ? HINT_COLOR : Color.DARK_GRAY, shadow);
			g.setClip(oldClip);
			return 0;
		}

		int visible = Math.max(1, (bottomBaseline - area.y + 2) / lineHeight);
		int maxScroll = Math.max(0, lines.size() - visible);
		scroll = Math.max(0, Math.min(scroll, maxScroll));

		int end = lines.size() - scroll;
		int start = Math.max(0, end - visible);
		int baseline = bottomBaseline;
		// Whose line each drawn line is (a wrapped message's later lines belong to its first), for right-clicks
		String[] players = new String[end - start];
		String player = null;
		for (int i = 0; i < end; i++)
		{
			boolean named = false;
			for (Run run : lines.get(i))
			{
				if (run.getPlayer() != null || (run.getText() != null && run.getText().endsWith(": ") && run.getIcon() < 0))
				{
					player = run.getPlayer();
					named = true;
					break;
				}
			}
			if (!named && lines.get(i).size() == 1 && lines.get(i).get(0).getColor() == DATE_COLOR)
			{
				player = null;
			}
			if (i >= start)
			{
				players[i - start] = player;
			}
		}
		lineHits.clear();
		for (int i = end - 1; i >= start; i--)
		{
			if (players[i - start] != null)
			{
				lineHits.add(new LineHit(new Rectangle(area.x, baseline - lineHeight + 3, area.width, lineHeight), players[i - start]));
			}
			int x = area.x + leftPad;
			for (Run run : lines.get(i))
			{
				if (run.getIcon() >= 0)
				{
					drawIcon(g, run.getIcon(), x, baseline);
					x += iconWidth(run.getIcon());
					continue;
				}
				drawText(g, run.getText(), x, baseline, run.getColor(), shadow);
				x += fm.stringWidth(run.getText());
			}
			baseline -= lineHeight;
		}

		if (drawBar && maxScroll > 0)
		{
			int barX = area.x + area.width - 5;
			int trackH = area.height - 4;
			int thumbH = Math.max(10, trackH * visible / lines.size());
			int thumbY = area.y + 2 + (trackH - thumbH) * (maxScroll - scroll) / maxScroll;
			g.setColor(new Color(0, 0, 0, 90));
			g.fillRect(barX, area.y + 2, 3, trackH);
			g.setColor(new Color(255, 255, 255, 160));
			g.fillRect(barX, thumbY, 3, thumbH);
		}

		g.setClip(oldClip);
		return maxScroll;
	}

	/**
	 * Builds the coloured, word-wrapped lines for a set of messages.
	 *
	 * @param conversationView true when showing one conversation ("Name: text"), false for the All
	 *                         view ("From Name: text" / "To Name: text")
	 */
	List<List<Run>> buildLines(List<PmMessage> messages, boolean conversationView, int width, boolean transparent)
	{
		FontMetrics fm = metrics();
		return buildLines(messages, conversationView, width, transparent, fm::stringWidth);
	}

	/**
	 * @param measure text width in pixels, e.g. the game's own font for text the game will draw
	 */
	List<List<Run>> buildLines(List<PmMessage> messages, boolean conversationView, int width, boolean transparent,
		java.util.function.ToIntFunction<String> measure)
	{
		String own = ownName();
		boolean timestamps = config.showTimestamps();
		// Same defaults as the game uses for private messages in the chatbox
		Color plain = transparent ? Color.WHITE : Color.BLACK;
		Color textColor = orDefault(config.pmTextColor(),
			transparent ? JagexColors.CHAT_PRIVATE_MESSAGE_TEXT_TRANSPARENT_BACKGROUND : JagexColors.CHAT_PRIVATE_MESSAGE_TEXT_OPAQUE_BACKGROUND);
		Color inName = orDefault(config.theirNameColor(), plain);
		Color outName = orDefault(config.yourNameColor(), plain);
		Color timeColor = plain;
		Color earlier = config.earlierSessionColor();
		long start = earlier != null && earlier.getAlpha() > 0 ? sessionStart : 0;
		Color earlierColor = earlier != null ? new Color(earlier.getRGB() & 0xFFFFFF) : null;
		Color normalText = textColor;
		Color normalIn = inName;
		Color normalOut = outName;
		Color normalPlain = plain;

		List<List<Run>> lines = new ArrayList<>();
		// A line with the date between messages from different days (none if it's all from today)
		boolean dates = config.dateSeparators() && !messages.isEmpty()
			&& dayOf(messages.get(0).getTimestamp()) != dayOf(System.currentTimeMillis());
		long lastDay = Long.MIN_VALUE;
		for (PmMessage m : messages)
		{
			long day = dayOf(m.getTimestamp());
			if (dates && day != lastDay)
			{
				List<Run> separator = new ArrayList<>();
				separator.add(new Run("— " + dayLabel(m.getTimestamp()) + " —", DATE_COLOR));
				lines.add(separator);
			}
			lastDay = day;
			// Saved messages from before this login are shown in one colour of their own
			boolean old = start > 0 && m.getTimestamp() < start;
			textColor = old ? earlierColor : normalText;
			inName = old ? earlierColor : normalIn;
			outName = old ? earlierColor : normalOut;
			plain = old ? earlierColor : normalPlain;
			timeColor = plain;
			List<Run> runs = new ArrayList<>();
			if (timestamps)
			{
				runs.add(new Run("[" + timeFormat.format(new Date(m.getTimestamp())) + "] ", timeColor));
			}
			int partnerIcon = iconLookup.applyAsInt(m.getPartner());
			if (conversationView)
			{
				int icon = m.isOutgoing() ? ownIcon : partnerIcon;
				if (icon >= 0)
				{
					runs.add(new Run("", m.isOutgoing() ? outName : inName, icon));
				}
				runs.add(m.isOutgoing() ? new Run(own + ": ", outName) : new Run(m.getPartner() + ": ", inName, -1, m.getPartner()));
			}
			else
			{
				runs.add(new Run(m.isOutgoing() ? "To " : "From ", plain));
				if (partnerIcon >= 0)
				{
					runs.add(new Run("", m.isOutgoing() ? outName : inName, partnerIcon));
				}
				runs.add(new Run(m.getPartner() + ": ", m.isOutgoing() ? outName : inName, -1, m.getPartner()));
			}
			if (old)
			{
				// One colour throughout, but keep the icons
				addTextRuns(runs, m, textColor, textColor, iconStore, false);
			}
			else
			{
				addTextRuns(runs, m, textColor, config.commandHighlightColor(), iconStore, true);
			}
			wrap(runs, measure, width, lines);
		}
		return lines;
	}

	private static final java.util.regex.Pattern TAG = java.util.regex.Pattern.compile("<([^>]*)>");

	/** The message text, split into coloured runs when it carries the game's colour tags. */
	/** @param highlight colour for the highlighted parts (e.g. a chat command's answer), or null for the game's */
	private void addTextRuns(List<Run> runs, PmMessage m, Color textColor, @Nullable Color highlight,
		@Nullable IconStore icons, boolean thisSession)
	{
		String rich = m.getRich();
		if (rich == null)
		{
			addPlainRuns(runs, m.getText(), textColor);
			return;
		}
		Color color = textColor;
		StringBuilder text = new StringBuilder();
		java.util.regex.Matcher matcher = TAG.matcher(rich);
		int last = 0;
		while (matcher.find())
		{
			text.append(rich, last, matcher.start());
			last = matcher.end();
			String tag = matcher.group(1);
			Color next = color;
			if (tag.equals("lt"))
			{
				text.append('<');
				continue;
			}
			else if (tag.equals("gt"))
			{
				text.append('>');
				continue;
			}
			else if (tag.startsWith("col=") && tag.length() >= 10)
			{
				try
				{
					next = highlight != null ? highlight : new Color(Integer.parseInt(tag.substring(4, 10), 16));
				}
				catch (NumberFormatException ignored)
				{
					// keep the colour
				}
			}
			else if (tag.equals("/col") || tag.equals("colNORMAL"))
			{
				next = textColor;
			}
			else if (tag.equals("colHIGHLIGHT"))
			{
				next = highlight != null ? highlight : Color.WHITE;
			}
			else if (tag.startsWith("icon=") && icons != null)
			{
				// An icon kept by the plugin, so it shows in later sessions too
				int icon = icons.index(tag.substring(5));
				if (icon >= 0)
				{
					if (text.length() > 0)
					{
						runs.add(new Run(text.toString(), color));
						text.setLength(0);
					}
					runs.add(new Run("", color, icon));
				}
				continue;
			}
			else if (tag.startsWith("img=") && !thisSession)
			{
				// An icon number from an earlier session points at a different icon now: leave it out
				continue;
			}
			else if (tag.startsWith("img="))
			{
				// An icon in the text, e.g. the item icons RuneProfile adds to its answers
				try
				{
					int icon = Integer.parseInt(tag.substring(4));
					if (text.length() > 0)
					{
						runs.add(new Run(text.toString(), color));
						text.setLength(0);
					}
					runs.add(new Run("", color, icon));
				}
				catch (NumberFormatException ignored)
				{
					// not an icon
				}
				continue;
			}
			// Other tags are dropped
			if (!next.equals(color))
			{
				if (text.length() > 0)
				{
					runs.add(new Run(text.toString(), color));
					text.setLength(0);
				}
				color = next;
			}
		}
		text.append(rich.substring(last));
		if (text.length() > 0)
		{
			runs.add(new Run(text.toString(), color));
		}
	}

	/** Plain text, with the words the Emojis plugin would turn into emojis drawn as them (while it's on). */
	private void addPlainRuns(List<Run> runs, String text, Color color)
	{
		java.util.function.ToIntFunction<String> lookup = emojis;
		if (lookup == null)
		{
			runs.add(new Run(text, color));
			return;
		}
		StringBuilder pending = new StringBuilder();
		String[] words = text.split(" ", -1);
		for (int i = 0; i < words.length; i++)
		{
			int icon = words[i].isEmpty() ? -1 : lookup.applyAsInt(words[i]);
			if (icon >= 0)
			{
				if (pending.length() > 0)
				{
					runs.add(new Run(pending.toString(), color));
					pending.setLength(0);
				}
				runs.add(new Run("", color, icon));
			}
			else
			{
				pending.append(words[i]);
			}
			if (i < words.length - 1)
			{
				pending.append(' ');
			}
		}
		if (pending.length() > 0)
		{
			runs.add(new Run(pending.toString(), color));
		}
	}

	private static final Color DATE_COLOR = new Color(140, 140, 140);

	/** Days since the epoch in the local time zone. */
	private static long dayOf(long time)
	{
		return Math.floorDiv(time + java.util.TimeZone.getDefault().getOffset(time), 86_400_000L);
	}

	/** "Today", "Yesterday" or e.g. "Wednesday 24 December". */
	private static String dayLabel(long time)
	{
		long days = dayOf(System.currentTimeMillis()) - dayOf(time);
		if (days == 0)
		{
			return "Today";
		}
		if (days == 1)
		{
			return "Yesterday";
		}
		return new SimpleDateFormat(days < 300 ? "EEEE d MMMM" : "d MMMM yyyy", java.util.Locale.ENGLISH).format(new Date(time));
	}

	private static Color orDefault(@Nullable Color configured, Color fallback)
	{
		return configured != null ? configured : fallback;
	}

	FontMetrics metrics()
	{
		BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		try
		{
			return g.getFontMetrics(FontManager.getRunescapeFont());
		}
		finally
		{
			g.dispose();
		}
	}

	private void wrap(List<Run> runs, java.util.function.ToIntFunction<String> fm, int width, List<List<Run>> out)
	{
		List<Run> line = new ArrayList<>();
		int lineWidth = 0;

		for (Run run : runs)
		{
			if (run.getIcon() >= 0)
			{
				int iw = iconWidth(run.getIcon());
				if (lineWidth + iw > width && lineWidth > 0)
				{
					out.add(line);
					line = new ArrayList<>();
					lineWidth = 0;
				}
				line.add(run);
				lineWidth += iw;
				continue;
			}
			List<String> words = new ArrayList<>();
			int startIdx = 0;
			String s = run.getText();
			for (int i = 0; i < s.length(); i++)
			{
				if (s.charAt(i) == ' ')
				{
					words.add(s.substring(startIdx, i + 1));
					startIdx = i + 1;
				}
			}
			if (startIdx < s.length())
			{
				words.add(s.substring(startIdx));
			}

			StringBuilder current = new StringBuilder();
			for (String word : words)
			{
				int ww = fm.applyAsInt(word);
				if (lineWidth + ww > width && lineWidth > 0)
				{
					if (current.length() > 0)
					{
						line.add(new Run(current.toString(), run.getColor(), -1, run.getPlayer()));
						current.setLength(0);
					}
					out.add(line);
					line = new ArrayList<>();
					lineWidth = 0;
					word = word.replaceFirst("^ +", "");
					ww = fm.applyAsInt(word);
				}

				while (ww > width && word.length() > 1)
				{
					int cut = 1;
					while (cut < word.length() && fm.applyAsInt(word.substring(0, cut + 1)) <= width)
					{
						cut++;
					}
					out.add(Collections.singletonList(new Run(word.substring(0, cut), run.getColor(), -1, run.getPlayer())));
					word = word.substring(cut);
					ww = fm.applyAsInt(word);
				}

				current.append(word);
				lineWidth += ww;
			}
			if (current.length() > 0)
			{
				line.add(new Run(current.toString(), run.getColor(), -1, run.getPlayer()));
			}
		}
		if (!line.isEmpty())
		{
			out.add(line);
		}
	}

	/**
	 * A line as text the game can draw itself, with a colour tag per run.
	 */
	static String toTaggedText(List<Run> line)
	{
		StringBuilder sb = new StringBuilder();
		for (Run run : line)
		{
			if (run.getIcon() >= 0)
			{
				sb.append("<img=").append(run.getIcon()).append('>');
				continue;
			}
			sb.append("<col=").append(String.format("%06x", run.getColor().getRGB() & 0xFFFFFF)).append('>')
				.append(run.getText().replace("<", "<lt>").replace(">", "<gt>"))
				.append("</col>");
		}
		return sb.toString();
	}

	static void drawText(Graphics2D g, String text, int x, int y, Color color, boolean shadow)
	{
		if (shadow)
		{
			drawShadowed(g, text, x, y, color);
		}
		else
		{
			g.setColor(color);
			g.drawString(text, x, y);
		}
	}

	static void drawShadowed(Graphics2D g, String text, int x, int y, Color color)
	{
		g.setColor(Color.BLACK);
		g.drawString(text, x + 1, y + 1);
		g.setColor(color);
		g.drawString(text, x, y);
	}

	/** A drawn line and whose it is, in the coordinates it was drawn in. */
	@Value
	static class LineHit
	{
		Rectangle bounds;
		String player;
	}

	/** The lines the last drawMessages call drew with a player's name. Client thread. */
	final List<LineHit> lineHits = new ArrayList<>();

	@Value
	@lombok.AllArgsConstructor
	static class Run
	{
		String text;
		Color color;
		/** A chat icon drawn instead of text, or -1. */
		int icon;
		/** On the other player's name: whose line it is, for their right-click menu. */
		String player;

		Run(String text, Color color)
		{
			this(text, color, -1, null);
		}

		Run(String text, Color color, int icon)
		{
			this(text, color, icon, null);
		}
	}

	/**
	 * Caches wrapped lines so they are only rebuilt when something changes.
	 */
	static class LineCache
	{
		private Object source;
		private int version = -1;
		private int width = -1;
		private long settingsHash;
		private List<List<Run>> lines = Collections.emptyList();

		boolean isValid(Object source, int version, int width, long settingsHash)
		{
			return source == this.source && version == this.version && width == this.width && settingsHash == this.settingsHash;
		}

		void store(Object source, int version, int width, long settingsHash, List<List<Run>> lines)
		{
			this.source = source;
			this.version = version;
			this.width = width;
			this.settingsHash = settingsHash;
			this.lines = lines;
		}

		List<List<Run>> get()
		{
			return lines;
		}
	}

	/**
	 * Anything that changes how lines look, so the cache is rebuilt when settings or the player name change.
	 */
	private static int rgb(@Nullable Color c)
	{
		return c == null ? 1 : c.getRGB();
	}

	long settingsHash()
	{
		long h = config.showTimestamps() ? 1 : 0;
		h = h * 31 + rgb(config.pmTextColor());
		h = h * 31 + rgb(config.theirNameColor());
		h = h * 31 + rgb(config.yourNameColor());
		h = h * 31 + ownName().hashCode();
		h = h * 31 + ownIcon;
		h = h * 31 + config.earlierSessionColor().getRGB();
		h = h * 31 + rgb(config.commandHighlightColor());
		IconStore icons = iconStore;
		h = h * 31 + (icons != null ? icons.getVersion() : 0);
		h = h * 31 + (emojis != null ? emojiVersion + 1 : 0);
		// The date lines say "Today" and "Yesterday", so rebuild when the day changes
		h = h * 31 + (config.dateSeparators() ? dayOf(System.currentTimeMillis()) : -1);
		h = h * 31 + sessionStart;
		h = h * 31 + sessionFilter();
		return h;
	}

	/**
	 * Wrapped lines for the given view, using the cache when possible.
	 */
	/** The lines of a conversation, leaving out messages older than {@code since} (0 keeps them all). */
	List<List<Run>> lines(LineCache cache, @Nullable Conversation conversation, List<PmMessage> allMessages, int allVersion, int width, boolean transparent,
		long since)
	{
		FontMetrics fm = metrics();
		return lines(cache, conversation, allMessages, allVersion, width, transparent, fm::stringWidth, since);
	}

	/** "Display history in tabs": the oldest message the tabs show, or 0 for all of them. */
	private long sessionFilter()
	{
		HistoryRetention show = config.tabHistory();
		if (show == HistoryRetention.NOTHING)
		{
			// Only this login's messages
			return sessionStart;
		}
		// Whole minutes, so the drawn lines aren't rebuilt every frame
		long minute = System.currentTimeMillis() / 60_000 * 60_000;
		return show.cutoff(minute);
	}

	private List<List<Run>> lines(LineCache cache, @Nullable Conversation conversation, List<PmMessage> allMessages, int allVersion, int width, boolean transparent,
		java.util.function.ToIntFunction<String> measure, long since)
	{
		since = Math.max(since, sessionFilter());
		Object source = conversation != null ? conversation : allMessages;
		int version = conversation != null ? conversation.getVersion() : allVersion;
		long hash = (settingsHash() * 2 + (transparent ? 1 : 0)) * 31 + since;
		Object key = source == allMessages ? LineCache.class : source;
		if (!cache.isValid(key, version, width, hash))
		{
			List<PmMessage> messages = conversation != null ? conversation.getMessages() : allMessages;
			if (since > 0)
			{
				List<PmMessage> recent = new ArrayList<>();
				for (PmMessage m : messages)
				{
					if (m.getTimestamp() >= since)
					{
						recent.add(m);
					}
				}
				messages = recent;
			}
			cache.store(key, version, width, hash, buildLines(messages, conversation != null, width, transparent, measure));
		}
		return cache.get();
	}

	List<List<Run>> lines(LineCache cache, @Nullable Conversation conversation, List<PmMessage> allMessages, int allVersion, int width, boolean transparent)
	{
		FontMetrics fm = metrics();
		return lines(cache, conversation, allMessages, allVersion, width, transparent, fm::stringWidth);
	}

	List<List<Run>> lines(LineCache cache, @Nullable Conversation conversation, List<PmMessage> allMessages, int allVersion, int width, boolean transparent,
		java.util.function.ToIntFunction<String> measure)
	{
		return lines(cache, conversation, allMessages, allVersion, width, transparent, measure, 0);
	}
}
