package com.betterpms;

import java.awt.Point;
import java.util.List;

/**
 * Something that draws PM tabs and a conversation, and can be clicked or scrolled.
 */
interface TabSurface
{
	List<TabHit> getTabHits();

	boolean isOverHistory(Point p);

	boolean isOverUs(Point p);

	/** Shows the previous (-1) or next (+1) tabs when they don't all fit. */
	void scrollTabs(int delta);
}
