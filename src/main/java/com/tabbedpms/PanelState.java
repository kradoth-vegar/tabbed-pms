package com.tabbedpms;

import java.util.List;
import javax.annotation.Nullable;
import lombok.Value;

/**
 * An immutable snapshot of what the side panel shows. Built on the client thread, read on the EDT.
 */
@Value
class PanelState
{
	@Value
	static class Summary
	{
		String key;
		String name;
		/** -1 = not on friends list, 0 = offline, otherwise the world */
		int world;
		long lastTime;
		String preview;
		boolean lastOutgoing;
		int unread;
		boolean tabOpen;
		/** Messages saved on disk, which can be more than are kept in memory. */
		int storedTotal;
		/** The player's chat icon (ironman, leagues, ...), if known. */
		@Nullable
		java.awt.image.BufferedImage icon;
	}

	@Value
	static class OnlineFriend
	{
		String name;
		int world;
	}

	String ownName;
	int ownWorld;
	List<Summary> conversations;
	@Nullable
	Summary selected;
	List<PmMessage> selectedMessages;
	/** Friends who are online right now, sorted by name. */
	List<OnlineFriend> onlineFriends;
	/** False on the login screen: the history belongs to an account, so nothing is shown then. */
	boolean loggedIn;
}
