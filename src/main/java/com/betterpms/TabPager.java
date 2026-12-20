package com.betterpms;

/**
 * Which tab is the first one shown, when there are more tabs than fit in a row.
 */
class TabPager
{
	volatile int first;
	/** The open tab last time we drew; when it changes we scroll it into view. */
	Conversation lastActive;
}
