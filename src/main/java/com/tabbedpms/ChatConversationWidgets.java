package com.tabbedpms;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.FontTypeFace;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetType;

/**
 * Shows the open conversation inside the chatbox as the game's own text widgets, so the game draws
 * the text with its own font, in exactly the same place and style as its chat lines. Client thread only.
 */
@Slf4j
@Singleton
class ChatConversationWidgets
{
	private static final String PRESS_ENTER = "Press Enter to Chat...";
	private static final String PRESS_TAB = "Press Tab to chat";

	private final Client client;
	private final PmRenderer renderer;
	private final PmRenderer.LineCache cache = new PmRenderer.LineCache();

	private Widget linesParent;
	private final List<Widget> lineWidgets = new ArrayList<>();

	/** Whether a widget is one of our conversation lines. */
	boolean isLine(Widget w)
	{
		if (w == null)
		{
			return false;
		}
		for (Widget line : lineWidgets)
		{
			if (line == w)
			{
				return true;
			}
		}
		return false;
	}
	private Widget hintParent;
	private Widget hintWidget;
	private String lastSignature;
	private String lastMode;
	/** What to do when "Message" is chosen on a line from the other player. */
	@lombok.Setter
	private java.util.function.Consumer<String> onMessage;
	private long rebuildAgainAt;

	/** For the scrollbar: total lines, lines that fit, and how far up you can scroll. */
	@Getter
	private int totalLines;
	@Getter
	private int visibleLines;
	@Getter
	private int maxScroll;

	@Inject
	ChatConversationWidgets(Client client, PmRenderer renderer)
	{
		this.client = client;
		this.renderer = renderer;
	}

	/**
	 * Fills the chat area with the conversation. Call every frame while it should be shown.
	 *
	 * @return false if the layout isn't known yet or the chatbox isn't there
	 */
	boolean update(Conversation conversation, List<PmMessage> allMessages, int allVersion, TabbedPmsPlugin.ChatLayout layout,
		int scroll, boolean transparent, boolean replaceInput)
	{
		Widget scrollArea = client.getWidget(InterfaceID.Chatbox.SCROLLAREA);
		Widget parent = scrollArea != null ? scrollArea.getParent() : null;
		FontTypeFace font = gameFont();
		if (scrollArea == null || parent == null || layout == null || font == null)
		{
			hide();
			return false;
		}

		// Switching between fixed and resizable, or opaque and transparent, rebuilds the chatbox in a way
		// that can leave our old widgets invisible. Start over with new ones.
		// The game finishes rebuilding a little after the switch, so start over once more after a moment.
		String mode = client.isResized() + "|" + transparent;
		long now = System.currentTimeMillis();
		boolean rebuild = false;
		if (!mode.equals(lastMode))
		{
			rebuild = lastMode != null;
			lastMode = mode;
			rebuildAgainAt = rebuild ? now + 1000 : 0;
		}
		else if (rebuildAgainAt > 0 && now >= rebuildAgainAt)
		{
			rebuild = true;
			rebuildAgainAt = 0;
		}
		if (rebuild)
		{
			hide();
			client.refreshChat();
			lineWidgets.clear();
			hintWidget = null;
			hintParent = null;
		}

		if (parent != linesParent || !stillThere(parent, lineWidgets))
		{
			lineWidgets.clear();
			linesParent = parent;
			lastSignature = null;
		}

		// Sanity checks, so a bad measurement can never squash the text
		int width = layout.getWidth();
		int areaWidth = scrollArea.getWidth() - layout.getLeftPad() - 4;
		if (width < 150 || width > areaWidth + 10)
		{
			width = areaWidth;
		}
		java.util.function.ToIntFunction<String> measure = text -> font.getTextWidth(text.replace("<", "<lt>").replace(">", "<gt>"));
		java.awt.FontMetrics fm = renderer.metrics();
		String probe = "Kradoth: Test message";
		double ratio = (double) measure.applyAsInt(probe) / Math.max(1, fm.stringWidth(probe));
		if (ratio < 0.7 || ratio > 1.4)
		{
			measure = fm::stringWidth;
		}

		List<List<PmRenderer.Run>> lines = renderer.lines(cache, conversation, allMessages, allVersion, width, transparent, measure);
		int lineHeight = Math.max(8, layout.getLineHeight());
		visibleLines = Math.max(1, (scrollArea.getHeight() - layout.getBottomGap()) / lineHeight);
		totalLines = lines.size();
		maxScroll = Math.max(0, totalLines - visibleLines);
		int from = Math.max(0, Math.min(scroll, maxScroll));

		String signature = System.identityHashCode(conversation) + "|" + conversation.getVersion() + "|" + from + "|"
			+ layout + "|" + scrollArea.getRelativeX() + "," + scrollArea.getRelativeY() + "," + scrollArea.getHeight()
			+ "|" + transparent + "|" + renderer.settingsHash() + "|" + totalLines;
		if (!signature.equals(lastSignature))
		{
			if (lastSignature == null)
			{
				log.debug("Chat layout {} scrollArea x={} y={} w={} h={} wrapWidth={} fontRatio={} lines={}",
					layout, scrollArea.getRelativeX(), scrollArea.getRelativeY(), scrollArea.getWidth(), scrollArea.getHeight(),
					width, ratio, totalLines);
			}
			lastSignature = signature;
			for (int k = 0; k < Math.max(visibleLines, lineWidgets.size()); k++)
			{
				int index = totalLines - 1 - from - k;
				String text;
				boolean partnerLine = false;
				if (k >= visibleLines)
				{
					text = null;
				}
				else if (totalLines == 0)
				{
					text = k == 0 ? "<col=" + (transparent ? "c8c8c8" : "505050") + ">No messages with "
						+ conversation.getDisplayName() + " yet. Press Tab to send one.</col>" : null;
				}
				else
				{
					text = index >= 0 ? PmRenderer.toTaggedText(lines.get(index)) : null;
					if (index >= 0)
					{
						String partnerLabel = conversation.getDisplayName() + ": ";
						partnerLine = lines.get(index).stream().anyMatch(r -> r.getText().equals(partnerLabel));
					}
				}

				if (text == null)
				{
					if (k < lineWidgets.size())
					{
						lineWidgets.get(k).setHidden(true);
					}
					continue;
				}

				Widget w = lineWidget(parent, k);
				int top = scrollArea.getHeight() - layout.getBottomGap() - lineHeight * (k + 1);
				w.setFontId(layout.getFontId());
				w.setTextShadowed(layout.isShadowed());
				// Chat lines are always left-aligned
				w.setXTextAlignment(0);
				w.setYTextAlignment(layout.getYTextAlignment());
				w.setLineHeight(lineHeight);
				w.setOriginalX(scrollArea.getRelativeX() + layout.getLeftPad());
				w.setOriginalY(scrollArea.getRelativeY() + top);
				// A little wider than the game's lines so the game never wraps our already wrapped text
				w.setOriginalWidth(width + 30);
				w.setOriginalHeight(lineHeight);
				w.setText(text);
				// Lines from the other player get the game's menu for their name, like a chat line,
				// so other plugins add their options (Hiscore lookup, notes, ...)
				if (partnerLine && onMessage != null)
				{
					String name = conversation.getDisplayName();
					w.setName("<col=ffffff>" + name + "</col>");
					w.setAction(0, "Message");
					w.setOnOpListener((net.runelite.api.widgets.JavaScriptCallback) ev -> onMessage.accept(name));
					w.setHasListener(true);
				}
				else
				{
					w.setName("");
					w.setAction(0, null);
					w.setHasListener(false);
				}
				w.setHidden(false);
				w.revalidate();
			}
		}

		updateHint(replaceInput);
		return true;
	}

	/** "Name: Press Enter to Chat..." becomes "Name: Press Tab to chat", drawn exactly like the original. */
	private void updateHint(boolean replaceInput)
	{
		Widget input = client.getWidget(InterfaceID.Chatbox.INPUT);
		Widget parent = input != null ? input.getParent() : null;
		if (!replaceInput || input == null || parent == null || input.getText() == null || !input.getText().contains(PRESS_ENTER))
		{
			if (hintWidget != null)
			{
				hintWidget.setHidden(true);
			}
			return;
		}

		if (hintWidget == null || parent != hintParent || !stillThere(parent, Arrays.asList(hintWidget)))
		{
			hintParent = parent;
			hintWidget = parent.createChild(-1, WidgetType.TEXT);
		}
		hintWidget.setFontId(input.getFontId());
		hintWidget.setTextShadowed(input.getTextShadowed());
		hintWidget.setXTextAlignment(input.getXTextAlignment());
		hintWidget.setYTextAlignment(input.getYTextAlignment());
		hintWidget.setLineHeight(input.getLineHeight());
		hintWidget.setTextColor(input.getTextColor());
		hintWidget.setOriginalX(input.getRelativeX());
		hintWidget.setOriginalY(input.getRelativeY());
		hintWidget.setOriginalWidth(input.getWidth());
		hintWidget.setOriginalHeight(input.getHeight());
		hintWidget.setText(input.getText().replace(PRESS_ENTER, PRESS_TAB));
		hintWidget.setHidden(false);
		hintWidget.revalidate();
	}

	// ------------------------------------------------------------------ scrollbar

	private static final java.util.Set<Integer> THUMB_TOP = java.util.Set.of(789, 1187);
	private static final java.util.Set<Integer> THUMB_MIDDLE = java.util.Set.of(790, 1188);
	private static final java.util.Set<Integer> THUMB_BOTTOM = java.util.Set.of(791, 1189);
	private static final java.util.Set<Integer> ARROW_UP = java.util.Set.of(773, 1185);
	private static final java.util.Set<Integer> ARROW_DOWN = java.util.Set.of(788, 1186);

	/** Scrollbar parts in canvas coordinates, for clicks. Null when the game's scrollbar isn't in use. */
	@Getter
	private java.awt.Rectangle barUp;
	@Getter
	private java.awt.Rectangle barDown;
	@Getter
	private java.awt.Rectangle barTrack;
	@Getter
	private java.awt.Rectangle barThumb;
	private boolean scrollbarMoved;

	/**
	 * Moves the thumb of the game's own scrollbar to match the conversation, so the game draws the
	 * scrollbar exactly as usual (including the transparent chatbox's see-through look).
	 *
	 * @return false if the scrollbar's parts couldn't be recognised
	 */
	boolean updateScrollbar(int scroll, int maxScroll, int visible, int total)
	{
		Widget bar = client.getWidget(InterfaceID.Chatbox.CHATSCROLLBAR);
		Widget[] parts = bar != null ? bar.getDynamicChildren() : null;
		if (bar == null || bar.isHidden() || parts == null)
		{
			barTrack = null;
			return false;
		}

		Widget up = null;
		Widget down = null;
		Widget top = null;
		Widget middle = null;
		Widget bottom = null;
		for (Widget part : parts)
		{
			int sprite = part.getSpriteId();
			if (ARROW_UP.contains(sprite))
			{
				up = part;
			}
			else if (ARROW_DOWN.contains(sprite))
			{
				down = part;
			}
			else if (THUMB_TOP.contains(sprite))
			{
				top = part;
			}
			else if (THUMB_MIDDLE.contains(sprite))
			{
				middle = part;
			}
			else if (THUMB_BOTTOM.contains(sprite))
			{
				bottom = part;
			}
		}
		if (up == null || down == null || top == null || middle == null || bottom == null)
		{
			barTrack = null;
			return false;
		}

		int trackTop = up.getRelativeY() + up.getHeight();
		int trackHeight = Math.max(0, down.getRelativeY() - trackTop);
		int ends = top.getHeight() + bottom.getHeight();
		int thumbHeight = total <= 0 ? trackHeight
			: Math.max(ends + 2, Math.min(trackHeight, trackHeight * visible / Math.max(1, total)));
		int thumbY = trackTop + (maxScroll > 0 ? (trackHeight - thumbHeight) * (maxScroll - scroll) / maxScroll : 0);

		boolean changed = place(top, thumbY, top.getHeight());
		changed |= place(middle, thumbY + top.getHeight(), Math.max(0, thumbHeight - ends));
		changed |= place(bottom, thumbY + thumbHeight - bottom.getHeight(), bottom.getHeight());
		lastPlaceChanged = changed;
		scrollbarMoved = true;

		java.awt.Rectangle b = bar.getBounds();
		barUp = new java.awt.Rectangle(b.x, b.y + up.getRelativeY(), b.width, up.getHeight());
		barDown = new java.awt.Rectangle(b.x, b.y + down.getRelativeY(), b.width, down.getHeight());
		barTrack = new java.awt.Rectangle(b.x, b.y + trackTop, b.width, trackHeight);
		barThumb = new java.awt.Rectangle(b.x, b.y + thumbY, b.width, thumbHeight);
		return true;
	}

	@Getter
	private boolean lastPlaceChanged;

	private static boolean place(Widget w, int y, int height)
	{
		if (w.getOriginalY() != y || w.getOriginalHeight() != height || w.getRelativeY() != y || w.getHeight() != height)
		{
			w.setOriginalY(y);
			w.setOriginalHeight(height);
			w.revalidate();
			return true;
		}
		return false;
	}

	void hide()
	{
		if (scrollbarMoved)
		{
			// Let the game put its scrollbar back for the normal chat
			scrollbarMoved = false;
			client.refreshChat();
		}
		barTrack = null;
		for (Widget w : lineWidgets)
		{
			w.setHidden(true);
		}
		if (hintWidget != null)
		{
			hintWidget.setHidden(true);
		}
		lastSignature = null;
	}

	/** Forget our widgets (on shutdown); they're hidden first so nothing is left on screen. */
	void reset()
	{
		hide();
		lineWidgets.clear();
		linesParent = null;
		hintWidget = null;
		hintParent = null;
	}

	private Widget lineWidget(Widget parent, int k)
	{
		while (lineWidgets.size() <= k)
		{
			lineWidgets.add(parent.createChild(-1, WidgetType.TEXT));
		}
		return lineWidgets.get(k);
	}

	/** Our widgets disappear when the game rebuilds the interface; then they must be created again. */
	private static boolean stillThere(Widget parent, List<Widget> ours)
	{
		if (ours.isEmpty())
		{
			return true;
		}
		Widget[] children = parent.getDynamicChildren();
		if (children == null)
		{
			return false;
		}
		for (Widget w : ours)
		{
			boolean found = false;
			for (Widget c : children)
			{
				if (c == w)
				{
					found = true;
					break;
				}
			}
			if (!found)
			{
				return false;
			}
		}
		return true;
	}

	@Nullable
	private FontTypeFace gameFont()
	{
		for (int id : new int[]{InterfaceID.Chatbox.LINE0, InterfaceID.Chatbox.INPUT})
		{
			Widget w = client.getWidget(id);
			if (w != null && w.getFont() != null)
			{
				return w.getFont();
			}
		}
		return null;
	}
}
