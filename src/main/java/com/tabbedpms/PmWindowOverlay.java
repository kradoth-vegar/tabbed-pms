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
 * The separate PM window: an "All" tab plus one tab per player. Move it with Alt + drag,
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
	private volatile Rectangle windowBounds;
	/** The resize grip in the bottom-right corner, in canvas coordinates. */
	private volatile Rectangle gripBounds;
	private static final int GRIP = 12;
	private Point resizeStart;
	private Dimension resizeStartSize;

	@Inject
	PmWindowOverlay(Client client, TabbedPmsPlugin plugin, TabbedPmsConfig config, PmRenderer renderer)
	{
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		this.renderer = renderer;
		setPosition(OverlayPosition.BOTTOM_LEFT);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
		setPriority(PRIORITY_HIGH);
		setMovable(true);
		setResizable(true);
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
		if (!config.separateWindow() || !config.showTabs())
		{
			tabHits = Collections.emptyList();
			historyBounds = null;
			windowBounds = null;
			gripBounds = null;
			return null;
		}

		Dimension preferred = getPreferredSize();
		Dimension size = preferred != null
			? new Dimension(Math.max(MIN_WIDTH, preferred.width), Math.max(MIN_HEIGHT, preferred.height))
			: DEFAULT_SIZE;

		int tabHeight = renderer.tabHeight();
		boolean minimized = plugin.isWindowMinimized();
		if (minimized)
		{
			size = new Dimension(size.width, tabHeight + PAD * 2);
		}

		// Graphics are already translated to the overlay's position; hit boxes need canvas coordinates
		Point offset = getBounds().getLocation();
		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX() - offset.x, m.getY() - offset.y);

		// The box starts below the tab stones; the row beside the tabs stays see-through
		int boxTop = PAD + tabHeight + 1;
		if (!minimized)
		{
			g.setColor(config.windowBackground());
			g.fillRect(0, boxTop, size.width, size.height - boxTop);
			Color border = config.windowBorder();
			if (border.getAlpha() > 0)
			{
				g.setColor(border);
				g.drawRect(0, boxTop, size.width - 1, size.height - boxTop - 1);
			}
		}

		Conversation active = plugin.getActive();
		tabHits = renderer.drawTabs(g, plugin.getOpenTabs(), active, true,
			PAD, PAD, size.width - PAD * 2, tabHeight, mouse, offset, pager);
		plugin.showNoteTooltip(tabHits);

		windowBounds = new Rectangle(offset.x, offset.y, size.width, size.height);
		if (minimized)
		{
			historyBounds = null;
			gripBounds = null;
			return size;
		}

		Rectangle area = new Rectangle(PAD, boxTop + PAD, size.width - PAD * 2, size.height - boxTop - PAD * 2);
		List<List<PmRenderer.Run>> lines = renderer.lines(cache, active, plugin.getAllMessages(), plugin.getAllVersion(), area.width - 12, true);
		String hint = active == null
			? "No private messages yet."
			: "No messages with " + active.getDisplayName() + " yet. Press Tab to send one.";
		int maxScroll = renderer.drawMessages(g, area, lines, plugin.getScrollOffset(), hint);
		plugin.clampScroll(maxScroll);

		historyBounds = new Rectangle(area.x + offset.x, area.y + offset.y, area.width, area.height - GRIP);
		windowBounds = new Rectangle(offset.x, offset.y, size.width, size.height);

		// A grip in the bottom-right corner to resize the window by dragging it
		// Just left of the scrollbar, which is drawn 5 px in from the message area's right edge
		int scrollbarX = area.x + area.width - 5;
		Rectangle grip = new Rectangle(scrollbarX - GRIP - 1, size.height - GRIP - 1, GRIP, GRIP);
		boolean gripHover = grip.contains(mouse) || resizeStart != null;
		g.setColor(gripHover ? new Color(255, 255, 255, 200) : new Color(200, 190, 170, 140));
		for (int i = 3; i <= GRIP - 2; i += 3)
		{
			g.drawLine(grip.x + GRIP - 2, grip.y + i, grip.x + i, grip.y + GRIP - 2);
		}
		gripBounds = new Rectangle(grip.x + offset.x, grip.y + offset.y, GRIP, GRIP);
		return size;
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
		int h = Math.max(MIN_HEIGHT, resizeStartSize.height + p.y - resizeStart.y);
		setPreferredSize(new Dimension(w, h));
		return true;
	}

	/** @return true if a resize ended */
	synchronized boolean endResize()
	{
		if (resizeStart == null)
		{
			return false;
		}
		resizeStart = null;
		resizeStartSize = null;
		return true;
	}
}
