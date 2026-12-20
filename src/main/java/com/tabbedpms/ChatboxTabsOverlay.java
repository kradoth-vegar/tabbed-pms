package com.tabbedpms;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.Set;
import net.runelite.api.gameval.SpriteID;
import net.runelite.client.game.SpriteManager;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.Collections;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * The tabs above the chatbox, and the open conversation drawn inside the chatbox.
 */
class ChatboxTabsOverlay extends Overlay implements TabSurface
{
	private static final String TAB_HINT = ": Press Tab to chat";

	private final Client client;
	private final TabbedPmsPlugin plugin;
	private final TabbedPmsConfig config;
	private final PmRenderer renderer;
	private final PmRenderer.LineCache cache = new PmRenderer.LineCache();

	private volatile List<TabHit> tabHits = Collections.emptyList();
	private final TabPager pager = new TabPager();
	private volatile Rectangle historyBounds;

	private final SpriteManager spriteManager;

	// Scrollbar geometry from the last frame, in canvas coordinates
	private volatile Rectangle barUp;
	private volatile Rectangle barDown;
	private volatile Rectangle barTrack;
	private volatile Rectangle barThumb;
	private volatile int barMaxScroll;
	private volatile int barVisible;
	// Thumb drag state (EDT)
	private int dragStartY = -1;
	private int dragStartScroll;

	@Inject
	ChatboxTabsOverlay(Client client, TabbedPmsPlugin plugin, TabbedPmsConfig config, PmRenderer renderer, SpriteManager spriteManager)
	{
		this.spriteManager = spriteManager;
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		this.renderer = renderer;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
		setPriority(PRIORITY_HIGH);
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
		if (isOverHistory(p))
		{
			return true;
		}
		for (TabHit hit : tabHits)
		{
			if (hit.getTab().contains(p))
			{
				return true;
			}
		}
		return false;
	}

	private static final int[] MODAL_CONTAINERS = {
		InterfaceID.Toplevel.MAINMODAL,
		InterfaceID.ToplevelOsrsStretch.MAINMODAL,
		InterfaceID.ToplevelPreEoc.MAINMODAL,
	};

	/** Whether an open game interface (bank, shop, ...) draws something over this area. */
	private boolean coveredByInterface(Rectangle area)
	{
		for (int id : MODAL_CONTAINERS)
		{
			Widget modal = client.getWidget(id);
			if (modal != null && !modal.isHidden() && covers(modal, area, 0))
			{
				return true;
			}
		}
		return false;
	}

	private static boolean covers(Widget w, Rectangle area, int depth)
	{
		if (depth > 8)
		{
			return false;
		}
		for (Widget[] children : new Widget[][]{w.getNestedChildren(), w.getStaticChildren(), w.getDynamicChildren()})
		{
			if (children == null)
			{
				continue;
			}
			for (Widget c : children)
			{
				if (c == null || c.isHidden() || c.getWidth() <= 0 || c.getHeight() <= 0)
				{
					continue;
				}
				Rectangle b = c.getBounds();
				if (b == null || !b.intersects(area))
				{
					continue;
				}
				// Layers are just containers, often as big as the whole screen; look at what they hold
				if (c.getType() == net.runelite.api.widgets.WidgetType.LAYER)
				{
					if (covers(c, area, depth + 1))
					{
						return true;
					}
				}
				else
				{
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		List<Conversation> tabs = plugin.getOpenTabs();
		Widget controls = client.getWidget(InterfaceID.Chatbox.CONTROLS);
		if (!config.showTabs() || config.separateWindow() || tabs.isEmpty() || controls == null || controls.isHidden())
		{
			tabHits = Collections.emptyList();
			historyBounds = null;
			return null;
		}

		Widget chatArea = client.getWidget(InterfaceID.Chatbox.CHATAREA);
		boolean chatOpen = chatArea != null && !chatArea.isHidden();
		Rectangle anchor = chatOpen ? chatArea.getBounds() : controls.getBounds();

		net.runelite.api.Point m = client.getMouseCanvasPosition();
		Point mouse = new Point(m.getX(), m.getY());
		Conversation active = plugin.getActive();

		int tabHeight = renderer.tabHeight();
		// Start the tabs where the game's own chat buttons start, so they line up with the "All" stone
		int left = anchor.x;
		Widget allButton = client.getWidget(InterfaceID.Chatbox.CHAT_ALL);
		if (allButton != null && !allButton.isHidden())
		{
			Rectangle all = allButton.getBounds();
			if (all.x > anchor.x && all.x < anchor.x + anchor.width / 2)
			{
				left = all.x;
			}
		}
		int width = anchor.x + anchor.width - left;
		// A game interface such as the bank can cover the row above the chatbox (in fixed mode it always
		// does). Then step aside: don't draw the tabs and don't take clicks there.
		if (coveredByInterface(new Rectangle(left, anchor.y - tabHeight, width, tabHeight)))
		{
			tabHits = Collections.emptyList();
		}
		else
		{
			tabHits = renderer.drawTabs(g, tabs, active, false,
				left, anchor.y - tabHeight, width, tabHeight, mouse, new Point(0, 0), pager);
			plugin.showNoteTooltip(tabHits);
		}

		if (active != null && plugin.isConversationInChatbox() && chatOpen)
		{
			Rectangle area = chatArea.getBounds();
			historyBounds = area;
			drawConversation(g, area, active);
		}
		else
		{
			historyBounds = null;
			barTrack = null;
		}
		return null;
	}

	private void drawConversation(Graphics2D g, Rectangle area, Conversation active)
	{
		g.setColor(config.chatboxBackground());
		g.fillRect(area.x, area.y, area.width, area.height);

		// The input line sits at the bottom of the chat area; messages fill everything above it
		Widget input = client.getWidget(InterfaceID.Chatbox.INPUT);
		Rectangle inputBounds = input != null ? input.getBounds() : null;
		if (inputBounds == null || inputBounds.height <= 0 || inputBounds.y <= area.y)
		{
			inputBounds = new Rectangle(area.x, area.y + area.height - 20, area.width, 20);
		}

		// Line the text up exactly with the game's own chat lines (measured while they were visible)
		boolean shadow = plugin.isInputShadowed();
		Widget scrollWidget = client.getWidget(InterfaceID.Chatbox.SCROLLAREA);
		Rectangle messages = scrollWidget != null ? scrollWidget.getBounds() : null;
		if (messages == null || messages.width <= 0 || messages.height <= 0)
		{
			messages = new Rectangle(area.x, area.y, area.width - 24, inputBounds.y - area.y);
		}

		TabbedPmsPlugin.ChatLayout native_ = plugin.getChatLayout();
		int lineHeight = native_ != null ? native_.getLineHeight() : renderer.lineHeight(g);
		// The game draws chat text one pixel left of and below its line widget's box
		int leftPad = native_ != null ? native_.getLeftPad() - 1 : 7;
		int textWidth = native_ != null ? native_.getWidth() : messages.width - leftPad - 4;
		int bottomGap = native_ != null ? native_.getBottomGap() : 2;
		// Text sits on a baseline one pixel above the bottom of each line
		PmRenderer.Layout layout = new PmRenderer.Layout(leftPad, bottomGap + 1, lineHeight, shadow, false);

		// The game's own scrollbar position, drawn with the game's own sprites
		Widget nativeBar = client.getWidget(InterfaceID.Chatbox.CHATSCROLLBAR);
		Rectangle bar = nativeBar != null ? nativeBar.getBounds() : null;
		if (bar == null || bar.width <= 0 || bar.height <= 0)
		{
			bar = new Rectangle(messages.x + messages.width + 2, messages.y, 16, messages.height);
		}

		if (plugin.isConversationDrawnByGame())
		{
			// The game draws the text and the scrollbar itself (see ChatConversationWidgets)
			ChatConversationWidgets w = plugin.getChatWidgets();
			if (w.getBarTrack() != null)
			{
				barUp = w.getBarUp();
				barDown = w.getBarDown();
				barTrack = w.getBarTrack();
				barThumb = w.getBarThumb();
				barMaxScroll = w.getMaxScroll();
				barVisible = w.getVisibleLines();
			}
			else
			{
				drawScrollbar(g, bar, nativeBar, plugin.getScrollOffset(), w.getMaxScroll(), w.getVisibleLines(), w.getTotalLines());
			}
			return;
		}

		// Fallback until the game's chat layout has been measured: draw the text ourselves
		List<List<PmRenderer.Run>> lines = renderer.lines(cache, active, plugin.getAllMessages(), plugin.getAllVersion(), textWidth, shadow);
		int maxScroll = renderer.drawMessages(g, messages, lines, plugin.getScrollOffset(),
			"No messages with " + active.getDisplayName() + " yet. Press Tab to send one.", layout);
		plugin.clampScroll(maxScroll);

		int visible = Math.max(1, (messages.height - bottomGap) / lineHeight);
		drawScrollbar(g, bar, nativeBar, plugin.getScrollOffset(), maxScroll, visible, lines.size());

		if (plugin.isInputReplaced())
		{
			g.setFont(net.runelite.client.ui.FontManager.getRunescapeFont());
			String name = renderer.ownName();
			int baseline = inputBounds.y + (inputBounds.height + g.getFontMetrics().getAscent()) / 2 - 1;
			int x = inputBounds.x;
			drawInputText(g, name, x, baseline, plugin.getInputNameColor());
			x += g.getFontMetrics().stringWidth(name);
			drawInputText(g, TAB_HINT, x, baseline, plugin.getInputHintColor());
		}
	}

	// ------------------------------------------------------------------ scrollbar

	private void drawScrollbar(Graphics2D g, Rectangle bar, Widget nativeBar, int scroll, int maxScroll, int visible, int total)
	{
		// Use the transparent-chatbox scrollbar sprites if that's what the game is using
		Set<Integer> nativeSprites = new HashSet<>();
		if (nativeBar != null && nativeBar.getDynamicChildren() != null)
		{
			for (Widget child : nativeBar.getDynamicChildren())
			{
				nativeSprites.add(child.getSpriteId());
			}
		}
		boolean trans = nativeSprites.contains(SpriteID.ScrollbarTransArrows.UP);

		BufferedImage up = spriteManager.getSprite(trans ? SpriteID.ScrollbarTransArrows.UP : SpriteID.ScrollbarV2.ARROW_UP, 0);
		BufferedImage down = spriteManager.getSprite(trans ? SpriteID.ScrollbarTransArrows.DOWN : SpriteID.ScrollbarV2.ARROW_DOWN, 0);
		BufferedImage track = spriteManager.getSprite(trans ? SpriteID.ScrollbarTransDragger._2 : SpriteID.ScrollbarDraggerV2.TRACK, 0);
		BufferedImage top = spriteManager.getSprite(trans ? SpriteID.ScrollbarTransDragger.THUMB_TOP : SpriteID.ScrollbarDraggerV2.TOP, 0);
		BufferedImage mid = spriteManager.getSprite(trans ? SpriteID.ScrollbarTransDragger.THUMB_MIDDLE : SpriteID.ScrollbarDraggerV2.MIDDLE, 0);
		BufferedImage bottom = spriteManager.getSprite(trans ? SpriteID.ScrollbarTransDragger.THUMB_BOTTOM : SpriteID.ScrollbarDraggerV2.BOTTOM, 0);

		int arrowH = up != null ? up.getHeight() : 16;
		Rectangle upRect = new Rectangle(bar.x, bar.y, bar.width, arrowH);
		Rectangle downRect = new Rectangle(bar.x, bar.y + bar.height - arrowH, bar.width, arrowH);
		Rectangle trackRect = new Rectangle(bar.x, bar.y + arrowH, bar.width, Math.max(0, bar.height - arrowH * 2));

		int minThumb = (top != null ? top.getHeight() : 5) + (bottom != null ? bottom.getHeight() : 5) + 2;
		int thumbH = total <= 0 ? trackRect.height : Math.max(minThumb, Math.min(trackRect.height, trackRect.height * visible / Math.max(1, total)));
		int thumbY = maxScroll > 0
			? trackRect.y + (trackRect.height - thumbH) * (maxScroll - scroll) / maxScroll
			: trackRect.y;
		Rectangle thumbRect = new Rectangle(bar.x, thumbY, bar.width, thumbH);

		if (track != null)
		{
			tileVertically(g, track, trackRect);
		}
		else
		{
			g.setColor(new java.awt.Color(40, 35, 30));
			g.fillRect(trackRect.x, trackRect.y, trackRect.width, trackRect.height);
		}

		if (top != null && mid != null && bottom != null)
		{
			Rectangle midRect = new Rectangle(thumbRect.x, thumbRect.y + top.getHeight(), thumbRect.width,
				Math.max(0, thumbRect.height - top.getHeight() - bottom.getHeight()));
			tileVertically(g, mid, midRect);
			g.drawImage(top, thumbRect.x, thumbRect.y, null);
			g.drawImage(bottom, thumbRect.x, thumbRect.y + thumbRect.height - bottom.getHeight(), null);
		}
		else
		{
			g.setColor(new java.awt.Color(110, 100, 85));
			g.fillRect(thumbRect.x + 1, thumbRect.y, thumbRect.width - 2, thumbRect.height);
		}

		if (up != null)
		{
			g.drawImage(up, upRect.x, upRect.y, null);
		}
		if (down != null)
		{
			g.drawImage(down, downRect.x, downRect.y, null);
		}

		barUp = upRect;
		barDown = downRect;
		barTrack = trackRect;
		barThumb = thumbRect;
		barMaxScroll = maxScroll;
		barVisible = visible;
	}

	private static void tileVertically(Graphics2D g, BufferedImage img, Rectangle r)
	{
		java.awt.Shape clip = g.getClip();
		g.clipRect(r.x, r.y, r.width, r.height);
		for (int y = r.y; y < r.y + r.height; y += img.getHeight())
		{
			g.drawImage(img, r.x, y, null);
		}
		g.setClip(clip);
	}

	/**
	 * Handles a press on the scrollbar (EDT).
	 *
	 * @return true if the press was on the scrollbar
	 */
	boolean scrollbarPress(Point p)
	{
		if (historyBounds == null || barTrack == null)
		{
			return false;
		}
		Rectangle up = barUp;
		Rectangle down = barDown;
		Rectangle track = barTrack;
		Rectangle thumb = barThumb;
		if (up.contains(p))
		{
			plugin.scrollBy(1);
			return true;
		}
		if (down.contains(p))
		{
			plugin.scrollBy(-1);
			return true;
		}
		if (thumb.contains(p))
		{
			dragStartY = p.y;
			dragStartScroll = plugin.getScrollOffset();
			return true;
		}
		if (track.contains(p))
		{
			// Page up/down like the game does
			plugin.scrollBy(p.y < thumb.y ? barVisible : -barVisible);
			return true;
		}
		return false;
	}

	/** @return true while the thumb is being dragged (EDT) */
	boolean scrollbarDrag(Point p)
	{
		if (dragStartY < 0 || barTrack == null)
		{
			return false;
		}
		int free = barTrack.height - barThumb.height;
		if (free > 0 && barMaxScroll > 0)
		{
			int delta = (p.y - dragStartY) * barMaxScroll / free;
			plugin.setScroll(dragStartScroll - delta);
		}
		return true;
	}

	/** @return true if a drag ended (EDT) */
	boolean scrollbarRelease()
	{
		boolean wasDragging = dragStartY >= 0;
		dragStartY = -1;
		return wasDragging;
	}

	private void drawInputText(Graphics2D g, String text, int x, int y, java.awt.Color color)
	{
		if (plugin.isInputShadowed())
		{
			PmRenderer.drawShadowed(g, text, x, y, color);
		}
		else
		{
			g.setColor(color);
			g.drawString(text, x, y);
		}
	}
}
