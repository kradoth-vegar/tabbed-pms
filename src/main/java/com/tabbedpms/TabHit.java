package com.tabbedpms;

import java.awt.Rectangle;
import javax.annotation.Nullable;
import lombok.Value;

/**
 * Where a tab was drawn, in canvas coordinates. A null conversation is the "All" tab of the PM window.
 */
@Value
class TabHit
{
	static final int LOCK = 2;

	@Nullable
	Conversation conversation;
	Rectangle tab;
	@Nullable
	Rectangle close;
	/** -1 / +1 for the scroll arrows shown when there are more tabs than fit; LOCK for the lock button; 0 for a tab. */
	int arrow;
}
