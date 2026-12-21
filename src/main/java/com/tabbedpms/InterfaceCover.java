package com.tabbedpms;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetType;

/**
 * Finds out whether an open game interface (bank, shop, ...) draws over an area. The tabs are drawn under
 * the game's interfaces, so where one covers them they must not take clicks either. Client thread.
 */
final class InterfaceCover
{
	private static final int[] MODAL_CONTAINERS = {
		InterfaceID.Toplevel.MAINMODAL,
		InterfaceID.ToplevelOsrsStretch.MAINMODAL,
		InterfaceID.ToplevelPreEoc.MAINMODAL,
	};

	private InterfaceCover()
	{
	}

	/** The hits that no open interface draws over. */
	static List<TabHit> uncovered(Client client, List<TabHit> hits)
	{
		List<Widget> modals = new ArrayList<>();
		for (int id : MODAL_CONTAINERS)
		{
			Widget modal = client.getWidget(id);
			if (modal != null && !modal.isHidden())
			{
				modals.add(modal);
			}
		}
		if (modals.isEmpty())
		{
			return hits;
		}
		List<TabHit> result = new ArrayList<>(hits.size());
		for (TabHit hit : hits)
		{
			boolean covered = false;
			for (Widget modal : modals)
			{
				if (covers(modal, hit.getTab(), 0))
				{
					covered = true;
					break;
				}
			}
			if (!covered)
			{
				result.add(hit);
			}
		}
		return result;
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
				if (c.getType() == WidgetType.LAYER)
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
}
