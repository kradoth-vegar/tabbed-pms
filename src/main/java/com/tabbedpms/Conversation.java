package com.tabbedpms;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.Setter;

/**
 * The PM history with one player. Messages are only touched on the client thread.
 */
class Conversation
{
	@Getter
	@Setter
	private volatile String displayName;

	@Getter
	@Setter
	private volatile int unread;

	/** Pinned tabs come first and stay open; drawn with a small marker. */
	@Getter
	@Setter
	private volatile boolean pinned;

	/** When something last happened with this tab: a message, or it was opened. */
	@Getter
	@Setter
	private volatile long lastActivity = System.currentTimeMillis();

	/** When this friend was first seen offline, or 0 while online (or not a friend). */
	@Getter
	private volatile long offlineSince;
	/** When the friend came back online, and how grey the tab was then, to fade the name back in. */
	private volatile long backOnlineAt;
	private volatile float greyWhenBack;

	/** How long a friend must stay offline before the tab greys out; longer than a world hop takes. */
	static final long OFFLINE_GREY_AFTER_MS = 15_000;
	private static final float FADE_MS = 1000f;

	/** Called each game tick with whether the friend is offline right now. */
	void updateOnline(boolean offline, long now)
	{
		if (offline)
		{
			if (offlineSince == 0)
			{
				offlineSince = now;
			}
		}
		else if (offlineSince != 0)
		{
			greyWhenBack = grey(now);
			backOnlineAt = now;
			offlineSince = 0;
		}
	}

	/** How far the tab's name is faded to the offline grey: 0 (normal) to 1 (grey). */
	float grey(long now)
	{
		long since = offlineSince;
		if (since != 0)
		{
			return Math.max(0f, Math.min(1f, (now - since - OFFLINE_GREY_AFTER_MS) / FADE_MS));
		}
		long back = backOnlineAt;
		if (back != 0 && greyWhenBack > 0f)
		{
			return Math.max(0f, greyWhenBack * (1f - (now - back) / FADE_MS));
		}
		return 0f;
	}

	/** The player's chat icon (ironman, leagues, ...) as a mod icon index, or -1 for none. */
	@Getter
	private volatile int icon = -1;

	/**
	 * Bumped every time the messages change, so views know when to rebuild.
	 */
	@Getter
	private int version;

	/** How many messages with this player are saved on disk (client thread). */
	@Getter
	@Setter
	private int storedCount;

	private final Deque<PmMessage> messages = new ArrayDeque<>();

	/** Names this player has had before, oldest first. */
	private final java.util.Set<String> previousNames = new java.util.LinkedHashSet<>();

	Conversation(String displayName)
	{
		this.displayName = displayName;
	}

	/** @return true if the icon changed */
	boolean setIcon(int icon)
	{
		if (this.icon == icon)
		{
			return false;
		}
		this.icon = icon;
		version++;
		return true;
	}

	/** Swaps a message for an updated copy, e.g. when a chat command filled in its answer. */
	boolean replace(PmMessage old, PmMessage updated)
	{
		List<PmMessage> list = new ArrayList<>(messages);
		for (int i = list.size() - 1; i >= 0; i--)
		{
			if (list.get(i) == old)
			{
				list.set(i, updated);
				messages.clear();
				messages.addAll(list);
				version++;
				return true;
			}
		}
		return false;
	}

	void add(PmMessage message, int max)
	{
		messages.addLast(message);
		trim(max);
		version++;
	}

	/**
	 * Adds older (e.g. saved) messages in front of the ones already here.
	 */
	void prependAll(Collection<PmMessage> older, int max)
	{
		List<PmMessage> list = new ArrayList<>(older);
		for (int i = list.size() - 1; i >= 0; i--)
		{
			messages.addFirst(list.get(i));
		}
		trim(max);
		version++;
	}

	/** Drops messages older than {@code cutoff}. @return true if any were dropped */
	synchronized boolean removeOlderThan(long cutoff)
	{
		boolean removed = messages.removeIf(m -> m.getTimestamp() < cutoff);
		if (removed)
		{
			version++;
		}
		return removed;
	}

	void clear()
	{
		messages.clear();
		version++;
	}

	private void trim(int max)
	{
		while (messages.size() > Math.max(1, max))
		{
			messages.removeFirst();
		}
	}

	synchronized void addPreviousName(String name)
	{
		if (name != null && !name.trim().isEmpty() && !name.equalsIgnoreCase(displayName))
		{
			previousNames.add(name.trim());
		}
	}

	synchronized List<String> getPreviousNames()
	{
		return new ArrayList<>(previousNames);
	}

	List<PmMessage> getMessages()
	{
		return new ArrayList<>(messages);
	}

	boolean isEmpty()
	{
		return messages.isEmpty();
	}

	@Nullable
	PmMessage getLast()
	{
		return messages.peekLast();
	}
}
