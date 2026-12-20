package com.betterpms;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import net.runelite.client.ui.overlay.components.LayoutableRenderableEntity;
import net.runelite.client.ui.overlay.components.PanelComponent;

/**
 * Wraps a panel so the tooltip keeps our own background colour. RuneLite's tooltip overlay replaces
 * the background of any PanelComponent it is given with the global overlay colour.
 */
class TooltipBox implements LayoutableRenderableEntity
{
	private final PanelComponent panel;
	private final Color background;

	TooltipBox(PanelComponent panel, Color background)
	{
		this.panel = panel;
		this.background = background;
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		panel.setBackgroundColor(background);
		return panel.render(graphics);
	}

	@Override
	public Rectangle getBounds()
	{
		return panel.getBounds();
	}

	@Override
	public void setPreferredLocation(Point position)
	{
		panel.setPreferredLocation(position);
	}

	@Override
	public void setPreferredSize(Dimension dimension)
	{
		panel.setPreferredSize(dimension);
	}
}
