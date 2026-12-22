package com.tabbedpms;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.JavaScriptCallback;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetType;

/**
 * An invisible chatbox widget under each tab, carrying the player's name and a "Message" option.
 * Right-clicking a tab then makes the game build its usual menu for a name in the chatbox, so other
 * plugins (Hiscore, Friend Notes, Wise Old Man, ...) add their own options to it. "Message" is handled
 * here and opens the game's PM box; nothing is sent to the server. Client thread.
 */
@Slf4j
@Singleton
class TabMenuWidgets
{
	private final Client client;
	private final List<Widget> widgets = new ArrayList<>();
	private Widget parent;
	/** Conversations that currently have a widget under their tab. */
	private final Set<Conversation> covered = new HashSet<>();

	@Inject
	TabMenuWidgets(Client client)
	{
		this.client = client;
	}

	boolean hasWidget(Conversation c)
	{
		return covered.contains(c);
	}

	/**
	 * @param hits    the tabs above the chatbox, in canvas coordinates; empty to remove the widgets
	 * @param message what to do when "Message" is chosen for a player
	 */
	void update(List<TabHit> hits, Consumer<String> message)
	{
		covered.clear();
		Widget crm = client.getWidget(InterfaceID.Chatbox.CHATCRM);
		if (crm == null || crm.isHidden() || hits.isEmpty())
		{
			hideAll();
			return;
		}
		if (crm != parent || !stillThere(crm))
		{
			widgets.clear();
			parent = crm;
		}

		Rectangle area = crm.getBounds();
		int used = 0;
		for (TabHit hit : hits)
		{
			Conversation c = hit.getConversation();
			// Only player tabs, and only where the chatbox can take the click
			if (c == null || hit.getArrow() != 0 || !area.contains(hit.getTab()))
			{
				continue;
			}
			Widget w = widget(used++);
			Rectangle tab = hit.getTab();
			String name = c.getDisplayName();
			w.setOriginalX(tab.x - area.x);
			w.setOriginalY(tab.y - area.y);
			w.setOriginalWidth(tab.width);
			w.setOriginalHeight(tab.height);
			w.setName("<col=ffffff>" + name + "</col>");
			w.setAction(0, "Message");
			w.setOnOpListener((JavaScriptCallback) ev -> message.accept(name));
			w.setHasListener(true);
			w.setHidden(false);
			w.revalidate();
			covered.add(c);
		}
		for (int i = used; i < widgets.size(); i++)
		{
			widgets.get(i).setHidden(true);
		}
	}

	void hideAll()
	{
		covered.clear();
		for (Widget w : widgets)
		{
			w.setHidden(true);
		}
	}

	private Widget widget(int i)
	{
		while (widgets.size() <= i)
		{
			Widget w = parent.createChild(-1, WidgetType.RECTANGLE);
			// Fully transparent: it only gives the tab a menu
			w.setFilled(true);
			w.setOpacity(255);
			widgets.add(w);
		}
		return widgets.get(i);
	}

	private boolean stillThere(Widget crm)
	{
		if (widgets.isEmpty())
		{
			return true;
		}
		Widget[] children = crm.getDynamicChildren();
		if (children == null)
		{
			return false;
		}
		for (Widget c : children)
		{
			if (c == widgets.get(0))
			{
				return true;
			}
		}
		return false;
	}
}
