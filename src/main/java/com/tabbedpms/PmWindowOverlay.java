package com.tabbedpms;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.Collections;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * The split window: an "All" tab plus one tab per player. Move it with Alt + drag,
 * and resize it by Alt + dragging its edges.
 */
class PmWindowOverlay extends Overlay implements TabSurface
{
	private static final Dimension DEFAULT_SIZE = new Dimension(380, 160);
	private static final int MIN_WIDTH = 160;
	private static final int MIN_HEIGHT = 70;
	private static final int PAD = 3;

	private final Client client;
	private final TabbedPmsPlugin plugin;
	private final TabbedPmsConfig config;
	private final PmRenderer renderer;
	private final PmRenderer.LineCache cache = new PmRenderer.LineCache();

	private volatile List<TabHit> tabHits = Collections.emptyList();
	private final TabPager pager = new TabPager();
	private volatile Rectangle historyBounds;
	/** The picture the box is drawn on while it fades out. Client thread. */
	private java.awt.image.BufferedImage fadeLayer;
	/** The conversation lines with a player's name, in canvas coordinates, for their right-click menu. */
	private volatile List<PmRenderer.LineHit> nameHits = Collections.emptyList();
	private volatile Rectangle windowBounds;
	/** The resize grip in the bottom-right corner, in canvas coordinates. */
	private volatile Rectangle gripBounds;
	private static final int GRIP = 12;
	private Point resizeStart;
	private Dimension resizeStartSize;
	private volatile Point resizeStartLocation;
	private Point moveStart;
	private Point moveStartLocation;
	/** Size and place while being dragged; otherwise they come from the config. */
	private volatile Dimension dragSize;
	/** The window's full size as last drawn (with "Max lines", the height that fits its messages). */
	private volatile Dimension lastSize;
	/** The message line height, as last drawn. */
	private volatile int lineHeight = -1;
	private volatile Point dragLocation;
	/** Where the window's place starts on screen (its top-left), as last drawn. */
	private volatile Point origin;

	private final net.runelite.client.config.ConfigManager configManager;

	@Inject
	PmWindowOverlay(Client client, TabbedPmsPlugin plugin, TabbedPmsConfig config, PmRenderer renderer,
		net.runelite.client.config.ConfigManager configManager)
	{
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		this.renderer = renderer;
		this.configManager = configManager;
		// Under the game's interfaces, so the bank, shops and so on are never covered by the window.
		// RuneLite draws an overlay it has moved above all interfaces, so the window places itself
		// (Alt + drag to move, the grip to resize) and stays an unmoved, dynamic overlay.
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.UNDER_WIDGETS);
		setPriority(PRIORITY_HIGH);
		setMovable(false);
		setResizable(false);
	}

	private Dimension currentSize()
	{
		Dimension drag = dragSize;
		if (drag != null)
		{
			return drag;
		}
		if (config.windowWidth() > 0 && config.windowHeight() > 0)
		{
			return new Dimension(config.windowWidth(), config.windowHeight());
		}
		// The size RuneLite kept from before the window placed itself
		Dimension preferred = getPreferredSize();
		if (preferred != null)
		{
			return preferred;
		}
		// Until resized: as wide as the chatbox
		Rectangle chat = chatboxBounds();
		return chat != null ? new Dimension(Math.max(MIN_WIDTH, chat.width), DEFAULT_SIZE.height) : DEFAULT_SIZE;
	}

	/** Where the game's chatbox is on screen, as last seen while drawing (null while it isn't shown). */
	private volatile Rectangle chatbox;

	private Rectangle chatboxBounds()
	{
		return chatbox;
	}

	/** Where the tabs start when they sit above the chatbox (in line with the "All" chat button), or -1. */
	private volatile int chatTabsLeft = -1;

	/**
	 * Client thread: look up where the chatbox is now: its message area while it's open, otherwise its row of
	 * buttons, just like the tabs above the chatbox use.
	 */
	private void readChatbox()
	{
		net.runelite.api.widgets.Widget chat = client.getWidget(net.runelite.api.gameval.InterfaceID.Chatbox.CHATAREA);
		if (chat == null || chat.isHidden())
		{
			chat = client.getWidget(net.runelite.api.gameval.InterfaceID.Chatbox.CONTROLS);
		}
		Rectangle r = chat != null && !chat.isHidden() ? chat.getBounds() : null;
		chatbox = r != null && r.width > 0 && r.height > 0 ? r : null;

		int left = -1;
		net.runelite.api.widgets.Widget all = client.getWidget(net.runelite.api.gameval.InterfaceID.Chatbox.CHAT_ALL);
		if (r != null && all != null && !all.isHidden())
		{
			Rectangle a = all.getBounds();
			if (a.x > r.x && a.x < r.x + r.width / 2)
			{
				left = a.x;
			}
		}
		chatTabsLeft = left;
	}

	private static final int ANCHOR_RIGHT = 1;
	private static final int ANCHOR_BOTTOM = 2;

	private Point currentLocation(Dimension size)
	{
		Point drag = dragLocation;
		Point resizing = resizeStartLocation;
		Point p;
		if (drag != null)
		{
			p = drag;
		}
		else if (resizing != null)
		{
			// Grow from where it was while the grip is dragged
			p = resizing;
		}
		else if (config.windowX() >= 0 && config.windowY() >= 0 && config.windowAnchor() >= 0)
		{
			// Kept at its distance from the nearest corner, so it stays put relative to the chatbox and the
			// other side panels when the game window is resized
			int anchor = config.windowAnchor();
			int x = (anchor & ANCHOR_RIGHT) != 0 ? client.getCanvasWidth() - size.width - config.windowX() : config.windowX();
			int y = (anchor & ANCHOR_BOTTOM) != 0 ? client.getCanvasHeight() - size.height - config.windowY() : config.windowY();
			p = new Point(x, y);
		}
		else if (config.windowX() >= 0 && config.windowY() >= 0)
		{
			// Saved by an older version as a top-left corner: keep it, and from now on keep it anchored
			p = new Point(config.windowX(), config.windowY());
			saveAnchored(p, size);
		}
		else if (getPreferredLocation() != null)
		{
			p = getPreferredLocation();
		}
		else
		{
			// Not placed yet: where the tabs sit when they're above the chatbox, so switching split chat on
			// leaves the tabs in the same place (with the tabs at the top, the window sits right above the chatbox)
			Rectangle chat = chatboxBounds();
			if (chat != null)
			{
				int left = chatTabsLeft >= 0 ? chatTabsLeft : chat.x;
				int y = config.windowTabs() == MinimizedTabs.BOTTOM
					? chat.y - size.height + PAD
					: chat.y - size.height - 2;
				p = new Point(left - PAD, y);
			}
			else
			{
				p = new Point(10, client.getCanvasHeight() - size.height - 200);
			}
		}
		// Keep it on screen
		int x = Math.max(0, Math.min(p.x, client.getCanvasWidth() - 40));
		int y = Math.max(0, Math.min(p.y, client.getCanvasHeight() - 20));
		return new Point(x, y);
	}

	/**
	 * The top of the window while it sits on the chatbox (where the game's split lines would be), or -1 when
	 * it's somewhere else or isn't shown. The game's own split messages then sit right above it.
	 */
	synchronized int defaultPlaceTop()
	{
		Rectangle window = windowBounds;
		Rectangle chat = chatbox;
		if (window == null || chat == null
			// Nothing on screen without tabs: the messages then sit right above the chatbox
			|| (plugin.getOpenTabs().isEmpty() && !config.windowAllTab()))
		{
			return -1;
		}
		// Worked out for this frame (the window may grow, shrink or move in it), not taken from the last one
		Dimension stored = currentSize();
		int fitted = fittedHeight(stored.width);
		if (fitted > 0)
		{
			stored = new Dimension(stored.width, fitted);
		}
		Point at = currentLocation(stored);
		int top = at.y;
		int bottom = at.y + stored.height;
		if (isMinimized())
		{
			int minimizedHeight = renderer.tabHeight() + PAD * 2;
			if (config.minimizedTabs() == MinimizedTabs.BOTTOM)
			{
				top = bottom - minimizedHeight;
			}
			else
			{
				bottom = top + minimizedHeight;
			}
		}
		// On the chatbox: its bottom edge close above the chatbox's top, over the chatbox's left part
		boolean onChatbox = bottom >= chat.y - CHATBOX_GAP && top < chat.y
			&& at.x < chat.x + chat.width / 2 && at.x + stored.width > chat.x;
		return onChatbox ? top : -1;
	}

	/** How far above the chatbox the window may end and still count as sitting on it. */
	private static final int CHATBOX_GAP = 40;

	/** Without the "All" tab there is nothing to show until a player's tab is open. */
	private boolean isMinimized()
	{
		return plugin.isWindowMinimized() || (!config.windowAllTab() && plugin.getActive() == null);
	}

	/** Alt + right-click on the window puts it back in its default place and size, like other overlays. */
	synchronized boolean resetIfOver(Point p)
	{
		Rectangle window = windowBounds;
		if (window == null || !window.contains(p))
		{
			return false;
		}
		for (String key : new String[]{"windowX", "windowY", "windowAnchor", "windowWidth", "windowHeight"})
		{
			configManager.unsetConfiguration(TabbedPmsConfig.GROUP, key);
		}
		setPreferredLocation(null);
		setPreferredSize(null);
		return true;
	}

	/** Alt + press on the window starts moving it. @return true if it did */
	synchronized boolean startMove(Point p)
	{
		Rectangle window = windowBounds;
		if (window == null || !window.contains(p))
		{
			return false;
		}
		moveStart = p;
		moveStartLocation = origin;
		dragLocation = moveStartLocation;
		return true;
	}

	synchronized boolean dragMove(Point p)
	{
		if (moveStart == null)
		{
			return false;
		}
		dragLocation = new Point(moveStartLocation.x + p.x - moveStart.x, moveStartLocation.y + p.y - moveStart.y);
		return true;
	}

	synchronized boolean endMove()
	{
		if (moveStart == null)
		{
			return false;
		}
		Point at = origin != null ? origin : dragLocation;
		Dimension shown = lastSize;
		saveAnchored(at, shown != null ? shown : currentSize());
		moveStart = null;
		moveStartLocation = null;
		dragLocation = null;
		return true;
	}

	@Override
	public String getName()
	{
		return "Tabbed PMs window";
	}

	@Override
	public List<TabHit> getTabHits()
	{
		return tabHits;
	}

	@Override
	public void scrollTabs(int delta)
	{
		pager.first = Math.max(0, pager.first + delta);
	}

	/** The player whose conversation line is at this canvas point, or null. */
	String playerAt(Point p)
	{
		for (PmRenderer.LineHit hit : nameHits)
		{
			if (hit.getBounds().contains(p))
			{
				return hit.getPlayer();
			}
		}
		return null;
	}

	@Override
	public boolean isOverHistory(Point p)
	{
		Rectangle h = historyBounds;
		return h != null && h.contains(p);
	}

	@Override
	public boolean isOverUs(Point p)
	{
		// Only the tab stones take clicks; the message box and the space beside the tabs are click-through
		for (TabHit hit : tabHits)
		{
			if (hit.getTab().contains(p))
			{
				return true;
			}
		}
		return false;
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		if (!plugin.isSplitWindow() || !config.showTabs())
		{
			tabHits = Collections.emptyList();
			historyBounds = null;
			windowBounds = null;
			gripBounds = null;
			return null;
		}
		readChatbox();
		Dimension stored = currentSize();
		lineHeight = Math.max(8, renderer.lineHeight(g));
		int fitted = fittedHeight(stored.width);
		if (fitted > 0)
		{
			stored = new Dimension(stored.width, fitted);
		}
		lastSize = stored;
		Point location = currentLocation(stored);
		g.translate(location.x, location.y);
		try
		{
			drawWindow(g, location, stored);
		}
		finally
		{
			g.translate(-location.x, -location.y);
		}
		drawMoveOutline(g);
		// A dynamic overlay: it draws where it likes and RuneLite doesn't move it
		return null;
	}

	private void drawWindow(Graphics2D g, Point location, Dimension stored)
	{
		if (!plugin.isSplitWindow() || !config.showTabs())
		{
			tabHits = Collections.emptyList();
			historyBounds = null;
			windowBounds = null;
			gripBounds = null;
			return;
		}

		Dimension size = new Dimension(Math.max(MIN_WIDTH, stored.width),
			config.windowMaxLines() > 0 ? stored.height : Math.max(MIN_HEIGHT, stored.height));
		origin = location;

		int tabHeight = renderer.tabHeight();
		// Without the "All" tab there is nothing to show until a player's tab is open
		boolean minimized = isMinimized();
		int shiftY = 0;
		if (minimized)
		{
			int minimizedHeight = tabHeight + PAD * 2;
			// Optionally keep the tabs at the bottom of the window's place, so they stay put near the chat
			if (config.minimizedTabs() == MinimizedTabs.BOTTOM)
			{
				shiftY = size.height - minimizedHeight;
				g.translate(0, shiftY);
			}
			size = new Dimension(size.width, minimizedHeight);
		}

		// Graphics are translated to the window's position; hit boxes need canvas coordinates
		Point offset = new Point(location.x, location.y + shiftY);
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX() - offset.x, m.getY() - offset.y);

		// The box sits below the tab stones (or above them, with the tabs at the bottom);
		// the row beside the tabs stays see-through
		boolean tabsBelow = !minimized && config.windowTabs() == MinimizedTabs.BOTTOM;
		int tabRow = PAD + tabHeight + 1;
		int boxTop = tabsBelow ? 0 : tabRow;
		int boxBottom = tabsBelow ? size.height - tabRow : size.height;
		int tabsY = tabsBelow ? size.height - PAD - tabHeight : PAD;

		float alpha = minimized ? 1f : plugin.windowMessageAlpha();

		Conversation active = plugin.getActive();
		tabHits = InterfaceCover.uncovered(client, renderer.drawTabs(g, plugin.getOpenTabs(), active, config.windowAllTab(),
			PAD, tabsY, size.width - PAD * 2, tabHeight, mouse, offset, pager,
			// Minimized, no conversation shows, so no tab looks selected (the open one still reopens on a click)
			!minimized));
		plugin.showNoteTooltip(tabHits);

		windowBounds = new Rectangle(offset.x, offset.y, size.width, size.height);
		// Names only take a right-click while the conversation is fully shown
		nameHits = Collections.emptyList();
		if (minimized || alpha <= 0f)
		{
			// Nothing to scroll or resize while it's minimized or faded out
			historyBounds = null;
			gripBounds = null;
			g.translate(0, -shiftY);
			return;
		}

		if (alpha >= 1f)
		{
			drawBox(g, size, boxTop, boxBottom, active, mouse, offset);
			List<PmRenderer.LineHit> hits = new java.util.ArrayList<>();
			for (PmRenderer.LineHit hit : renderer.lineHits)
			{
				Rectangle r = new Rectangle(hit.getBounds());
				r.translate(offset.x, offset.y);
				hits.add(new PmRenderer.LineHit(r, hit.getPlayer()));
			}
			nameHits = hits;
			return;
		}

		// Fading: draw the box on its own layer, then fade it out from the top down
		// One layer kept and reused for the whole fade, rather than a new picture every frame
		java.awt.image.BufferedImage layer = fadeLayer;
		if (layer == null || layer.getWidth() != size.width || layer.getHeight() != size.height)
		{
			layer = new java.awt.image.BufferedImage(size.width, size.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			fadeLayer = layer;
		}
		Graphics2D lg = layer.createGraphics();
		try
		{
			lg.setComposite(java.awt.AlphaComposite.Clear);
			lg.fillRect(0, 0, size.width, size.height);
			lg.setComposite(java.awt.AlphaComposite.SrcOver);
			lg.setRenderingHints(g.getRenderingHints());
			lg.setFont(g.getFont());
			drawBox(lg, size, boxTop, boxBottom, active, mouse, offset);

			// The fade moves down as it goes on: transparent above "edge", see-through to solid over a band below it
			float progress = 1f - alpha;
			float band = 0.35f;
			float edge = (progress * (1f + band) - band) * size.height;
			float bandEnd = edge + band * size.height;
			lg.setComposite(java.awt.AlphaComposite.DstIn);
			lg.setPaint(new java.awt.GradientPaint(0, edge, new Color(0, 0, 0, 0), 0, bandEnd, new Color(0, 0, 0, 255)));
			lg.fillRect(0, 0, size.width, size.height);
		}
		finally
		{
			lg.dispose();
		}
		g.drawImage(layer, 0, 0, null);
	}

	/**
	 * With "Max lines" set: the window's height for the lines it shows now (at least one, at most the max),
	 * so it grows with the conversation. 0 when the height is the one dragged to.
	 */
	private int fittedHeight(int width)
	{
		int max = config.windowMaxLines();
		if (max <= 0)
		{
			return 0;
		}
		int areaWidth = Math.max(MIN_WIDTH, width) - PAD * 2;
		List<List<PmRenderer.Run>> lines = renderer.lines(cache, plugin.getActive(), plugin.getAllMessages(),
			plugin.getAllVersion(), areaWidth - (config.windowScrollbar() ? 12 : 6), true, plugin.windowShowFrom());
		int count = Math.max(1, Math.min(max, lines.size()));
		if (lineHeight <= 0)
		{
			return 0;
		}
		int tabRow = PAD + renderer.tabHeight() + 1;
		// The message area fits "count" lines (see PmRenderer.drawMessages), inside the box's padding
		return tabRow + PAD * 2 + count * lineHeight + 3;
	}

	/** The message box: background, border, the conversation and the resize grip. */
	private void drawBox(Graphics2D g, Dimension size, int boxTop, int boxBottom, Conversation active, Point mouse, Point offset)
	{
		g.setColor(config.windowBackground());
		g.fillRect(0, boxTop, size.width, boxBottom - boxTop);
		Color border = config.windowBorder();
		if (border.getAlpha() > 0)
		{
			g.setColor(border);
			g.drawRect(0, boxTop, size.width - 1, boxBottom - boxTop - 1);
		}

		Rectangle area = new Rectangle(PAD, boxTop + PAD, size.width - PAD * 2, boxBottom - boxTop - PAD * 2);
		boolean scrollbar = config.windowScrollbar();
		List<List<PmRenderer.Run>> lines = renderer.lines(cache, active, plugin.getAllMessages(), plugin.getAllVersion(),
			area.width - (scrollbar ? 12 : 6), true,
			plugin.windowShowFrom());
		// No hint while older messages are only left out after a fade
		String hint = plugin.windowShowFrom() > 0 ? ""
			: active == null
			? "No private messages yet."
			: "No messages with " + active.getDisplayName() + " yet. Press Tab to send one.";
		int maxScroll = renderer.drawMessages(g, area, lines, plugin.getScrollOffset(), hint, scrollbar);
		plugin.clampScroll(maxScroll);

		historyBounds = new Rectangle(area.x + offset.x, area.y + offset.y, area.width, area.height - GRIP);

		// A grip in the box's bottom-right corner to resize the window by dragging it,
		// just left of the scrollbar (drawn 5 px in from the message area's right edge), or in the corner without one
		int scrollbarX = scrollbar ? area.x + area.width - 5 : area.x + area.width + 1;
		Rectangle grip = new Rectangle(scrollbarX - GRIP - 1, boxBottom - GRIP - 1, GRIP, GRIP);
		boolean gripHover = grip.contains(mouse) || resizeStart != null;
		g.setColor(gripHover ? new Color(255, 255, 255, 200) : new Color(200, 190, 170, 140));
		for (int i = 3; i <= GRIP - 2; i += 3)
		{
			g.drawLine(grip.x + GRIP - 2, grip.y + i, grip.x + i, grip.y + GRIP - 2);
		}
		gripBounds = new Rectangle(grip.x + offset.x, grip.y + offset.y, GRIP, GRIP);
	}

	private static final Color MOVE_OUTLINE = new Color(255, 255, 0, 100);
	private static final Color MOVE_OUTLINE_ACTIVE = new Color(255, 255, 0, 200);

	/** While Alt is held, outline the window like RuneLite outlines the overlays it lets you move. */
	private void drawMoveOutline(Graphics2D g)
	{
		Rectangle window = windowBounds;
		if (window == null || !client.isKeyPressed(net.runelite.api.KeyCode.KC_ALT))
		{
			return;
		}
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		boolean active = moveStart != null || window.contains(m.getX(), m.getY());
		g.setColor(active ? MOVE_OUTLINE_ACTIVE : MOVE_OUTLINE);
		g.drawRect(window.x, window.y, window.width - 1, window.height - 1);
	}

	/** @return true if the press was on the resize grip */
	synchronized boolean startResize(Point p)
	{
		Rectangle grip = gripBounds;
		Rectangle window = windowBounds;
		if (grip == null || window == null || !grip.contains(p) || plugin.isWindowMinimized())
		{
			return false;
		}
		resizeStart = p;
		resizeStartSize = window.getSize();
		resizeStartLocation = origin;
		return true;
	}

	/** @return true while resizing */
	synchronized boolean dragResize(Point p)
	{
		if (resizeStart == null)
		{
			return false;
		}
		int w = Math.max(MIN_WIDTH, resizeStartSize.width + p.x - resizeStart.x);
		// With "Max lines" the height follows the messages, so the grip only changes the width
		int h = config.windowMaxLines() > 0
			? (config.windowHeight() > 0 ? config.windowHeight() : DEFAULT_SIZE.height)
			: Math.max(MIN_HEIGHT, resizeStartSize.height + p.y - resizeStart.y);
		dragSize = new Dimension(w, h);
		return true;
	}

	/** @return true if a resize ended */
	synchronized boolean endResize()
	{
		if (resizeStart == null)
		{
			return false;
		}
		Dimension size = dragSize;
		Point at = resizeStartLocation;
		if (size != null)
		{
			configManager.setConfiguration(TabbedPmsConfig.GROUP, "windowWidth", size.width);
			configManager.setConfiguration(TabbedPmsConfig.GROUP, "windowHeight", size.height);
			if (at != null)
			{
				// Same place on screen, measured from the corner that suits the new size
				Dimension shown = lastSize;
				saveAnchored(at, config.windowMaxLines() > 0 && shown != null ? new Dimension(size.width, shown.height) : size);
			}
		}
		resizeStart = null;
		resizeStartSize = null;
		resizeStartLocation = null;
		dragSize = null;
		return true;
	}

	/**
	 * Saves the window's place as distances from the game window corner nearest to it, so it keeps that
	 * distance (and stays clear of the chatbox) when the game window changes size.
	 */
	private void saveAnchored(Point topLeft, Dimension size)
	{
		int canvasW = client.getCanvasWidth();
		int canvasH = client.getCanvasHeight();
		int anchor = 0;
		int x = topLeft.x;
		int y = topLeft.y;
		if (topLeft.x + size.width / 2 > canvasW / 2)
		{
			anchor |= ANCHOR_RIGHT;
			x = canvasW - size.width - topLeft.x;
		}
		if (topLeft.y + size.height / 2 > canvasH / 2)
		{
			anchor |= ANCHOR_BOTTOM;
			y = canvasH - size.height - topLeft.y;
		}
		configManager.setConfiguration(TabbedPmsConfig.GROUP, "windowX", Math.max(0, x));
		configManager.setConfiguration(TabbedPmsConfig.GROUP, "windowY", Math.max(0, y));
		configManager.setConfiguration(TabbedPmsConfig.GROUP, "windowAnchor", anchor);
	}
}
